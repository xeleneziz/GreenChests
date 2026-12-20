package com.royalepilot

/**
 * Conservative decision layer. It only plans when every input is explicitly
 * confirmed by upstream recognizers. Current BattlefieldAnalyzer does not
 * produce confirmed unit/tower observations, so production planning returns WAIT.
 */
object TacticalPlanner {
    data class HandCard(
        val name: String,
        val elixirCost: Int?,
        val confidence: Float,
        val confirmed: Boolean
    )

    data class Threat(
        val kind: String,
        val x: Float,
        val y: Float,
        val confidence: Float,
        val confirmed: Boolean
    )

    data class Observation(
        val cards: List<HandCard>,
        val elixir: Int?,
        val elixirConfidence: Float,
        val threats: List<Threat>,
        val layoutSupported: Boolean,
        val frameFresh: Boolean
    )

    data class Decision(
        val action: Action,
        val cardName: String? = null,
        val x: Float? = null,
        val y: Float? = null,
        val reason: String
    )

    enum class Action { WAIT, PLAY_CARD }

    fun decide(input: Observation): Decision {
        if (!input.layoutSupported) return wait("Неподдерживаемая раскладка")
        if (!input.frameFresh) return wait("Кадр устарел")
        if (input.elixir == null || input.elixir !in 0..10 ||
            !input.elixirConfidence.isFinite() || input.elixirConfidence < 0.90f) {
            return wait("Эликсир не подтверждён с высокой уверенностью")
        }
        if (input.cards.size != 4) return wait("Нет данных по всем четырём картам")
        if (input.cards.any {
                !it.confirmed || it.name.isBlank() ||
                    !it.confidence.isFinite() || it.confidence < 0.90f ||
                    it.elixirCost == null || it.elixirCost !in 1..10
            }) {
            return wait("Не все карты и их стоимость подтверждены")
        }
        if (input.threats.isEmpty() || input.threats.any {
                !it.confirmed || it.kind.isBlank() ||
                    !it.confidence.isFinite() || it.confidence < 0.90f ||
                    !it.x.isFinite() || !it.y.isFinite() ||
                    it.x !in 0.08f..0.92f || it.y !in 0.12f..0.78f
            }) {
            return wait("Угрозы на поле не распознаны надёжно")
        }

        // Do not guess card roles, counters, or placement strategy. Even with
        // complete observations, no validated policy exists yet.
        return wait("Данные подтверждены, но проверенная стратегия выбора карты ещё не подключена")
    }

    private fun wait(reason: String) = Decision(Action.WAIT, reason = reason)
}
