package com.vento.despensa.data

/**
 * Limits how often the location is sent (energy and privacy: the backend does not need a sample every second).
 * A sample is sent when [minIntervalMs] passed since the last one that was sent.
 */
class SendThrottle(private val minIntervalMs: Long = 20_000) {
    private var lastSentAt: Long? = null

    @Synchronized
    fun tryAcquire(nowMs: Long): Boolean {
        val last = lastSentAt
        if (last != null && nowMs - last < minIntervalMs) return false
        lastSentAt = nowMs
        return true
    }

    /** Forget the last send, for example after a failed send, so the next sample goes out at once. */
    @Synchronized
    fun reset() {
        lastSentAt = null
    }
}
