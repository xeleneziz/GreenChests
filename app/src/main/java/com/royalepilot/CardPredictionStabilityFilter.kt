package com.royalepilot

/**
 * Requires the same confident card/empty-slot result in two consecutive
 * recognizer passes before exposing it as confirmed to the rest of the app.
 * A failed or ambiguous pass resets that slot's confirmation streak.
 */
internal class CardPredictionStabilityFilter(
    private val requiredMatches: Int = 2
) {
    private val previousKeys = arrayOfNulls<String>(4)
    private val streaks = IntArray(4)
    private var lastUpdateNanos = 0L

    companion object { private const val MAX_GAP_NANOS = 1_500_000_000L }

    init {
        require(requiredMatches >= 2)
    }

    @Synchronized
    fun reset() {
        previousKeys.fill(null)
        streaks.fill(0)
        lastUpdateNanos = 0L
    }

    @Synchronized
    fun update(
        predictions: List<CardEmbeddingAnalyzer.Prediction>,
        nowNanos: Long = System.nanoTime()
    ): List<CardEmbeddingAnalyzer.Prediction> {
        if (lastUpdateNanos != 0L &&
            (nowNanos <= lastUpdateNanos || nowNanos - lastUpdateNanos > MAX_GAP_NANOS)) {
            reset()
        }
        lastUpdateNanos = nowNanos
        if (predictions.size != 4 || predictions.map { it.slot }.toSet().size != 4 ||
            predictions.any { it.slot !in 0..3 }) {
            reset()
            return predictions.map { it.copy(name = null, confirmed = false) }
        }

        return predictions.map { prediction ->
            val key = when {
                !prediction.confirmed -> null
                prediction.candidate != null && prediction.name != null -> prediction.candidate
                prediction.candidate == null && prediction.name == null -> "__EMPTY_SLOT__"
                else -> null
            }
            val slot = prediction.slot
            if (key == null) {
                previousKeys[slot] = null
                streaks[slot] = 0
                prediction.copy(name = null, confirmed = false)
            } else {
                if (previousKeys[slot] == key) {
                    streaks[slot] = (streaks[slot] + 1).coerceAtMost(requiredMatches)
                } else {
                    previousKeys[slot] = key
                    streaks[slot] = 1
                }
                val stable = streaks[slot] >= requiredMatches
                prediction.copy(
                    name = if (stable) prediction.name else null,
                    confirmed = stable
                )
            }
        }
    }
}
