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

    init {
        require(requiredMatches >= 2)
    }

    @Synchronized
    fun reset() {
        previousValue = null
        streak = 0
    }

    @Synchronized
    fun update(reading: ElixirDigitReader.Reading?): ElixirDigitReader.Reading? {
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
