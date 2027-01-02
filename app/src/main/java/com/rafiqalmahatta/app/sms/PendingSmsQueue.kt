package com.rafiqalmahatta.app.sms

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class QueuedSmsMessage(
    val idempotencyKey: String,
    val recipientName: String,
    val recipientPhone: String,
    val body: String,
    val reason: SmsUpdateReason,
    val createdAtMillis: Long,
    val attempts: Int = 0,
    val maxAttempts: Int = 5,
    val nextRetryAfterMillis: Long = 0L
)

data class SmsRetryDrainResult(
    val confirmedKeys: List<String>,
    val remainingCount: Int,
    val permanentlyDroppedCount: Int
)

/**
 * Persistent idempotent retry queue for failed SMS deliveries (e.g. during temporary loss
 * of cellular/network service, including post-arrival confirmation messages so arrival
 * auto-close is never blocked by a temporary transmission failure).
 */
interface PendingSmsQueue {
    fun enqueue(item: QueuedSmsMessage)
    fun getAll(): List<QueuedSmsMessage>
    fun remove(idempotencyKey: String)
    fun clear()
    suspend fun drainDue(nowMillis: Long, transport: SmsTransport): SmsRetryDrainResult
}

/**
 * Pure-Kotlin in-memory implementation for deterministic JVM unit tests.
 */
class InMemoryPendingSmsQueue(
    private val retryBackoffMs: Long = 60_000L
) : PendingSmsQueue {
    private val items = linkedMapOf<String, QueuedSmsMessage>()

    override fun enqueue(item: QueuedSmsMessage) {
        if (!items.containsKey(item.idempotencyKey)) {
            items[item.idempotencyKey] = item
        }
    }

    override fun getAll(): List<QueuedSmsMessage> = items.values.toList()

    override fun remove(idempotencyKey: String) {
        items.remove(idempotencyKey)
    }

    override fun clear() {
        items.clear()
    }

    override suspend fun drainDue(nowMillis: Long, transport: SmsTransport): SmsRetryDrainResult {
        val confirmed = mutableListOf<String>()
        var dropped = 0
        val snapshot = items.values.toList()
        for (item in snapshot) {
            if (nowMillis < item.nextRetryAfterMillis) continue
            when (transport.sendSmsConfirmed(item.recipientPhone, item.body)) {
                is SmsSendResult.Sent -> {
                    items.remove(item.idempotencyKey)
                    confirmed += item.idempotencyKey
                }
                else -> {
                    val nextAttempt = item.attempts + 1
                    if (nextAttempt >= item.maxAttempts) {
                        items.remove(item.idempotencyKey)
                        dropped++
                    } else {
                        items[item.idempotencyKey] = item.copy(
                            attempts = nextAttempt,
                            nextRetryAfterMillis = nowMillis + retryBackoffMs * nextAttempt
                        )
                    }
                }
            }
        }
        return SmsRetryDrainResult(
            confirmedKeys = confirmed,
            remainingCount = items.size,
            permanentlyDroppedCount = dropped
        )
    }
}

/**
 * SharedPreferences-backed persistent retry queue surviving process restarts.
 */
class SharedPreferencesPendingSmsQueue(
    context: Context,
    private val retryBackoffMs: Long = 60_000L
) : PendingSmsQueue {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    override fun enqueue(item: QueuedSmsMessage) {
        val list = loadList().toMutableList()
        if (list.none { it.idempotencyKey == item.idempotencyKey }) {
            list += item
            saveList(list)
        }
    }

    @Synchronized
    override fun getAll(): List<QueuedSmsMessage> = loadList()

    @Synchronized
    override fun remove(idempotencyKey: String) {
        val filtered = loadList().filterNot { it.idempotencyKey == idempotencyKey }
        saveList(filtered)
    }

    @Synchronized
    override fun clear() {
        prefs.edit().remove(KEY_QUEUE_JSON).commit()
    }

    override suspend fun drainDue(nowMillis: Long, transport: SmsTransport): SmsRetryDrainResult {
        val snapshot = getAll()
        if (snapshot.isEmpty()) {
            return SmsRetryDrainResult(emptyList(), 0, 0)
        }
        val confirmed = mutableListOf<String>()
        var dropped = 0
        val updated = mutableListOf<QueuedSmsMessage>()

        for (item in snapshot) {
            // Expire items older than 6 hours so stale trip messages are never sent much later
            if ((nowMillis - item.createdAtMillis) > MAX_QUEUE_AGE_MS) {
                dropped++
                continue
            }
            if (nowMillis < item.nextRetryAfterMillis) {
                updated += item
                continue
            }
            when (transport.sendSmsConfirmed(item.recipientPhone, item.body)) {
                is SmsSendResult.Sent -> {
                    confirmed += item.idempotencyKey
                }
                else -> {
                    val nextAttempt = item.attempts + 1
                    if (nextAttempt >= item.maxAttempts) {
                        dropped++
                    } else {
                        updated += item.copy(
                            attempts = nextAttempt,
                            nextRetryAfterMillis = nowMillis + retryBackoffMs * nextAttempt
                        )
                    }
                }
            }
        }
        synchronized(this) {
            saveList(updated)
        }
        return SmsRetryDrainResult(
            confirmedKeys = confirmed,
            remainingCount = updated.size,
            permanentlyDroppedCount = dropped
        )
    }

    private fun loadList(): List<QueuedSmsMessage> {
        val raw = prefs.getString(KEY_QUEUE_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val key = obj.optString("idempotencyKey").trim()
                    val phone = obj.optString("recipientPhone").trim()
                    val body = obj.optString("body")
                    if (key.isBlank() || phone.isBlank() || body.isBlank()) continue
                    add(
                        QueuedSmsMessage(
                            idempotencyKey = key,
                            recipientName = obj.optString("recipientName"),
                            recipientPhone = phone,
                            body = body,
                            reason = runCatching { SmsUpdateReason.valueOf(obj.optString("reason")) }
                                .getOrDefault(SmsUpdateReason.MANUAL_NOW),
                            createdAtMillis = obj.optLong("createdAtMillis", 0L),
                            attempts = obj.optInt("attempts", 0),
                            maxAttempts = obj.optInt("maxAttempts", 5),
                            nextRetryAfterMillis = obj.optLong("nextRetryAfterMillis", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveList(items: List<QueuedSmsMessage>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("idempotencyKey", item.idempotencyKey)
                    put("recipientName", item.recipientName)
                    put("recipientPhone", item.recipientPhone)
                    put("body", item.body)
                    put("reason", item.reason.name)
                    put("createdAtMillis", item.createdAtMillis)
                    put("attempts", item.attempts)
                    put("maxAttempts", item.maxAttempts)
                    put("nextRetryAfterMillis", item.nextRetryAfterMillis)
                }
            )
        }
        prefs.edit().putString(KEY_QUEUE_JSON, arr.toString()).commit()
    }

    companion object {
        private const val PREFS_NAME = "rafiq_pending_sms_queue"
        private const val KEY_QUEUE_JSON = "queue_json"
        private const val MAX_QUEUE_AGE_MS = 6L * 60L * 60L * 1000L
    }
}
