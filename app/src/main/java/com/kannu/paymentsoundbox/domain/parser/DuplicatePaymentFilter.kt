package com.kannu.paymentsoundbox.domain.parser

/**
 * In-memory sliding-window duplicate filter so PhonePe notification updates/reposts
 * never announce the exact same payment twice.
 *
 * Uses only package name, notification key/id hash, and integer amount (never stores raw text).
 */
class DuplicatePaymentFilter(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private data class FingerprintEntry(
        val lastSeenMillis: Long,
    )

    private val seenByNotificationKey = LinkedHashMap<String, FingerprintEntry>()
    private val seenByAmount = LinkedHashMap<String, FingerprintEntry>()

    @Synchronized
    fun isDuplicate(
        sourcePackage: String,
        notificationKey: String?,
        amountPaise: Long,
        windowSeconds: Int,
        enabled: Boolean,
    ): Boolean {
        if (!enabled) return false

        val now = clock()
        val windowMillis = windowSeconds.coerceIn(3, 300) * 1000L
        pruneExpired(now, windowMillis)

        // Same Android notification key reposted with same amount inside window
        val keyComposite = notificationKey?.let { "$sourcePackage|$it|$amountPaise" }
        val amountComposite = "$sourcePackage|$amountPaise"

        val keyHit = keyComposite?.let { key ->
            val prev = seenByNotificationKey[key]
            prev != null && (now - prev.lastSeenMillis) <= windowMillis
        } ?: false

        val amountPrev = seenByAmount[amountComposite]
        val amountHit = amountPrev != null && (now - amountPrev.lastSeenMillis) <= windowMillis

        if (keyHit || amountHit) {
            return true
        }

        val entry = FingerprintEntry(lastSeenMillis = now)
        if (keyComposite != null) {
            seenByNotificationKey[keyComposite] = entry
        }
        seenByAmount[amountComposite] = entry
        return false
    }

    @Synchronized
    fun clear() {
        seenByNotificationKey.clear()
        seenByAmount.clear()
    }

    private fun pruneExpired(now: Long, windowMillis: Long) {
        val cutoff = now - windowMillis
        seenByNotificationKey.entries.removeAll { it.value.lastSeenMillis < cutoff }
        seenByAmount.entries.removeAll { it.value.lastSeenMillis < cutoff }
    }
}
