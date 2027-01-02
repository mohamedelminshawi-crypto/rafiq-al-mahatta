package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AlertTriggerReason
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TripSnapshot
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Formats natural spoken TTS messages and concise TalkBack announcements in Arabic and English.
 */
object AnnouncementFormatter {

    fun isArabic(language: AppLanguage, systemLocale: Locale = Locale.getDefault()): Boolean =
        when (language) {
            AppLanguage.ARABIC -> true
            AppLanguage.ENGLISH -> false
            AppLanguage.SYSTEM -> systemLocale.language.equals("ar", ignoreCase = true)
        }

    fun formatAlertAnnouncement(
        event: FiredAlertEvent,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        return if (arabic) {
            formatArabicAlert(event)
        } else {
            formatEnglishAlert(event)
        }
    }

    /**
     * Formats a calm periodic spoken announcement stating the passenger's current location/place
     * plus remaining time/distance toward their destination.
     */
    fun formatPeriodicLocationAnnouncement(
        currentPlaceName: String,
        destinationName: String,
        estimatedMinutesRemaining: Int?,
        remainingDistanceMeters: Double?,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        val distText = remainingDistanceMeters?.let { formatDistance(it, language, systemLocale) }

        return if (arabic) {
            buildString {
                append("موقعك الحالي: $currentPlaceName. ")
                when {
                    estimatedMinutesRemaining != null && distText != null ->
                        append("متبقي حوالي ${formatMinutesArabic(estimatedMinutesRemaining)} ومسافة $distText للوصول إلى $destinationName.")
                    estimatedMinutesRemaining != null ->
                        append("متبقي حوالي ${formatMinutesArabic(estimatedMinutesRemaining)} للوصول إلى $destinationName.")
                    distText != null ->
                        append("متبقي مسافة $distText للوصول إلى $destinationName.")
                    else ->
                        append("أنت في الطريق إلى $destinationName.")
                }
            }
        } else {
            buildString {
                append("Current location: $currentPlaceName. ")
                when {
                    estimatedMinutesRemaining != null && distText != null -> {
                        val unit = if (estimatedMinutesRemaining == 1) "minute" else "minutes"
                        append("About $estimatedMinutesRemaining $unit and $distText remaining to $destinationName.")
                    }
                    estimatedMinutesRemaining != null -> {
                        val unit = if (estimatedMinutesRemaining == 1) "minute" else "minutes"
                        append("About $estimatedMinutesRemaining $unit remaining to $destinationName.")
                    }
                    distText != null ->
                        append("$distText remaining to $destinationName.")
                    else ->
                        append("Heading toward $destinationName.")
                }
            }
        }
    }

    /**
     * Formats an on-demand spoken readout when the passenger taps "Read Status Aloud".
     */
    fun formatLiveStatusReadout(
        snapshot: TripSnapshot,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        val placePart = snapshot.currentPlaceName?.takeIf { it.isNotBlank() }
        val modePart = if (snapshot.trackingMode == TrackingMode.ONLINE_ETA) {
            if (arabic) "الوضع المباشر" else "Online ETA mode"
        } else {
            if (arabic) "وضع المسافة بدون إنترنت" else "Offline distance mode"
        }
        val base = formatPeriodicLocationAnnouncement(
            currentPlaceName = placePart ?: if (arabic) "جارٍ تحديد المكان" else "Acquiring location",
            destinationName = snapshot.config.destination.name,
            estimatedMinutesRemaining = snapshot.estimatedMinutesRemaining,
            remainingDistanceMeters = snapshot.remainingDistanceMeters,
            language = language,
            systemLocale = systemLocale
        )
        return if (arabic) "$base ($modePart)." else "$base ($modePart)."
    }

    fun formatSampleVoiceTest(
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        return if (isArabic(language, systemLocale)) {
            "مرحباً بك في رفيق المحطة. هذا اختبار للنطق الصوتي: متبقي حوالي 5 دقائق على الوصول إلى محطة الشهداء."
        } else {
            "Welcome to Rafiq Al-Mahatta. Voice test: about 5 minutes remaining to Al-Shohadaa Station."
        }
    }

    /**
     * Exact spoken trip-start announcement played right after the calm trip-start sound effect.
     * Uses only real available trip data and cleanly omits any field not yet available.
     */
    fun formatTripStartVoiceAnnouncement(
        currentPlaceName: String?,
        destinationName: String,
        estimatedMinutesRemaining: Int?,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        val cleanPlace = currentPlaceName?.trim()?.takeIf { it.isNotBlank() }
        val cleanDest = destinationName.trim()
        return if (arabic) {
            buildString {
                append("بدأت الرحلة بنجاح.")
                if (cleanPlace != null) {
                    append(" موقعك الحالي هو $cleanPlace.")
                }
                if (cleanDest.isNotBlank()) {
                    append(" وجهتك المحددة هي $cleanDest.")
                }
                if (estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
                    append(" والوقت المتوقع للوصول هو ${com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatDuration(estimatedMinutesRemaining, true)}.")
                }
                append(" نتمنى لك رحلة آمنة.")
            }
        } else {
            buildString {
                append("Trip started successfully.")
                if (cleanPlace != null) {
                    append(" Your current location is $cleanPlace.")
                }
                if (cleanDest.isNotBlank()) {
                    append(" Your destination is $cleanDest.")
                }
                if (estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
                    append(" Estimated travel time is ${com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatDuration(estimatedMinutesRemaining, false)}.")
                }
                append(" Have a safe trip.")
            }
        }
    }

    fun formatQuarterDistanceVoiceAnnouncement(
        currentPlaceName: String?,
        destinationName: String,
        estimatedMinutesRemaining: Int?,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        val cleanPlace = currentPlaceName?.trim()?.takeIf { it.isNotBlank() }
        return if (arabic) {
            buildString {
                append("لقد قطعت ربع المسافة نحو $destinationName.")
                if (cleanPlace != null) append(" موقعك الحالي هو $cleanPlace.")
                if (estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
                    append(" والمدة المتبقية للوصول حوالي ${com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatDuration(estimatedMinutesRemaining, true)}.")
                }
            }
        } else {
            buildString {
                append("You have completed a quarter of your trip to $destinationName.")
                if (cleanPlace != null) append(" Current location: $cleanPlace.")
                if (estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
                    append(" About ${com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatDuration(estimatedMinutesRemaining, false)} remaining.")
                }
            }
        }
    }

    fun formatHalfDistanceVoiceAnnouncement(
        currentPlaceName: String?,
        destinationName: String,
        estimatedMinutesRemaining: Int?,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        val cleanPlace = currentPlaceName?.trim()?.takeIf { it.isNotBlank() }
        return if (arabic) {
            buildString {
                append("لقد وصلت إلى منتصف الرحلة نحو $destinationName.")
                if (cleanPlace != null) append(" موقعك الحالي هو $cleanPlace.")
                if (estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
                    append(" والمدة المتبقية للوصول حوالي ${com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatDuration(estimatedMinutesRemaining, true)}.")
                }
            }
        } else {
            buildString {
                append("You have reached the halfway point to $destinationName.")
                if (cleanPlace != null) append(" Current location: $cleanPlace.")
                if (estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
                    append(" About ${com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatDuration(estimatedMinutesRemaining, false)} remaining.")
                }
            }
        }
    }

    fun formatArrivalAutoCloseVoiceAnnouncement(
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        return if (isArabic(language, systemLocale)) {
            "تم الوصول إلى وجهتك بنجاح، وانتهت الرحلة. جارٍ العودة إلى الشاشة الرئيسية."
        } else {
            "You have arrived at your destination safely, and the trip is complete. Returning to the home screen."
        }
    }

    fun formatDistance(
        meters: Double,
        language: AppLanguage,
        systemLocale: Locale = Locale.getDefault()
    ): String {
        val arabic = isArabic(language, systemLocale)
        return if (meters >= 1000.0) {
            val km = meters / 1000.0
            val formatted = String.format(Locale.US, "%.1f", km)
            if (arabic) "$formatted كيلومتر" else "$formatted km"
        } else {
            val rounded = ((meters / 10.0).roundToInt() * 10).coerceAtLeast(10)
            if (arabic) "$rounded متر" else "$rounded meters"
        }
    }

    fun formatMinutesArabic(minutes: Int): String = when (minutes) {
        0 -> "أقل من دقيقة"
        1 -> "دقيقة واحدة"
        2 -> "دقيقتين"
        in 3..10 -> "$minutes دقائق"
        else -> "$minutes دقيقة"
    }

    private fun formatArabicAlert(event: FiredAlertEvent): String {
        val place = event.destinationName
        val distanceText = formatDistance(event.remainingDistanceMeters, AppLanguage.ARABIC)

        if (event.stage == AlertStage.ARRIVAL) {
            return "لقد وصلت الآن إلى $place. استعد للنزول."
        }

        val prefix = when (event.stage) {
            AlertStage.PRE_ALERT -> "تنبيه مسبق: "
            AlertStage.EXTRA_ALERT -> "تنبيه إيقاظ إضافي: "
            AlertStage.PRIMARY_ALERT -> "تنبيه الوصول: "
            AlertStage.FINAL_ALERT -> "تنبيه أخير، استعد للنزول: "
            AlertStage.SNOOZE_REMINDER -> "تذكير بعد الغفوة: "
            AlertStage.ARRIVAL -> ""
        }

        return when (event.reason) {
            AlertTriggerReason.ETA_THRESHOLD -> {
                val mins = event.estimatedMinutesRemaining
                if (mins != null) {
                    "${prefix}متبقي حوالي ${formatMinutesArabic(mins)} على الوصول إلى $place."
                } else {
                    "${prefix}أنت على بُعد $distanceText من $place."
                }
            }
            AlertTriggerReason.OFFLINE_DISTANCE_FALLBACK -> {
                "${prefix}وضع المسافة بدون إنترنت. أنت على بُعد $distanceText من $place."
            }
            AlertTriggerReason.GEOFENCE_ENTRY -> {
                "${prefix}لقد دخلت نطاق الوصول على بُعد حوالي $distanceText من $place."
            }
            AlertTriggerReason.SNOOZE_EXPIRED -> {
                val mins = event.estimatedMinutesRemaining
                if (mins != null) {
                    "${prefix}متبقي حوالي ${formatMinutesArabic(mins)} على الوصول إلى $place."
                } else {
                    "${prefix}أنت الآن على بُعد $distanceText من $place."
                }
            }
        }
    }

    private fun formatEnglishAlert(event: FiredAlertEvent): String {
        val place = event.destinationName
        val distanceText = formatDistance(event.remainingDistanceMeters, AppLanguage.ENGLISH)

        if (event.stage == AlertStage.ARRIVAL) {
            return "You have arrived at $place. Please prepare to get off."
        }

        val prefix = when (event.stage) {
            AlertStage.PRE_ALERT -> "Heads up: "
            AlertStage.EXTRA_ALERT -> "Extra wake-up alert: "
            AlertStage.PRIMARY_ALERT -> "Arrival alert: "
            AlertStage.FINAL_ALERT -> "Final alert, prepare to get off: "
            AlertStage.SNOOZE_REMINDER -> "Snooze reminder: "
            AlertStage.ARRIVAL -> ""
        }

        return when (event.reason) {
            AlertTriggerReason.ETA_THRESHOLD -> {
                val mins = event.estimatedMinutesRemaining
                if (mins != null) {
                    val unit = if (mins == 1) "minute" else "minutes"
                    "${prefix}About $mins $unit remaining to $place."
                } else {
                    "${prefix}You are $distanceText away from $place."
                }
            }
            AlertTriggerReason.OFFLINE_DISTANCE_FALLBACK -> {
                "${prefix}Offline distance mode. You are $distanceText away from $place."
            }
            AlertTriggerReason.GEOFENCE_ENTRY -> {
                "${prefix}Entered arrival zone, about $distanceText from $place."
            }
            AlertTriggerReason.SNOOZE_EXPIRED -> {
                val mins = event.estimatedMinutesRemaining
                if (mins != null) {
                    val unit = if (mins == 1) "minute" else "minutes"
                    "${prefix}About $mins $unit remaining to $place."
                } else {
                    "${prefix}You are now $distanceText from $place."
                }
            }
        }
    }
}
