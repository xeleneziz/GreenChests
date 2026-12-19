package com.royalepilot

import kotlin.math.abs

/**
 * Detects sustained visual changes in the four card-slot regions.
 * This intentionally reports visual changes only; it does not identify card names.
 */
internal class CardSlotChangeDetector(
    private val requiredFrames: Int = 3,
    private val rgbThreshold: Int = 18,
    private val contrastThreshold: Int = 24,
    private val confirmationHoldFrames: Long = 15L
) {
    data class Update(val messages: List<String>)

    private var baseline: List<GameScreenAnalyzer.RegionStats>? = null
    private val consecutive = IntArray(4)
    private val confirmedAt = LongArray(4) { Long.MIN_VALUE }
    private val messages = MutableList(4) { "ожидание образца" }

    fun reset() {
        baseline = null
        consecutive.fill(0)
        confirmedAt.fill(Long.MIN_VALUE)
        messages.indices.forEach { messages[it] = "ожидание образца" }
    }

    fun update(current: List<GameScreenAnalyzer.RegionStats>, frameNumber: Long): Update {
        if (current.size != 4) {
            reset()
            return Update(messages.toList())
        }

        val previous = baseline
        if (previous == null || previous.size != current.size) {
            baseline = current.toList()
            consecutive.fill(0)
            confirmedAt.fill(Long.MIN_VALUE)
            messages.indices.forEach { messages[it] = "сбор образца" }
            return Update(messages.toList())
        }

        val nextBaseline = previous.toMutableList()
        current.forEachIndexed { index, now ->
            val old = previous[index]
            val rgbDelta = (abs(now.meanRed - old.meanRed) +
                abs(now.meanGreen - old.meanGreen) +
                abs(now.meanBlue - old.meanBlue)) / 3
            val contrastDelta = abs(now.contrast - old.contrast)
            if (rgbDelta >= rgbThreshold || contrastDelta >= contrastThreshold) {
                consecutive[index] = (consecutive[index] + 1).coerceAtMost(requiredFrames)
                if (consecutive[index] >= requiredFrames) {
                    nextBaseline[index] = now
                    confirmedAt[index] = frameNumber
                    consecutive[index] = 0
                    messages[index] = "изменение подтверждено"
                } else {
                    messages[index] = "возможное изменение ${consecutive[index]}/$requiredFrames"
                }
            } else {
                consecutive[index] = 0
                messages[index] = if (
                    confirmedAt[index] != Long.MIN_VALUE &&
                    frameNumber >= confirmedAt[index] &&
                    frameNumber - confirmedAt[index] <= confirmationHoldFrames
                ) "изменение подтверждено" else "без заметных изменений"
            }
        }
        baseline = nextBaseline
        return Update(messages.toList())
    }
}
