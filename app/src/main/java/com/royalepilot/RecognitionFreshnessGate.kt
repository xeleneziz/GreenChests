package com.royalepilot

/**
 * Shared freshness check for observations derived from screen frames.
 * A timestamp of zero means that no usable observation has been received.
 */
internal object RecognitionFreshnessGate {
    fun isFresh(nowMs: Long, observedAtMs: Long, maxAgeMs: Long = 1_500L): Boolean {
        if (nowMs < 0L || observedAtMs <= 0L || maxAgeMs <= 0L) return false
        if (observedAtMs > nowMs) return false
        return nowMs - observedAtMs <= maxAgeMs
    }
}
