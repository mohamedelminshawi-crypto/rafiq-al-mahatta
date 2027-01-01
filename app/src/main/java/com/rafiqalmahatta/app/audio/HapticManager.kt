package com.rafiqalmahatta.app.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.VibrationPatternType

/**
 * Provides distinct, accessible vibration patterns so blind and low-vision users can distinguish
 * pre-alerts, primary alerts, and final/arrival alerts even in noisy trains or buses.
 */
class HapticManager(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun vibrateForAlert(stage: AlertStage, patternType: VibrationPatternType) {
        if (patternType == VibrationPatternType.OFF) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return

        val (timings, amplitudes) = buildPattern(stage, patternType)
        val effect = if (v.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(timings, amplitudes, -1)
        } else {
            VibrationEffect.createWaveform(timings, -1)
        }
        v.vibrate(effect)
    }

    fun cancel() {
        vibrator?.cancel()
    }

    private fun buildPattern(
        stage: AlertStage,
        patternType: VibrationPatternType
    ): Pair<LongArray, IntArray> {
        val baseAmplitude = when (patternType) {
            VibrationPatternType.GENTLE_PULSE -> 140
            VibrationPatternType.DISTINCT_DOUBLE -> 210
            VibrationPatternType.STRONG_URGENT -> 255
            VibrationPatternType.OFF -> 0
        }

        return when (stage) {
            AlertStage.PRE_ALERT -> {
                // Soft 2-beat tactile tap
                longArrayOf(0, 160, 140, 160) to
                    intArrayOf(0, baseAmplitude, 0, baseAmplitude)
            }
            AlertStage.PRIMARY_ALERT, AlertStage.EXTRA_ALERT, AlertStage.SNOOZE_REMINDER -> {
                // Clear rhythmic 3-beat alert pattern
                when (patternType) {
                    VibrationPatternType.GENTLE_PULSE ->
                        longArrayOf(0, 220, 140, 220) to
                            intArrayOf(0, baseAmplitude, 0, baseAmplitude)
                    VibrationPatternType.DISTINCT_DOUBLE ->
                        longArrayOf(0, 280, 140, 280, 140, 400) to
                            intArrayOf(0, baseAmplitude, 0, baseAmplitude, 0, 255)
                    VibrationPatternType.STRONG_URGENT ->
                        longArrayOf(0, 400, 120, 400, 120, 500) to
                            intArrayOf(0, 255, 0, 255, 0, 255)
                    VibrationPatternType.OFF -> longArrayOf(0) to intArrayOf(0)
                }
            }
            AlertStage.FINAL_ALERT, AlertStage.ARRIVAL -> {
                // Urgent 4-pulse escalating pattern signalling immediate preparation to alight
                longArrayOf(0, 350, 100, 350, 100, 350, 100, 600) to
                    intArrayOf(0, 230, 0, 255, 0, 255, 0, 255)
            }
        }
    }
}
