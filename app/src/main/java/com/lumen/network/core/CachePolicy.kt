package com.lumen.network.core

/** Pure cache validity policy shared by the VPN service and JVM tests. */
object CachePolicy {
    const val RANK_TTL_MS = 10 * 60 * 1000L
    private const val CLOCK_SKEW_MS = 5 * 60 * 1000L

    /**
     * Cache entries store an epoch-seconds timestamp. Future timestamps (beyond a
     * small clock-skew allowance) or stale entries are rejected.
     */
    fun isValidTimestamp(atSeconds: Long, nowMs: Long, ttlMs: Long = RANK_TTL_MS): Boolean {
        if (atSeconds <= 0L) return false
        val atMs = atSeconds * 1000L
        if (atMs > nowMs + CLOCK_SKEW_MS) return false
        if (nowMs - atMs > ttlMs) return false
        return true
    }
}
