package com.royalepilot

/**
 * Limits expensive image analysis to a bounded rate.
 * The ImageReader callback must still close every acquired Image, even when a frame is skipped.
 */
internal class CaptureFrameGate(private val minimumIntervalMs: Long = 125L) {
    private var lastAcceptedAt = Long.MIN_VALUE

    init {
        require(minimumIntervalMs > 0L)
    }

    @Synchronized
    fun shouldProcess(nowMs: Long): Boolean {
        if (lastAcceptedAt == Long.MIN_VALUE ||
            nowMs < lastAcceptedAt ||
            nowMs - lastAcceptedAt >= minimumIntervalMs
        ) {
            lastAcceptedAt = nowMs
            return true
        }
        return false
    }

    @Synchronized
    fun reset() {
        lastAcceptedAt = Long.MIN_VALUE
    }
}
