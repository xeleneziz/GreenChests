package com.royalepilot

/**
 * Suppresses one-off OCR values until the same elixir count is read twice
 * in consecutive recognizer passes.
 */
internal class ElixirReadingStabilityFilter(
    private val requiredMatches: Int = 2
) {
    private var previousValue: Int? = null
    private var streak = 0
    private var lastUpdateNanos = 0L

    companion object { private const val MAX_GAP_NANOS = 1_500_000_000L }

    init {
        require(requiredMatches >= 2)
    }

    @Synchronized
    fun reset() {
        previousValue = null
        streak = 0
        lastUpdateNanos = 0L
    }

    @Synchronized
    fun update(
        reading: ElixirDigitReader.Reading?,
        nowNanos: Long = System.nanoTime()
    ): ElixirDigitReader.Reading? {
        if (lastUpdateNanos != 0L &&
            (nowNanos <= lastUpdateNanos || nowNanos - lastUpdateNanos > MAX_GAP_NANOS)) {
            reset()
        }
        lastUpdateNanos = nowNanos
        if (reading == null || reading.value !in 0..10 ||
            !reading.confidence.isFinite() || reading.confidence !in 0f..1f) {
            reset()
            return null
        }

        if (previousValue == reading.value) {
            streak = (streak + 1).coerceAtMost(requiredMatches)
        } else {
            previousValue = reading.value
            streak = 1
        }
        return if (streak >= requiredMatches) reading else null
    }
}
