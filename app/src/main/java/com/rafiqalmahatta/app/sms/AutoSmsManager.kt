package com.rafiqalmahatta.app.sms

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

enum class SmsUpdateReason {
    TRIP_STARTED,
    QUARTER_DISTANCE,
    HALF_DISTANCE,
    DISTANCE_PROGRESS,
    ETA_CLOCK_CHANGED,
    APPROACHING_DESTINATION,
    TRAFFIC_DELAY,
    ARRIVED,
    MANUAL_NOW,
    TEST_MESSAGE
}

sealed interface SmsSendResult {
    data class Sent(val partsCount: Int, val usedSimSlot: Int? = null) : SmsSendResult
    data object MissingPermission : SmsSendResult
    data object InvalidPhoneNumber : SmsSendResult
    /**
     * Runtime SEND_SMS permission IS granted, yet Android/OEM blocked background SMS
     * (e.g., Dual-SIM without default SMS SIM, or sideloaded Restricted Settings / background SMS AppOp).
     */
    data class SecurityBlocked(val details: String) : SmsSendResult
    data class Failed(val reason: String) : SmsSendResult
}

/**
 * Abstract SMS delivery transport so trip notification workflows can be thoroughly unit-tested
 * (including delivery confirmation, network/cellular failure, and retry without false success).
 */
interface SmsTransport {
    suspend fun sendSmsConfirmed(rawPhoneNumber: String, message: String): SmsSendResult
}

/**
 * Configurable pools of natural, respectful, first-person Modern Standard Arabic (العربية الفصحى)
 * and English message templates per trip event.
 *
 * Strictly written in first-person singular ("أنا / I") with:
 * - Pure Modern Standard Arabic (الفصحى) — NO colloquial/Egyptian dialect.
 * - NO app name or automated signature.
 * - NO rigid bureaucratic phrases such as "نحيطكم علمًا".
 * - NO emojis or unnecessary decorations.
 * - Proper punctuation and live trip data placeholders.
 */
data class TripMessageTemplates(
    val tripStartedArVariants: List<String> = listOf(
        "بدأت رحلتي الآن، وأنا حاليًا في {current_location}، متجهًا إلى {destination}.\n\n" +
            "المدة المتوقعة للوصول هي حوالي {estimated_duration}.\n\n" +
            "سأحرص على إطلاعك على مستجدات الرحلة حتى أصل بسلام."
    ),
    val tripQuarterDistanceArVariants: List<String> = listOf(
        "أود أن أطمئنك، فقد قطعت الآن نحو ربع المسافة في رحلتي إلى {destination}.\n\n" +
            "موقعي الحالي هو {current_location}، والمدة المتبقية للوصول تُقدّر بحوالي {estimated_duration}.\n\n" +
            "سأوافيك بالمزيد من التحديثات خلال الرحلة."
    ),
    val tripHalfDistanceArVariants: List<String> = listOf(
        "أود أن أطمئنك، فقد قطعت الآن نحو نصف المسافة في رحلتي إلى {destination}.\n\n" +
            "موقعي الحالي هو {current_location}، والمدة المتبقية للوصول تُقدّر بحوالي {estimated_duration}.\n\n" +
            "الحمد لله، تسير الرحلة بخير، وسأخبرك عند حدوث أي مستجدات."
    ),
    val tripDelayedArVariants: List<String> = listOf(
        "أود إبلاغك بحدوث تأخير في رحلتي.\n\n" +
            "موقعي الحالي هو {current_location}، وقد بلغت مدة التأخير {delay_duration}.\n\n" +
            "ومن المتوقع وصولي إلى {destination} في {expected_arrival_time}.\n\n" +
            "سأوافيك بأي تحديثات جديدة بشأن موعد الوصول."
    ),
    val tripArrivedArVariants: List<String> = listOf(
        "الحمد لله، وصلت الآن بسلام إلى {destination}.\n\n" +
            "انتهت رحلتي ووصلت إلى وجهتي بحمد الله.\n\n" +
            "أردت أن أطمئنك بوصولي سالمًا."
    ),
    val tripDistanceProgressArVariants: List<String> = listOf(
        "أود أن أطمئنك بأنني في طريقي إلى {destination}، وموقعي الحالي هو {current_location}.\n\n" +
            "المدة المتبقية للوصول تُقدّر بحوالي {estimated_duration}، ومن المتوقع وصولي في {expected_arrival_time}."
    ),
    val tripApproachingArVariants: List<String> = listOf(
        "أقترب الآن من الوصول إلى {destination}، وموقعي الحالي هو {current_location}، والمدة المتبقية حوالي {estimated_duration}."
    ),
    val tripManualNowArVariants: List<String> = listOf(
        "أود إطلاعك على موقعي الحالي، فأنا الآن في {current_location} في طريقي إلى {destination}، ومن المتوقع وصولي في {expected_arrival_time}."
    ),
    val testMessageAr: String =
        "هذه رسالة تجريبية للتأكد من وصول رسائل الاطمئنان إليك بشكل سليم خلال رحلتي.",
    val tripStartedEnVariants: List<String> = listOf(
        "I have started my trip now and I am currently at {current_location}, heading to {destination}.\n\n" +
            "The estimated travel time is about {estimated_duration}.\n\n" +
            "I will keep you informed of any updates until I arrive safely."
    ),
    val tripQuarterDistanceEnVariants: List<String> = listOf(
        "I wanted to reassure you that I have now covered about a quarter of my trip to {destination}.\n\n" +
            "My current location is {current_location}, with about {estimated_duration} remaining.\n\n" +
            "I will share more updates along the way."
    ),
    val tripHalfDistanceEnVariants: List<String> = listOf(
        "I wanted to reassure you that I have now reached about halfway on my trip to {destination}.\n\n" +
            "My current location is {current_location}, with about {estimated_duration} remaining.\n\n" +
            "Everything is going well, and I will let you know if anything changes."
    ),
    val tripDelayedEnVariants: List<String> = listOf(
        "I wanted to let you know there is a delay in my trip.\n\n" +
            "My current location is {current_location}, and the delay is about {delay_duration}.\n\n" +
            "I now expect to reach {destination} at {expected_arrival_time}.\n\n" +
            "I will keep you updated if the arrival time changes again."
    ),
    val tripArrivedEnVariants: List<String> = listOf(
        "I have arrived safely at {destination}.\n\n" +
            "My trip is complete and I have reached my destination safely.\n\n" +
            "I wanted to reassure you of my safe arrival."
    ),
    val tripDistanceProgressEnVariants: List<String> = listOf(
        "I am on my way to {destination}. My current location is {current_location}, with about {estimated_duration} remaining."
    ),
    val tripApproachingEnVariants: List<String> = listOf(
        "I am approaching {destination}. My current location is {current_location}, with about {estimated_duration} remaining."
    ),
    val tripManualNowEnVariants: List<String> = listOf(
        "I am currently at {current_location} on my way to {destination}, expecting to arrive at {expected_arrival_time}."
    ),
    val testMessageEn: String =
        "This is a test message to confirm that my trip reassurance messages reach you properly."
)

/**
 * Pure-Kotlin SMS text formatter and phone validator (100% JVM unit-testable).
 *
 * Formats natural, respectful, first-person Modern Standard Arabic (الفصحى) or English messages
 * strictly from real trip data — never hardcoded placeholders, never app branding, never emojis —
 * and cleanly distinguishes delay duration from remaining ETA and expected arrival clock time.
 */
object AutoSmsFormatter {

    private val lastVariantByKey = mutableMapOf<String, Int>()

    @Synchronized
    internal fun pickVariant(
        variants: List<String>,
        selectionKey: String,
        random: kotlin.random.Random = kotlin.random.Random.Default,
        forcedIndex: Int? = null
    ): String {
        if (variants.isEmpty()) return ""
        if (variants.size == 1) return variants.first()
        if (forcedIndex != null) {
            return variants[forcedIndex.mod(variants.size)]
        }
        val previousIndex = lastVariantByKey[selectionKey]
        var chosen = random.nextInt(variants.size)
        if (previousIndex != null && chosen == previousIndex) {
            chosen = (chosen + 1 + random.nextInt(variants.size - 1)) % variants.size
        }
        lastVariantByKey[selectionKey] = chosen
        return variants[chosen]
    }

    fun sanitizePhoneNumber(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val sb = StringBuilder()
        trimmed.forEachIndexed { idx, ch ->
            when {
                ch == '+' && idx == 0 -> sb.append('+')
                ch in '0'..'9' -> sb.append(ch)
                ch in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                ch in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
            }
        }
        return sb.toString()
    }

    fun isValidPhoneNumber(raw: String): Boolean {
        val cleaned = sanitizePhoneNumber(raw)
        val digitsOnly = cleaned.count { it.isDigit() }
        return digitsOnly in 6..18
    }

    fun formatClockTime(targetMillis: Long, isArabic: Boolean): String {
        val locale = if (isArabic) Locale("ar", "EG") else Locale.US
        return SimpleDateFormat("hh:mm a", locale).format(Date(targetMillis))
    }

    /**
     * Formats duration in clear Modern Standard Arabic or English (supporting hours + minutes).
     */
    fun formatDuration(minutes: Int, isArabic: Boolean): String {
        val safeMinutes = minutes.coerceAtLeast(0)
        if (!isArabic) {
            if (safeMinutes == 0) return "less than a minute"
            val h = safeMinutes / 60
            val m = safeMinutes % 60
            return when {
                h == 0 -> if (m == 1) "1 minute" else "$m minutes"
                m == 0 -> if (h == 1) "1 hour" else "$h hours"
                else -> {
                    val hText = if (h == 1) "1 hour" else "$h hours"
                    val mText = if (m == 1) "1 minute" else "$m minutes"
                    "$hText and $mText"
                }
            }
        }

        if (safeMinutes < 60) {
            return AnnouncementFormatter.formatMinutesArabic(safeMinutes)
        }
        val hours = safeMinutes / 60
        val remMinutes = safeMinutes % 60
        val hoursText = when (hours) {
            1 -> "ساعة"
            2 -> "ساعتين"
            in 3..10 -> "$hours ساعات"
            else -> "$hours ساعة"
        }
        return if (remMinutes == 0) {
            hoursText
        } else {
            "$hoursText و${AnnouncementFormatter.formatMinutesArabic(remMinutes)}"
        }
    }

    fun resolveLocationLabel(
        currentPlaceName: String?,
        currentLocation: GeoPoint?,
        isArabic: Boolean
    ): String {
        val cleaned = currentPlaceName?.trim()
        if (!cleaned.isNullOrBlank()) {
            return cleaned
        }
        if (currentLocation != null && currentLocation.isValid()) {
            val lat = String.format(Locale.US, "%.5f", currentLocation.latitude)
            val lng = String.format(Locale.US, "%.5f", currentLocation.longitude)
            return if (isArabic) "موقع ($lat, $lng)" else "coordinates ($lat, $lng)"
        }
        return if (isArabic) "الطريق حاليًا" else "on the road"
    }

    fun formatTripSms(
        reason: SmsUpdateReason,
        destinationName: String,
        currentPlaceName: String?,
        currentLocation: GeoPoint?,
        estimatedMinutesRemaining: Int?,
        remainingDistanceMeters: Double?,
        trafficCondition: TrafficCondition = TrafficCondition.NORMAL,
        trafficDelayMinutes: Int = 0,
        previousArrivalClockMillis: Long? = null,
        etaShiftMinutes: Int = 0,
        language: AppLanguage = AppLanguage.ARABIC,
        nowMillis: Long = System.currentTimeMillis(),
        templates: TripMessageTemplates = TripMessageTemplates(),
        random: kotlin.random.Random = kotlin.random.Random.Default,
        forcedVariantIndex: Int? = null
    ): String {
        val isArabic = AnnouncementFormatter.isArabic(language)
        val cleanDestination = destinationName.trim()
        val locationText = resolveLocationLabel(currentPlaceName, currentLocation, isArabic)

        val estimatedDurationText = when {
            estimatedMinutesRemaining != null -> formatDuration(estimatedMinutesRemaining, isArabic)
            remainingDistanceMeters != null -> {
                val dist = AnnouncementFormatter.formatDistance(remainingDistanceMeters, language)
                if (isArabic) "مسافة $dist (تقدير الوقت غير متاح دون اتصال)" else "$dist away (live ETA unavailable offline)"
            }
            else -> if (isArabic) "وقت قريب" else "a short time"
        }

        val expectedArrivalClockText = if (estimatedMinutesRemaining != null) {
            val arrivalMillis = nowMillis + estimatedMinutesRemaining * 60_000L
            val clock = formatClockTime(arrivalMillis, isArabic)
            if (isArabic) "الساعة $clock" else clock
        } else if (remainingDistanceMeters != null) {
            val dist = AnnouncementFormatter.formatDistance(remainingDistanceMeters, language)
            if (isArabic) "وقت غير محدد بدقة حاليًا (المسافة المتبقية $dist)" else "not precisely available offline ($dist remaining)"
        } else {
            if (isArabic) "وقت غير محدد حاليًا" else "unavailable right now"
        }

        // Strict separation: delayDuration comes ONLY from actual delay minutes (never remaining ETA!)
        val effectiveDelayMinutes = when {
            trafficDelayMinutes > 0 -> trafficDelayMinutes
            etaShiftMinutes > 0 -> etaShiftMinutes
            previousArrivalClockMillis != null && estimatedMinutesRemaining != null -> {
                val newArrival = nowMillis + estimatedMinutesRemaining * 60_000L
                val diffMin = ((newArrival - previousArrivalClockMillis) / 60_000.0).toInt()
                if (diffMin > 0) diffMin else abs(etaShiftMinutes).coerceAtLeast(1)
            }
            else -> abs(etaShiftMinutes).coerceAtLeast(1)
        }
        val delayDurationText = formatDuration(effectiveDelayMinutes, isArabic)

        val langTag = if (isArabic) "ar" else "en"
        val rawTemplate = when (reason) {
            SmsUpdateReason.TEST_MESSAGE -> if (isArabic) templates.testMessageAr else templates.testMessageEn
            SmsUpdateReason.TRIP_STARTED -> pickVariant(
                variants = if (isArabic) templates.tripStartedArVariants else templates.tripStartedEnVariants,
                selectionKey = "start_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.QUARTER_DISTANCE -> pickVariant(
                variants = if (isArabic) templates.tripQuarterDistanceArVariants else templates.tripQuarterDistanceEnVariants,
                selectionKey = "quarter_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.HALF_DISTANCE -> pickVariant(
                variants = if (isArabic) templates.tripHalfDistanceArVariants else templates.tripHalfDistanceEnVariants,
                selectionKey = "half_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.TRAFFIC_DELAY,
            SmsUpdateReason.ETA_CLOCK_CHANGED -> pickVariant(
                variants = if (isArabic) templates.tripDelayedArVariants else templates.tripDelayedEnVariants,
                selectionKey = "delay_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.ARRIVED -> pickVariant(
                variants = if (isArabic) templates.tripArrivedArVariants else templates.tripArrivedEnVariants,
                selectionKey = "arrived_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.DISTANCE_PROGRESS -> pickVariant(
                variants = if (isArabic) templates.tripDistanceProgressArVariants else templates.tripDistanceProgressEnVariants,
                selectionKey = "dist_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.APPROACHING_DESTINATION -> pickVariant(
                variants = if (isArabic) templates.tripApproachingArVariants else templates.tripApproachingEnVariants,
                selectionKey = "approach_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
            SmsUpdateReason.MANUAL_NOW -> pickVariant(
                variants = if (isArabic) templates.tripManualNowArVariants else templates.tripManualNowEnVariants,
                selectionKey = "manual_$langTag",
                random = random,
                forcedIndex = forcedVariantIndex
            )
        }

        return rawTemplate
            .replace("{current_location}", locationText)
            .replace("{destination}", cleanDestination)
            .replace("{estimated_duration}", estimatedDurationText)
            .replace("{delay_duration}", delayDurationText)
            .replace("{expected_arrival_time}", expectedArrivalClockText)
            .trim()
    }
}

/**
 * Android SMS dispatcher using [SmsManager] with:
 * - Dual-SIM default SMS subscription resolution
 * - Unicode multipart support + single-part OEM fallback
 * - Real delivery confirmation via [PendingIntent] (`Activity.RESULT_OK`) so failed or
 *   no-service dispatches are NEVER falsely reported as sent.
 */
class AutoSmsManager(private val context: Context) : SmsTransport {

    private data class ResolvedSmsManager(
        val manager: SmsManager,
        val simSlotNumber: Int? // 1-based slot number (1 = SIM 1, 2 = SIM 2)
    )

    fun hasSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Sends an SMS directly from inside the app (preferring SIM slot 1 by default on Dual-SIM
     * devices) and awaits Android's [SmsManager] transmission confirmation callback
     * (`Activity.RESULT_OK`) before returning [SmsSendResult.Sent].
     *
     * Never claims success if the cellular modem reports NO_SERVICE, RADIO_OFF, GENERIC_FAILURE,
     * or fails to confirm transmission within [DEFAULT_CONFIRM_TIMEOUT_MS].
     */
    override suspend fun sendSmsConfirmed(
        rawPhoneNumber: String,
        message: String
    ): SmsSendResult {
        if (!hasSmsPermission()) {
            return SmsSendResult.MissingPermission
        }
        val cleaned = AutoSmsFormatter.sanitizePhoneNumber(rawPhoneNumber)
        if (!AutoSmsFormatter.isValidPhoneNumber(cleaned)) {
            return SmsSendResult.InvalidPhoneNumber
        }

        val managers = resolveSmsManagers()
        var lastSecurityError: SecurityException? = null
        var lastFailureReason: String? = null

        for (resolved in managers) {
            val smsManager = resolved.manager
            val parts = runCatching { smsManager.divideMessage(message) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: arrayListOf(message)

            val attempt = dispatchWithConfirmation(
                smsManager = smsManager,
                simSlotNumber = resolved.simSlotNumber,
                phoneNumber = cleaned,
                parts = parts,
                confirmTimeoutMs = DEFAULT_CONFIRM_TIMEOUT_MS
            )
            when (attempt) {
                is SmsSendResult.Sent -> return attempt
                is SmsSendResult.SecurityBlocked -> lastSecurityError = SecurityException(attempt.details)
                is SmsSendResult.Failed -> {
                    lastFailureReason = attempt.reason
                    if (attempt.reason.contains("NO_SERVICE") || attempt.reason.contains("RADIO_OFF")) {
                        return attempt
                    }
                }
                SmsSendResult.MissingPermission -> return attempt
                SmsSendResult.InvalidPhoneNumber -> return attempt
            }
        }

        if (lastSecurityError != null) {
            return SmsSendResult.SecurityBlocked(
                details = lastSecurityError.message?.take(120) ?: "Restricted by Android/OEM"
            )
        }
        return SmsSendResult.Failed(lastFailureReason ?: "تعذّر تأكيد إرسال الرسالة")
    }

    /**
     * Synchronous direct dispatch (preferring SIM slot 1 by default) for quick Settings test SMS.
     */
    fun sendSms(rawPhoneNumber: String, message: String): SmsSendResult {
        if (!hasSmsPermission()) {
            return SmsSendResult.MissingPermission
        }
        val cleaned = AutoSmsFormatter.sanitizePhoneNumber(rawPhoneNumber)
        if (!AutoSmsFormatter.isValidPhoneNumber(cleaned)) {
            return SmsSendResult.InvalidPhoneNumber
        }

        val managers = resolveSmsManagers()
        var lastSecurityError: SecurityException? = null
        var lastOtherError: Exception? = null

        for (resolved in managers) {
            val smsManager = resolved.manager
            try {
                val parts = smsManager.divideMessage(message)
                if (parts.isNullOrEmpty() || parts.size == 1) {
                    smsManager.sendTextMessage(cleaned, null, message, null, null)
                    return SmsSendResult.Sent(partsCount = 1, usedSimSlot = resolved.simSlotNumber)
                }
                try {
                    smsManager.sendMultipartTextMessage(cleaned, null, parts, null, null)
                    return SmsSendResult.Sent(partsCount = parts.size, usedSimSlot = resolved.simSlotNumber)
                } catch (multiErr: Exception) {
                    var sentParts = 0
                    for (part in parts) {
                        smsManager.sendTextMessage(cleaned, null, part, null, null)
                        sentParts++
                    }
                    if (sentParts > 0) {
                        return SmsSendResult.Sent(partsCount = sentParts, usedSimSlot = resolved.simSlotNumber)
                    }
                    throw multiErr
                }
            } catch (se: SecurityException) {
                lastSecurityError = se
            } catch (e: Exception) {
                lastOtherError = e
            }
        }

        if (lastSecurityError != null) {
            return SmsSendResult.SecurityBlocked(
                details = lastSecurityError.message?.take(120) ?: "Restricted by Android/OEM"
            )
        }
        return SmsSendResult.Failed(lastOtherError?.message ?: "SMS send error")
    }

    private suspend fun dispatchWithConfirmation(
        smsManager: SmsManager,
        simSlotNumber: Int?,
        phoneNumber: String,
        parts: ArrayList<String>,
        confirmTimeoutMs: Long
    ): SmsSendResult {
        val action = "${context.packageName}.SMS_SENT_${UUID.randomUUID()}"
        val totalParts = parts.size.coerceAtLeast(1)
        val okCount = AtomicInteger(0)
        val completion = CompletableDeferred<SmsSendResult>()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (completion.isCompleted) return
                when (resultCode) {
                    Activity.RESULT_OK -> {
                        if (okCount.incrementAndGet() >= totalParts) {
                            completion.complete(
                                SmsSendResult.Sent(partsCount = totalParts, usedSimSlot = simSlotNumber)
                            )
                        }
                    }
                    SmsManager.RESULT_ERROR_NO_SERVICE -> {
                        completion.complete(SmsSendResult.Failed("NO_SERVICE: لا توجد شبكة اتصال لإرسال الرسالة"))
                    }
                    SmsManager.RESULT_ERROR_RADIO_OFF -> {
                        completion.complete(SmsSendResult.Failed("RADIO_OFF: الشبكة مغلقة أو وضع الطيران مفعّل"))
                    }
                    SmsManager.RESULT_ERROR_NULL_PDU -> {
                        completion.complete(SmsSendResult.Failed("NULL_PDU: تعذّر تجهيز حزمة الرسالة"))
                    }
                    SmsManager.RESULT_ERROR_GENERIC_FAILURE -> {
                        completion.complete(SmsSendResult.Failed("GENERIC_FAILURE: فشل إرسال الرسالة عبر الشبكة"))
                    }
                    else -> {
                        completion.complete(SmsSendResult.Failed("SMS_ERROR_$resultCode: لم ينجح إرسال الرسالة"))
                    }
                }
            }
        }

        val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        return try {
            try {
                if (totalParts == 1) {
                    val sentIntent = PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(action).setPackage(context.packageName),
                        flags
                    )
                    smsManager.sendTextMessage(phoneNumber, null, parts.first(), sentIntent, null)
                } else {
                    val sentIntents = ArrayList<PendingIntent>(totalParts)
                    for (i in 0 until totalParts) {
                        sentIntents.add(
                            PendingIntent.getBroadcast(
                                context,
                                i,
                                Intent(action).setPackage(context.packageName),
                                flags
                            )
                        )
                    }
                    try {
                        smsManager.sendMultipartTextMessage(phoneNumber, null, parts, sentIntents, null)
                    } catch (_: Exception) {
                        // Single-part fallback for OEM Dual-SIM ROMs
                        for (i in 0 until totalParts) {
                            smsManager.sendTextMessage(phoneNumber, null, parts[i], sentIntents[i], null)
                        }
                    }
                }
            } catch (se: SecurityException) {
                return SmsSendResult.SecurityBlocked(se.message?.take(120) ?: "Restricted by Android/OEM")
            } catch (e: Exception) {
                return SmsSendResult.Failed(e.message ?: "SMS dispatch error")
            }

            withTimeoutOrNull(confirmTimeoutMs) { completion.await() }
                ?: SmsSendResult.Failed("لم يتم تأكيد إرسال الرسالة من الشبكة خلال المهلة المحددة")
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    /**
     * Opens the device's default Messages app pre-filled with recipient & body as an explicit manual
     * backup ONLY when the user taps the fallback button.
     */
    fun openSmsComposerFallback(rawPhoneNumber: String, message: String): Boolean {
        val cleaned = AutoSmsFormatter.sanitizePhoneNumber(rawPhoneNumber)
        if (!AutoSmsFormatter.isValidPhoneNumber(cleaned)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$cleaned")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun resolveSmsManagers(): List<ResolvedSmsManager> {
        val list = mutableListOf<ResolvedSmsManager>()
        val seenSubIds = mutableSetOf<Int>()

        fun createForSub(subId: Int): SmsManager? {
            if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subId <= 0) return null
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val base = runCatching { context.getSystemService(SmsManager::class.java) }.getOrNull()
                base?.let { runCatching { it.createForSubscriptionId(subId) }.getOrNull() }
            } else {
                runCatching { SmsManager.getSmsManagerForSubscriptionId(subId) }.getOrNull()
            }
        }

        // Priority 1: Explicitly pick SIM Slot 1 (index 0) first, then other active SIM slots in order
        if (hasPhoneStatePermission()) {
            val subManager = runCatching {
                context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            }.getOrNull()
            val activeSubs = runCatching { subManager?.activeSubscriptionInfoList }.getOrNull()
                .orEmpty()
                .sortedBy { it.simSlotIndex }

            for (sub in activeSubs) {
                if (seenSubIds.add(sub.subscriptionId)) {
                    createForSub(sub.subscriptionId)?.let { mgr ->
                        list += ResolvedSmsManager(mgr, simSlotNumber = sub.simSlotIndex + 1)
                    }
                }
            }
        }

        // Priority 2: Device's configured Default SMS Subscription ID (if not already added)
        val defaultSmsSubId = runCatching { SmsManager.getDefaultSmsSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
            defaultSmsSubId > 0 &&
            seenSubIds.add(defaultSmsSubId)
        ) {
            createForSub(defaultSmsSubId)?.let { mgr ->
                list += ResolvedSmsManager(mgr, simSlotNumber = null)
            }
        }

        // Priority 3: System default SmsManager fallback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { context.getSystemService(SmsManager::class.java) }.getOrNull()?.let { base ->
                if (list.none { it.manager === base }) {
                    list += ResolvedSmsManager(base, simSlotNumber = null)
                }
            }
        }
        runCatching { SmsManager.getDefault() }.getOrNull()?.let { def ->
            if (list.none { it.manager === def }) {
                list += ResolvedSmsManager(def, simSlotNumber = null)
            }
        }
        return list
    }

    companion object {
        private const val DEFAULT_CONFIRM_TIMEOUT_MS = 15_000L
    }
}
