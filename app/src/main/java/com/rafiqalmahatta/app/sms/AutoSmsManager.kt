package com.rafiqalmahatta.app.sms

import android.Manifest
import android.content.Context
import android.content.Intent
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class SmsUpdateReason {
    TRIP_STARTED,
    DISTANCE_PROGRESS,
    ETA_CLOCK_CHANGED,
    APPROACHING_DESTINATION,
    TRAFFIC_DELAY,
    ARRIVED,
    MANUAL_NOW,
    TEST_MESSAGE
}

sealed interface SmsSendResult {
    data class Sent(val partsCount: Int) : SmsSendResult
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
 * Pure-Kotlin SMS text formatter and phone validator (100% JVM unit-testable).
 * Produces concise, high-clarity Arabic & English SMS updates with current street/area,
 * clickable Google Maps link, exact arrival clock time (and previous vs new clock time on shifts),
 * distance remaining, and clear arrival confirmation.
 */
object AutoSmsFormatter {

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
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val isArabic = AnnouncementFormatter.isArabic(language)

        if (reason == SmsUpdateReason.TEST_MESSAGE) {
            return if (isArabic) {
                "رفيق المحطة: رسالة SMS تجريبية للتأكد من وصول تحديثات الموقع وموعد الوصول تلقائياً."
            } else {
                "Rafiq Al-Mahatta: Test SMS confirming automatic location and ETA updates are working."
            }
        }

        if (reason == SmsUpdateReason.ARRIVED) {
            val arrivalClock = formatClockTime(nowMillis, isArabic)
            val lines = mutableListOf<String>()
            if (isArabic) {
                lines += "رفيق المحطة — تم الوصول"
                lines += "لقد وصلت الآن إلى المكان المحدد: $destinationName ($arrivalClock)."
            } else {
                lines += "Rafiq Al-Mahatta — Arrived"
                lines += "I have arrived at $destinationName ($arrivalClock)."
            }
            if (currentLocation != null && currentLocation.isValid()) {
                val lat = String.format(Locale.US, "%.5f", currentLocation.latitude)
                val lng = String.format(Locale.US, "%.5f", currentLocation.longitude)
                lines += "https://maps.google.com/?q=$lat,$lng"
            }
            return lines.joinToString("\n")
        }

        val header = when (reason) {
            SmsUpdateReason.TRIP_STARTED -> if (isArabic) "رفيق المحطة — بدأت رحلتي" else "Rafiq Al-Mahatta — Trip Started"
            SmsUpdateReason.DISTANCE_PROGRESS -> if (isArabic) "رفيق المحطة — تحديث المسافة والموقع" else "Rafiq Al-Mahatta — Distance & Location Update"
            SmsUpdateReason.ETA_CLOCK_CHANGED -> if (isArabic) "رفيق المحطة — تغيّر موعد الوصول" else "Rafiq Al-Mahatta — Arrival Time Updated"
            SmsUpdateReason.APPROACHING_DESTINATION -> if (isArabic) "رفيق المحطة — اقتربت من الوصول" else "Rafiq Al-Mahatta — Approaching Destination"
            SmsUpdateReason.TRAFFIC_DELAY -> if (isArabic) "رفيق المحطة — تنبيه تأخير على الطريق" else "Rafiq Al-Mahatta — Traffic Delay Alert"
            SmsUpdateReason.MANUAL_NOW -> if (isArabic) "رفيق المحطة — موقعي الحالي" else "Rafiq Al-Mahatta — Live Location"
            SmsUpdateReason.ARRIVED, SmsUpdateReason.TEST_MESSAGE -> ""
        }

        val parts = mutableListOf(header)
        parts += if (isArabic) "الوجهة: $destinationName" else "Destination: $destinationName"

        if (!currentPlaceName.isNullOrBlank()) {
            parts += if (isArabic) "الموقع الحالي: $currentPlaceName" else "Current place: $currentPlaceName"
        }

        // Explicit old vs new arrival clock comparison when arrival time shifted
        if (reason == SmsUpdateReason.ETA_CLOCK_CHANGED &&
            previousArrivalClockMillis != null &&
            estimatedMinutesRemaining != null
        ) {
            val newArrivalMillis = nowMillis + estimatedMinutesRemaining * 60_000L
            val oldClock = formatClockTime(previousArrivalClockMillis, isArabic)
            val newClock = formatClockTime(newArrivalMillis, isArabic)
            val absShift = abs(etaShiftMinutes).coerceAtLeast(1)
            val shiftDetail = if (isArabic) {
                val minsText = AnnouncementFormatter.formatMinutesArabic(absShift)
                if (etaShiftMinutes >= 0) "تأخير $minsText" else "أبكر بـ $minsText"
            } else {
                if (etaShiftMinutes >= 0) "+$absShift min later" else "$absShift min earlier"
            }
            parts += if (isArabic) {
                "موعد الوصول: كان $oldClock ← أصبح $newClock ($shiftDetail)"
            } else {
                "Arrival time: was $oldClock -> now $newClock ($shiftDetail)"
            }
        } else if (estimatedMinutesRemaining != null) {
            val arrivalMillis = nowMillis + estimatedMinutesRemaining * 60_000L
            val arrivalClock = formatClockTime(arrivalMillis, isArabic)
            parts += if (isArabic) {
                "موعد الوصول المتوقع: الساعة $arrivalClock (خلال ${AnnouncementFormatter.formatMinutesArabic(estimatedMinutesRemaining)})"
            } else {
                "Expected arrival: $arrivalClock (~$estimatedMinutesRemaining min)"
            }
        }

        if (remainingDistanceMeters != null) {
            val distText = AnnouncementFormatter.formatDistance(remainingDistanceMeters, language)
            parts += if (isArabic) "المسافة المتبقية: $distText" else "Distance remaining: $distText"
        }

        if (trafficCondition != TrafficCondition.NORMAL || reason == SmsUpdateReason.TRAFFIC_DELAY) {
            val delayNote = when (trafficCondition) {
                TrafficCondition.ROAD_STANDSTILL -> if (isArabic) {
                    if (trafficDelayMinutes > 0) {
                        "حالة الطريق: توقف/زحام شديد (تأخير ~${AnnouncementFormatter.formatMinutesArabic(trafficDelayMinutes)})"
                    } else {
                        "حالة الطريق: توقف أو زحام شديد قد يكون بسبب حادث أو عطل"
                    }
                } else {
                    if (trafficDelayMinutes > 0) "Traffic: Road standstill (~+$trafficDelayMinutes min delay)"
                    else "Traffic: Prolonged standstill / possible road incident"
                }
                TrafficCondition.SEVERE_INCIDENT -> if (isArabic) {
                    "حالة الطريق: زحام شديد أو حادث (تأخير ~${AnnouncementFormatter.formatMinutesArabic(trafficDelayMinutes.coerceAtLeast(1))})"
                } else {
                    "Traffic: Severe congestion / incident (~+${trafficDelayMinutes.coerceAtLeast(1)} min delay)"
                }
                else -> if (isArabic) {
                    if (trafficDelayMinutes > 0) {
                        "حالة الطريق: زحام مروري (تأخير ~${AnnouncementFormatter.formatMinutesArabic(trafficDelayMinutes)})"
                    } else {
                        "حالة الطريق: بطء وزحام على الطريق"
                    }
                } else {
                    if (trafficDelayMinutes > 0) "Traffic: Heavy congestion (~+$trafficDelayMinutes min delay)"
                    else "Traffic: Heavy traffic slowdown"
                }
            }
            parts += delayNote
        }

        if (currentLocation != null && currentLocation.isValid()) {
            val lat = String.format(Locale.US, "%.5f", currentLocation.latitude)
            val lng = String.format(Locale.US, "%.5f", currentLocation.longitude)
            parts += "https://maps.google.com/?q=$lat,$lng"
        }

        return parts.joinToString("\n")
    }
}

/**
 * Android SMS dispatcher using [SmsManager] with Dual-SIM subscription resolution,
 * Unicode multipart support for Arabic messages, single-part fallback, and accurate error reporting.
 */
class AutoSmsManager(private val context: Context) {

    fun hasSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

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

        for (smsManager in managers) {
            try {
                val parts = smsManager.divideMessage(message)
                if (parts.isNullOrEmpty() || parts.size == 1) {
                    smsManager.sendTextMessage(cleaned, null, message, null, null)
                    return SmsSendResult.Sent(partsCount = 1)
                }
                try {
                    smsManager.sendMultipartTextMessage(cleaned, null, parts, null, null)
                    return SmsSendResult.Sent(partsCount = parts.size)
                } catch (multiErr: Exception) {
                    // Fallback for OEM ROMs where sendMultipartTextMessage fails on Dual-SIM / Unicode
                    var sentParts = 0
                    for (part in parts) {
                        smsManager.sendTextMessage(cleaned, null, part, null, null)
                        sentParts++
                    }
                    if (sentParts > 0) {
                        return SmsSendResult.Sent(partsCount = sentParts)
                    }
                    throw multiErr
                }
            } catch (se: SecurityException) {
                lastSecurityError = se
            } catch (e: Exception) {
                lastOtherError = e
            }
        }

        // Permission IS granted (checked at top), so a SecurityException means OEM/Dual-SIM/AppOps restriction
        if (lastSecurityError != null) {
            return SmsSendResult.SecurityBlocked(
                details = lastSecurityError.message?.take(120) ?: "Restricted by Android/OEM"
            )
        }
        return SmsSendResult.Failed(lastOtherError?.message ?: "SMS send error")
    }

    /**
     * Opens the device's default Messages app pre-filled with recipient & body as a guaranteed backup
     * if the phone's OEM restricts background SMS for sideloaded APKs.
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

    @Suppress("DEPRECATION")
    private fun resolveSmsManagers(): List<SmsManager> {
        val list = mutableListOf<SmsManager>()
        val defaultSmsSubId = runCatching { SmsManager.getDefaultSmsSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = runCatching { context.getSystemService(SmsManager::class.java) }.getOrNull()
            if (base != null && defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSmsSubId > 0) {
                runCatching { base.createForSubscriptionId(defaultSmsSubId) }.getOrNull()?.let { list += it }
            }
            if (base != null) {
                list += base
            }
        } else {
            if (defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSmsSubId > 0) {
                runCatching { SmsManager.getSmsManagerForSubscriptionId(defaultSmsSubId) }.getOrNull()?.let { list += it }
            }
        }
        runCatching { SmsManager.getDefault() }.getOrNull()?.let { def ->
            if (list.none { it === def }) list += def
        }
        return list
    }
}
