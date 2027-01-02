package com.rafiqalmahatta.app.audio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.rafiqalmahatta.app.R
import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertSoundOption
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.AppVolumeMode
import com.rafiqalmahatta.app.domain.model.DangerAlarmSound
import com.rafiqalmahatta.app.domain.model.TtsEngineInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Dedicated internal audio + Text-to-Speech alert engine.
 *
 * Capabilities:
 * - Discovers and switches dynamically between ALL TTS engines installed on the device.
 * - Plays bundled open-licensed intro melodies, a custom device audio file, OR an optional
 *   loud danger wake-up alarm ([DangerAlarmSound]) on final approach / arrival.
 * - Supports [AppVolumeMode.FOLLOW_SYSTEM] or [AppVolumeMode.CUSTOM_APP_VOLUME] (temporarily
 *   sets the hardware stream volume to the user's exact app level during playback and restores
 *   the original system volume cleanly in `finally`).
 * - Supports repeating wake-up playback until silenced/snoozed/stopped.
 */
class AlertAudioManager(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val playbackMutex = Mutex()
    private val engineSwitchMutex = Mutex()

    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ttsInitDeferred: CompletableDeferred<Boolean> = CompletableDeferred()

    @Volatile
    private var currentEnginePackage: String? = null

    private val _availableTtsEngines = MutableStateFlow<List<TtsEngineInfo>>(emptyList())
    val availableTtsEngines: StateFlow<List<TtsEngineInfo>> = _availableTtsEngines.asStateFlow()

    init {
        initTtsInternal(enginePackage = null)
        refreshAvailableEngines()
    }

    fun refreshAvailableEngines() {
        val discovered = linkedMapOf<String, TtsEngineInfo>()
        val defaultPkg = runCatching { tts?.defaultEngine }.getOrNull()

        runCatching {
            tts?.engines?.forEach { info ->
                if (!info.name.isNullOrBlank()) {
                    discovered[info.name] = TtsEngineInfo(
                        packageName = info.name,
                        label = info.label?.takeIf { it.isNotBlank() } ?: info.name,
                        isSystemDefault = info.name == defaultPkg
                    )
                }
            }
        }

        runCatching {
            val pm = appContext.packageManager
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            val services = pm.queryIntentServices(intent, PackageManager.MATCH_ALL)
            for (resolve in services) {
                val pkg = resolve.serviceInfo?.packageName ?: continue
                if (pkg !in discovered) {
                    val label = resolve.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                    discovered[pkg] = TtsEngineInfo(
                        packageName = pkg,
                        label = label,
                        isSystemDefault = pkg == defaultPkg
                    )
                }
            }
        }

        _availableTtsEngines.value = discovered.values
            .sortedWith(compareByDescending<TtsEngineInfo> { it.isSystemDefault }.thenBy { it.label })
    }

    suspend fun ensureTtsEngine(enginePackage: String?): Boolean = engineSwitchMutex.withLock {
        val normalized = enginePackage?.takeIf { it.isNotBlank() }
        if (tts != null && currentEnginePackage == normalized) {
            val ready = withTimeoutOrNull(4_000L) { ttsInitDeferred.await() } ?: false
            if (ready) return true
        }

        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()

        initTtsInternal(normalized)
        var ready = withTimeoutOrNull(5_000L) { ttsInitDeferred.await() } ?: false

        // Safety fallback: if a third-party TTS engine fails or was uninstalled, fall back to system default
        if (!ready && normalized != null) {
            Log.w(TAG, "Custom TTS engine $normalized failed to initialize; falling back to system default engine")
            runCatching { tts?.shutdown() }
            tts = null
            initTtsInternal(null)
            ready = withTimeoutOrNull(5_000L) { ttsInitDeferred.await() } ?: false
        }

        refreshAvailableEngines()
        ready
    }

    private fun initTtsInternal(enginePackage: String?) {
        currentEnginePackage = enginePackage
        val deferred = CompletableDeferred<Boolean>()
        ttsInitDeferred = deferred

        val listener = TextToSpeech.OnInitListener { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    @Deprecated("Deprecated in API 21")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }
                })
                refreshAvailableEngines()
            }
            if (!deferred.isCompleted) {
                deferred.complete(ok)
            }
        }

        try {
            tts = if (enginePackage != null) {
                TextToSpeech(appContext, listener, enginePackage)
            } else {
                TextToSpeech(appContext, listener)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize TextToSpeech for engine=$enginePackage", e)
            if (!deferred.isCompleted) {
                deferred.complete(false)
            }
        }
    }

    /**
     * Plays a single internal musical intro + localized TTS announcement.
     */
    suspend fun playProximityAlert(
        message: String,
        channel: AlertAudioChannel,
        soundOption: AlertSoundOption,
        language: AppLanguage,
        speechRate: Float = 1.0f,
        pitch: Float = 1.0f,
        playChimeFirst: Boolean = true,
        customSoundUri: String? = null,
        ttsEnginePackage: String? = null,
        volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
        customVolumePercent: Float = 0.90f
    ) {
        playRepeatingProximityAlert(
            message = message,
            channel = channel,
            soundOption = soundOption,
            language = language,
            speechRate = speechRate,
            pitch = pitch,
            playChimeFirst = playChimeFirst,
            customSoundUri = customSoundUri,
            ttsEnginePackage = ttsEnginePackage,
            volumeMode = volumeMode,
            customVolumePercent = customVolumePercent,
            dangerAlarmSound = null,
            repeatCount = 1
        )
    }

    /**
     * Plays a wake-up repeating proximity alert. When [dangerAlarmSound] is non-null,
     * plays the loud danger siren/alarm instead of the gentle intro chime before speaking.
     */
    suspend fun playRepeatingProximityAlert(
        message: String,
        channel: AlertAudioChannel,
        soundOption: AlertSoundOption,
        language: AppLanguage,
        speechRate: Float = 1.0f,
        pitch: Float = 1.0f,
        playChimeFirst: Boolean = true,
        customSoundUri: String? = null,
        ttsEnginePackage: String? = null,
        volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
        customVolumePercent: Float = 0.90f,
        dangerAlarmSound: DangerAlarmSound? = null,
        repeatCount: Int = 1,
        onCycleStart: ((cycleIndex: Int) -> Unit)? = null
    ) = playbackMutex.withLock {
        stopRequested.set(false)
        ensureTtsEngine(ttsEnginePackage)

        val totalCycles = if (repeatCount <= 0) MAX_CONTINUOUS_WAKEUP_CYCLES else repeatCount.coerceIn(1, 10)
        val wakeLockDuration = (totalCycles * 18_000L).coerceAtMost(180_000L)
        val wakeLock = acquireShortWakeLock(wakeLockDuration)
        val attributes = buildAudioAttributes(channel, isSpeech = false)
        val speechAttributes = buildAudioAttributes(channel, isSpeech = true)
        val focusRequest = buildAudioFocusRequest(speechAttributes)

        audioManager.requestAudioFocus(focusRequest)
        try {
            withConfiguredVolume(channel, volumeMode, customVolumePercent) { softwareGain ->
                for (cycle in 1..totalCycles) {
                    if (stopRequested.get() || !currentCoroutineContext().isActive) break

                    onCycleStart?.invoke(cycle)

                    if (dangerAlarmSound != null) {
                        playDangerSoundInternal(dangerAlarmSound, attributes, channel, softwareGain)
                        if (stopRequested.get() || !currentCoroutineContext().isActive) break
                        delay(180L)
                    } else if (playChimeFirst) {
                        playChimeInternal(soundOption, attributes, channel, customSoundUri, softwareGain)
                        if (stopRequested.get() || !currentCoroutineContext().isActive) break
                        delay(180L)
                    }

                    if (stopRequested.get() || !currentCoroutineContext().isActive) break

                    speakAndAwait(
                        text = message,
                        language = language,
                        speechAttributes = speechAttributes,
                        channel = channel,
                        speechRate = speechRate,
                        pitch = pitch,
                        softwareGain = softwareGain
                    )

                    if (cycle < totalCycles && !stopRequested.get() && currentCoroutineContext().isActive) {
                        delay(REPEAT_GAP_MS)
                    }
                }
            }
        } finally {
            audioManager.abandonAudioFocusRequest(focusRequest)
            releaseWakeLockSafely(wakeLock)
        }
    }

    /**
     * Plays ONLY the selected internal musical chime or custom device audio for quick testing.
     */
    suspend fun previewChime(
        soundOption: AlertSoundOption,
        channel: AlertAudioChannel,
        customSoundUri: String? = null,
        volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
        customVolumePercent: Float = 0.90f
    ) = playbackMutex.withLock {
        stopRequested.set(false)
        val wakeLock = acquireShortWakeLock(8_000L)
        val attributes = buildAudioAttributes(channel, isSpeech = false)
        val focusRequest = buildAudioFocusRequest(attributes)
        audioManager.requestAudioFocus(focusRequest)
        try {
            withConfiguredVolume(channel, volumeMode, customVolumePercent) { softwareGain ->
                playChimeInternal(soundOption, attributes, channel, customSoundUri, softwareGain)
            }
        } finally {
            audioManager.abandonAudioFocusRequest(focusRequest)
            releaseWakeLockSafely(wakeLock)
        }
    }

    /**
     * Plays the bundled calm ~1s CC0 trip-start sound effect (`R.raw.trip_start_chime`) first,
     * waits for it to finish completely, and only then speaks the trip-start announcement via TTS.
     *
     * Any playback failure is safely caught so it NEVER blocks starting or tracking a trip.
     */
    suspend fun playTripStartChimeThenSpeak(
        message: String,
        channel: AlertAudioChannel,
        language: AppLanguage,
        playStartSoundEffect: Boolean,
        speakAnnouncement: Boolean,
        effectsVolumePercent: Float = 0.85f,
        speechRate: Float = 1.0f,
        pitch: Float = 1.0f,
        ttsEnginePackage: String? = null,
        volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
        customVolumePercent: Float = 0.90f,
        onChimeFinished: (() -> Unit)? = null
    ) = playbackMutex.withLock {
        if (!playStartSoundEffect && !speakAnnouncement) return@withLock
        stopRequested.set(false)
        if (speakAnnouncement) {
            runCatching { ensureTtsEngine(ttsEnginePackage) }
        }

        val wakeLock = acquireShortWakeLock(20_000L)
        val effectAttrs = buildAudioAttributes(channel, isSpeech = false)
        val speechAttrs = buildAudioAttributes(channel, isSpeech = true)
        val focusRequest = buildAudioFocusRequest(speechAttrs)
        val clampedEffectGain = effectsVolumePercent.coerceIn(0.10f, 1.0f)

        runCatching { audioManager.requestAudioFocus(focusRequest) }
        try {
            withConfiguredVolume(channel, volumeMode, customVolumePercent) { softwareGain ->
                if (playStartSoundEffect && !stopRequested.get() && currentCoroutineContext().isActive) {
                    runCatching {
                        val effectiveGain = (softwareGain * clampedEffectGain).coerceIn(0.10f, 1.0f)
                        playRawResource(R.raw.trip_start_chime, effectAttrs, effectiveGain)
                    }.onFailure { err ->
                        Log.w(TAG, "Trip start sound effect failed safely; continuing to speech", err)
                    }
                    onChimeFinished?.invoke()
                    if (speakAnnouncement && !stopRequested.get() && currentCoroutineContext().isActive) {
                        delay(150L)
                    }
                }

                if (speakAnnouncement && message.isNotBlank() && !stopRequested.get() && currentCoroutineContext().isActive) {
                    runCatching {
                        speakAndAwait(
                            text = message,
                            language = language,
                            speechAttributes = speechAttrs,
                            channel = channel,
                            speechRate = speechRate,
                            pitch = pitch,
                            softwareGain = softwareGain
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Trip start TTS failed safely", err)
                    }
                }
            }
        } finally {
            runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
            releaseWakeLockSafely(wakeLock)
        }
    }

    /**
     * Previews ONLY the calm ~1-second trip-start chime from Settings.
     */
    suspend fun previewTripStartSoundEffect(
        channel: AlertAudioChannel,
        effectsVolumePercent: Float = 0.85f,
        volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
        customVolumePercent: Float = 0.90f
    ) = playbackMutex.withLock {
        stopRequested.set(false)
        val wakeLock = acquireShortWakeLock(5_000L)
        val attributes = buildAudioAttributes(channel, isSpeech = false)
        val focusRequest = buildAudioFocusRequest(attributes)
        runCatching { audioManager.requestAudioFocus(focusRequest) }
        try {
            withConfiguredVolume(channel, volumeMode, customVolumePercent) { softwareGain ->
                val effectiveGain = (softwareGain * effectsVolumePercent.coerceIn(0.10f, 1.0f)).coerceIn(0.10f, 1.0f)
                runCatching { playRawResource(R.raw.trip_start_chime, attributes, effectiveGain) }
            }
        } finally {
            runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
            releaseWakeLockSafely(wakeLock)
        }
    }

    /**
     * Plays ONLY the selected optional danger wake-up alarm sound for quick testing in Settings / TripSetup.
     */
    suspend fun previewDangerAlarm(
        dangerSound: DangerAlarmSound,
        channel: AlertAudioChannel,
        volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
        customVolumePercent: Float = 0.90f
    ) = playbackMutex.withLock {
        stopRequested.set(false)
        val wakeLock = acquireShortWakeLock(8_000L)
        val attributes = buildAudioAttributes(channel, isSpeech = false)
        val focusRequest = buildAudioFocusRequest(attributes)
        audioManager.requestAudioFocus(focusRequest)
        try {
            withConfiguredVolume(channel, volumeMode, customVolumePercent) { softwareGain ->
                playDangerSoundInternal(dangerSound, attributes, channel, softwareGain)
            }
        } finally {
            audioManager.abandonAudioFocusRequest(focusRequest)
            releaseWakeLockSafely(wakeLock)
        }
    }

    /**
     * Applies [AppVolumeMode.CUSTOM_APP_VOLUME] temporarily to the target Android audio stream
     * (so custom app volume can be BOTH louder OR quieter than the phone's current volume) and
     * restores the original phone volume immediately after playback completes or is canceled.
     */
    private suspend fun withConfiguredVolume(
        channel: AlertAudioChannel,
        volumeMode: AppVolumeMode,
        customVolumePercent: Float,
        block: suspend (softwareGain: Float) -> Unit
    ) {
        if (volumeMode == AppVolumeMode.FOLLOW_SYSTEM) {
            block(1.0f)
            return
        }

        val clampedPercent = customVolumePercent.coerceIn(0.10f, 1.0f)
        val streamType = resolveStreamType(channel)
        var previousVolume: Int? = null
        var hardwareAdjusted = false

        try {
            val maxVol = audioManager.getStreamMaxVolume(streamType)
            if (maxVol > 0) {
                val curVol = audioManager.getStreamVolume(streamType)
                val targetVol = (maxVol * clampedPercent).roundToInt().coerceIn(1, maxVol)
                if (curVol != targetVol) {
                    runCatching {
                        audioManager.setStreamVolume(streamType, targetVol, 0)
                        previousVolume = curVol
                        hardwareAdjusted = true
                    }.onFailure { err ->
                        Log.w(TAG, "Unable to adjust hardware stream volume; falling back to software gain", err)
                    }
                } else {
                    hardwareAdjusted = true
                }
            }

            // If hardware stream volume was adjusted, play at full 1.0f relative gain; otherwise scale via software gain
            block(if (hardwareAdjusted) 1.0f else clampedPercent)
        } finally {
            previousVolume?.let { prev ->
                runCatching {
                    audioManager.setStreamVolume(streamType, prev, 0)
                }
            }
        }
    }

    private fun resolveStreamType(channel: AlertAudioChannel): Int = when (channel) {
        AlertAudioChannel.ALARM -> AudioManager.STREAM_ALARM
        AlertAudioChannel.MEDIA_DUCKING -> AudioManager.STREAM_MUSIC
    }

    private fun acquireShortWakeLock(timeoutMs: Long = 20_000L): PowerManager.WakeLock? {
        return runCatching {
            powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "RafiqAlMahatta::AlertPlaybackWakeLock"
            )?.apply {
                setReferenceCounted(false)
                acquire(timeoutMs)
            }
        }.getOrNull()
    }

    private fun releaseWakeLockSafely(wakeLock: PowerManager.WakeLock?) {
        runCatching {
            if (wakeLock != null && wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }

    private suspend fun playDangerSoundInternal(
        dangerSound: DangerAlarmSound,
        attributes: AudioAttributes,
        channel: AlertAudioChannel,
        softwareGain: Float
    ) {
        val rawResId = when (dangerSound) {
            DangerAlarmSound.DANGER_SIREN_KLAXON -> R.raw.alert_danger_klaxon
            DangerAlarmSound.DANGER_FIRE_ALARM_BELL -> R.raw.alert_danger_fire_alarm
            DangerAlarmSound.DANGER_EMERGENCY_SIREN -> R.raw.alert_danger_emergency_siren
            DangerAlarmSound.DANGER_ALARM_CLASSIC_BELL -> R.raw.alert_alarm_classic_bell
            DangerAlarmSound.DANGER_ALARM_DIGITAL_WAKEUP -> R.raw.alert_alarm_digital_wakeup
            DangerAlarmSound.DANGER_CLOCK_CHIME -> R.raw.alert_clock_chime_hourly
            DangerAlarmSound.DANGER_TIMER_COUNTDOWN -> R.raw.alert_timer_digital_countdown
            DangerAlarmSound.DANGER_TIMER_RING_BELL -> R.raw.alert_timer_ring_bell
        }
        val played = playRawResource(
            rawResId = rawResId,
            attributes = attributes,
            softwareGain = softwareGain,
            maxDurationMs = MAX_DANGER_ALARM_MS
        )
        if (!played && !stopRequested.get()) {
            playFallbackTone(channel)
        }
    }

    private suspend fun playChimeInternal(
        soundOption: AlertSoundOption,
        attributes: AudioAttributes,
        channel: AlertAudioChannel,
        customSoundUri: String?,
        softwareGain: Float
    ) {
        if (soundOption == AlertSoundOption.CUSTOM_DEVICE_AUDIO) {
            val playedCustom = if (!customSoundUri.isNullOrBlank()) {
                playCustomUri(customSoundUri, attributes, softwareGain)
            } else {
                false
            }
            if (playedCustom) return
            if (playRawResource(R.raw.alert_chime_airline_intro, attributes, softwareGain)) return
            playFallbackTone(channel)
            return
        }

        val rawResId = when (soundOption) {
            AlertSoundOption.CHIME_MUSICAL_INTRO -> R.raw.alert_chime_airline_intro
            AlertSoundOption.CHIME_CITYRAIL -> R.raw.alert_chime_cityrail
            AlertSoundOption.CHIME_DOORBELL_CC0 -> R.raw.alert_chime_doorbell_cc0
            AlertSoundOption.CHIME_VIBRANT_BELL_CC0 -> R.raw.alert_chime_vibrant_bell_cc0
            AlertSoundOption.CHIME_STATION -> R.raw.alert_chime_station
            AlertSoundOption.CHIME_GENTLE -> R.raw.alert_chime_gentle
            AlertSoundOption.CHIME_URGENT -> R.raw.alert_chime_urgent
            AlertSoundOption.ALARM_CLASSIC_BELL -> R.raw.alert_alarm_classic_bell
            AlertSoundOption.ALARM_DIGITAL_WAKEUP -> R.raw.alert_alarm_digital_wakeup
            AlertSoundOption.CLOCK_WESTMINSTER_CHIME -> R.raw.alert_clock_chime_hourly
            AlertSoundOption.CLOCK_TICK_BELL -> R.raw.alert_clock_cuckoo_tick
            AlertSoundOption.TIMER_DIGITAL_COUNTDOWN -> R.raw.alert_timer_digital_countdown
            AlertSoundOption.TIMER_RING_BELL -> R.raw.alert_timer_ring_bell
            AlertSoundOption.SYNTHESIZED_TONE -> null
            AlertSoundOption.CUSTOM_DEVICE_AUDIO -> null
        }

        if (rawResId == null) {
            playFallbackTone(channel)
            return
        }

        val played = playRawResource(rawResId, attributes, softwareGain)
        if (!played && !stopRequested.get()) {
            playFallbackTone(channel)
        }
    }

    private suspend fun playCustomUri(
        uriString: String,
        attributes: AudioAttributes,
        softwareGain: Float
    ): Boolean = withContext(Dispatchers.IO) {
        var player: MediaPlayer? = null
        try {
            val uri = Uri.parse(uriString)
            val completed = withTimeoutOrNull(MAX_CUSTOM_INTRO_MS) {
                suspendCancellableCoroutine { cont ->
                    try {
                        player = MediaPlayer().apply {
                            setAudioAttributes(attributes)
                            setDataSource(appContext, uri)
                            setVolume(softwareGain, softwareGain)
                            setOnCompletionListener { mp ->
                                runCatching { mp.release() }
                                activeMediaPlayer = null
                                player = null
                                if (cont.isActive) cont.resume(true)
                            }
                            setOnErrorListener { mp, _, _ ->
                                runCatching { mp.release() }
                                activeMediaPlayer = null
                                player = null
                                if (cont.isActive) cont.resume(false)
                                true
                            }
                            prepare()
                            activeMediaPlayer = this
                            start()
                        }
                        cont.invokeOnCancellation {
                            runCatching {
                                player?.stop()
                                player?.release()
                                activeMediaPlayer = null
                                player = null
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Custom audio URI playback failed", e)
                        runCatching { player?.release() }
                        activeMediaPlayer = null
                        player = null
                        if (cont.isActive) cont.resume(false)
                    }
                }
            }
            if (completed == null) {
                runCatching {
                    player?.stop()
                    player?.release()
                    activeMediaPlayer = null
                    player = null
                }
                true
            } else {
                completed
            }
        } catch (e: Exception) {
            Log.w(TAG, "Custom audio playback error", e)
            runCatching { player?.release() }
            activeMediaPlayer = null
            false
        }
    }

    private suspend fun playRawResource(
        rawResId: Int,
        attributes: AudioAttributes,
        softwareGain: Float = 1.0f,
        maxDurationMs: Long = 6_500L
    ): Boolean = withContext(Dispatchers.IO) {
        var player: MediaPlayer? = null
        val completed = withTimeoutOrNull(maxDurationMs) {
            suspendCancellableCoroutine { cont ->
                try {
                    val afd = appContext.resources.openRawResourceFd(rawResId)
                    if (afd == null) {
                        cont.resume(false)
                        return@suspendCancellableCoroutine
                    }
                    player = MediaPlayer().apply {
                        setAudioAttributes(attributes)
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                        setVolume(softwareGain, softwareGain)
                        setOnCompletionListener { mp ->
                            runCatching { mp.release() }
                            activeMediaPlayer = null
                            player = null
                            if (cont.isActive) cont.resume(true)
                        }
                        setOnErrorListener { mp, _, _ ->
                            runCatching { mp.release() }
                            activeMediaPlayer = null
                            player = null
                            if (cont.isActive) cont.resume(false)
                            true
                        }
                        prepare()
                        activeMediaPlayer = this
                        start()
                    }
                    cont.invokeOnCancellation {
                        runCatching {
                            player?.stop()
                            player?.release()
                            activeMediaPlayer = null
                            player = null
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Raw chime playback failed, falling back to ToneGenerator", e)
                    runCatching { player?.release() }
                    activeMediaPlayer = null
                    player = null
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
        if (completed == null) {
            runCatching {
                player?.stop()
                player?.release()
                activeMediaPlayer = null
            }
            true
        } else {
            completed
        }
    }

    private suspend fun playFallbackTone(channel: AlertAudioChannel) = withContext(Dispatchers.IO) {
        val streamType = resolveStreamType(channel)
        var toneGen: ToneGenerator? = null
        try {
            toneGen = ToneGenerator(streamType, 90)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 420)
            delay(460L)
        } catch (e: Exception) {
            Log.w(TAG, "Fallback ToneGenerator failed", e)
        } finally {
            runCatching { toneGen?.release() }
        }
    }

    private suspend fun speakAndAwait(
        text: String,
        language: AppLanguage,
        speechAttributes: AudioAttributes,
        channel: AlertAudioChannel,
        speechRate: Float,
        pitch: Float,
        softwareGain: Float = 1.0f
    ) {
        val ready = withTimeoutOrNull(4_000L) { ttsInitDeferred.await() } ?: false
        val engine = tts
        if (!ready || engine == null || stopRequested.get()) {
            Log.w(TAG, "TTS engine not ready or stopped; skipping speech")
            return
        }

        val targetLocale = resolveLocale(language)
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (targetLocale.language == "ar") {
                engine.setLanguage(Locale("ar"))
            } else {
                engine.setLanguage(Locale.getDefault())
            }
        }

        engine.setAudioAttributes(speechAttributes)
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

        val utteranceId = UUID.randomUUID().toString()
        val doneSignal = CompletableDeferred<Unit>()
        pendingUtterances[utteranceId] = doneSignal

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, resolveStreamType(channel))
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, softwareGain.coerceIn(0.1f, 1.0f))
        }

        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            pendingUtterances.remove(utteranceId)
            return
        }

        withTimeoutOrNull(15_000L) {
            doneSignal.await()
        }
        pendingUtterances.remove(utteranceId)
    }

    private fun resolveLocale(language: AppLanguage): Locale = when (language) {
        AppLanguage.ARABIC -> Locale("ar", "EG")
        AppLanguage.ENGLISH -> Locale.US
        AppLanguage.SYSTEM -> Locale.getDefault()
    }

    private fun buildAudioAttributes(
        channel: AlertAudioChannel,
        isSpeech: Boolean
    ): AudioAttributes {
        val usage = when (channel) {
            AlertAudioChannel.ALARM -> AudioAttributes.USAGE_ALARM
            AlertAudioChannel.MEDIA_DUCKING -> AudioAttributes.USAGE_MEDIA
        }
        val contentType = if (isSpeech) {
            AudioAttributes.CONTENT_TYPE_SPEECH
        } else {
            AudioAttributes.CONTENT_TYPE_SONIFICATION
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(contentType)
            .build()
    }

    private fun buildAudioFocusRequest(attributes: AudioAttributes): AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()

    fun stopSpeaking() {
        stopRequested.set(true)
        runCatching {
            activeMediaPlayer?.stop()
            activeMediaPlayer?.release()
            activeMediaPlayer = null
        }
        runCatching { tts?.stop() }
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()
    }

    fun shutdown() {
        stopSpeaking()
        runCatching { tts?.shutdown() }
        tts = null
    }

    companion object {
        private const val TAG = "AlertAudioManager"
        private const val MAX_CUSTOM_INTRO_MS = 6_000L
        private const val MAX_DANGER_ALARM_MS = 3_800L
        private const val REPEAT_GAP_MS = 2_000L
        const val MAX_CONTINUOUS_WAKEUP_CYCLES = 12
    }
}
