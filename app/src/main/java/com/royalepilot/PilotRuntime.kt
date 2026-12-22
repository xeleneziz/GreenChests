package com.royalepilot

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object PilotRuntime {
    private val afkRequested = AtomicBoolean(false)
    private val frames = AtomicLong(0)
    private val lastFrameAt = AtomicLong(0L)
    private val lastCardReadAt = AtomicLong(0L)
    private val lastElixirReadAt = AtomicLong(0L)

    @Volatile var captureReady = false
        private set
    @Volatile var lastFrameResult: FrameDiagnostics.Result? = null
        private set
    @Volatile var lastGameFeatures: GameScreenAnalyzer.Result? = null
        private set
    @Volatile private var lastBattlefield: BattlefieldAnalyzer.Result? = null
    @Volatile private var lastCardPredictions: List<CardEmbeddingAnalyzer.Prediction> = emptyList()
    @Volatile private var cardModelError: String? = null
    @Volatile private var lastElixirReading: ElixirDigitReader.Reading? = null
    @Volatile private var elixirModelError: String? = null
    private val cardSlotDetector = CardSlotChangeDetector()
    private val cardStabilityFilter = CardPredictionStabilityFilter()
    private val elixirStabilityFilter = ElixirReadingStabilityFilter()

    fun initializeCardRecognition(context: Context) {
        // Load both recognizers independently: one broken model must not prevent
        // the other recognizer from becoming available for diagnostics.
        try {
            CardEmbeddingAnalyzer.initialize(context)
            cardModelError = null
        } catch (error: Exception) {
            cardModelError = error.javaClass.simpleName
            cardStabilityFilter.reset()
            lastCardPredictions = emptyList()
        }

        try {
            ElixirDigitReader.initialize(context)
            elixirStabilityFilter.reset()
            lastElixirReading = null
            lastElixirReadAt.set(0L)
            elixirModelError = null
        } catch (error: Exception) {
            elixirStabilityFilter.reset()
            elixirModelError = error.javaClass.simpleName
            lastElixirReading = null
            lastElixirReadAt.set(0L)
        }

        val cardStatus = if (CardEmbeddingAnalyzer.isReady) "карты готовы" else
            "карты недоступны" + (cardModelError?.let { " ($it)" } ?: "")
        val elixirStatus = if (ElixirDigitReader.isReady) "эликсир готов" else
            "эликсир недоступен" + (elixirModelError?.let { " ($it)" } ?: "")
        OverlayService.updateDiagnostic("Модели: $cardStatus • $elixirStatus")
    }

    fun setCaptureReady(ready: Boolean) {
        captureReady = ready
        if (!ready) {
            stopAfk()
            frames.set(0)
            lastFrameAt.set(0L)
            lastFrameResult = null
            lastGameFeatures = null
            lastBattlefield = null
            lastCardPredictions = emptyList()
            lastElixirReading = null
            lastCardReadAt.set(0L)
            lastElixirReadAt.set(0L)
            elixirStabilityFilter.reset()
            cardModelError = null
            elixirModelError = null
            cardSlotDetector.reset()
            cardStabilityFilter.reset()
            FrameDiagnostics.reset()
            OverlayService.updateDiagnostic("Захват экрана выключен")
        } else {
            cardSlotDetector.reset()
            cardStabilityFilter.reset()
            elixirStabilityFilter.reset()
            lastCardReadAt.set(0L)
            lastElixirReadAt.set(0L)
            FrameDiagnostics.reset()
            OverlayService.updateDiagnostic("Захват включён • проверка кадров запущена")
        }
    }

    fun startAfk(): String {
        if (!captureReady) return "Сначала запусти захват экрана"
        if (GameAccessibilityService.current == null) return "Включи службу специальных возможностей Royale Pilot"
        afkRequested.set(false)
        return "АФК пока заблокирован: распознавание карт и состояния поля ещё требует проверки. Касания отключены."
    }

    fun stopAfk() {
        afkRequested.set(false)
    }

    fun tapNormalized(x: Float, y: Float): String {
        if (!afkRequested.get()) return "Касание отменено: режим управления не активирован"
        if (!captureReady) return "Касание отменено: захват экрана выключен"
        if (!RecognitionFreshnessGate.isFresh(
                SystemClock.elapsedRealtime(), lastFrameAt.get()
            )) {
            return "Касание отменено: кадр экрана устарел"
        }
        if (!x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f) {
            return "Касание отменено: координаты вне экрана"
        }
        val frame = lastFrameResult ?: return "Касание отменено: ещё нет кадра экрана"
        val features = lastGameFeatures
            ?: return "Касание отменено: нет анализа игрового экрана"
        val battlefield = lastBattlefield
        if (!SafeActionGate.allowsArenaTap(
                x, y, frame.width, frame.height,
                features.layoutSupported, battlefield?.arenaVisible == true
            )) {
            return "Касание отменено: координаты вне подтверждённой игровой арены"
        }
        val service = GameAccessibilityService.current
            ?: return "Касание отменено: служба управления не подключена"
        val accepted = service.tapNormalized(x, y, frame.width, frame.height)
        return if (accepted) "Команда касания передана Android" else "Android отклонил команду касания"
    }

    fun isAfkRequested() = afkRequested.get()

    fun onFrame(bitmap: Bitmap) {
        lastFrameAt.set(SystemClock.elapsedRealtime())
        val diagnostic = FrameDiagnostics.inspect(bitmap)
        val features = GameScreenAnalyzer.analyze(bitmap)
        val battlefield = BattlefieldAnalyzer.analyze(bitmap)
        lastFrameResult = diagnostic
        lastGameFeatures = features
        lastBattlefield = battlefield
        val count = frames.incrementAndGet()

        if (features.layoutSupported && count % 4L == 0L) {
            if (CardEmbeddingAnalyzer.isReady) {
                try {
                    lastCardPredictions = cardStabilityFilter.update(CardEmbeddingAnalyzer.recognize(bitmap))
                    lastCardReadAt.set(SystemClock.elapsedRealtime())
                    cardModelError = null
                } catch (error: Exception) {
                    // Never keep labels from an older frame after inference fails.
                    cardStabilityFilter.reset()
                    lastCardPredictions = emptyList()
                    lastCardReadAt.set(0L)
                    cardModelError = error.javaClass.simpleName
                }
            } else {
                cardStabilityFilter.reset()
                lastCardPredictions = emptyList()
                lastCardReadAt.set(0L)
            }
            if (ElixirDigitReader.isReady) {
                try {
                    lastElixirReading = elixirStabilityFilter.update(ElixirDigitReader.read(bitmap))
                    lastElixirReadAt.set(SystemClock.elapsedRealtime())
                    elixirModelError = null
                } catch (error: Exception) {
                    // A failed OCR frame invalidates the previous OCR value.
                    elixirStabilityFilter.reset()
                    lastElixirReading = null
                    lastElixirReadAt.set(0L)
                    elixirModelError = error.javaClass.simpleName
                }
            } else {
                elixirStabilityFilter.reset()
                lastElixirReading = null
                lastElixirReadAt.set(0L)
            }
        } else if (!features.layoutSupported) {
            cardStabilityFilter.reset()
            lastCardPredictions = emptyList()
            elixirStabilityFilter.reset()
            lastElixirReading = null
            lastCardReadAt.set(0L)
            lastElixirReadAt.set(0L)
        }

        val slotChanges = if (features.layoutSupported) {
            cardSlotDetector.update(features.cardSlotFeatures, count).messages
                .mapIndexed { index, message -> (index + 1).toString() + ": " + message }
                .joinToString(" | ")
                .ifEmpty { "нет подтверждённых изменений" }
        } else {
            cardSlotDetector.reset()
            "отключено: формат экрана не соответствует калибровке"
        }

        if (count == 1L || count % 4L == 0L) {
            val now = SystemClock.elapsedRealtime()
            val cardsFresh = RecognitionFreshnessGate.isFresh(now, lastCardReadAt.get())
            val elixirFresh = RecognitionFreshnessGate.isFresh(now, lastElixirReadAt.get())
            val cardLines = when {
                !features.layoutSupported ->
                    "Расположение экрана не поддерживается"
                !CardEmbeddingAnalyzer.isReady ->
                    "Модель карт не загружена" + (cardModelError?.let { " • " + it } ?: "")
                !cardsFresh ->
                    "Результат распознавания карт устарел • ожидание нового анализа"
                lastCardPredictions.size != 4 ->
                    "Ожидание распознавания четырёх слотов"
                else -> lastCardPredictions.joinToString("\n") { prediction ->
                    val label = when {
                        prediction.confirmed && prediction.candidate == null -> "Пусто"
                        prediction.confirmed -> prediction.name ?: "Неизвестно"
                        prediction.candidate != null -> "Возможно: " + prediction.candidate
                        else -> "Не распознано"
                    }
                    val similarity = String.format(Locale.US, "%.2f", prediction.similarity)
                    (prediction.slot + 1).toString() + ". " + label + " • сходство " + similarity +
                        " • отрыв " + String.format(Locale.US, "%.2f", prediction.margin)
                }
            }

            val ocr = if (elixirFresh) lastElixirReading else null
            val elixirLine = when {
                !features.layoutSupported -> "Не проверяется: неподдерживаемая раскладка"
                ocr != null -> ocr.value.toString() + "/10 • уверенность " +
                    (ocr.confidence * 100).toInt() + "%"
                else -> {
                    val estimate = features.elixirMeter.estimatedUnits
                    "Не распознано" +
                        (estimate?.let { " • примерная шкала: " +
                            String.format(Locale.US, "%.1f", it) + "/10" } ?: "") +
                        (elixirModelError?.let { " • ошибка: " + it } ?: "")
                }
            }

            val confirmedCardCount = lastCardPredictions.count { it.confirmed }
            val overall = when {
                !features.layoutSupported -> "Нужна поддерживаемая раскладка экрана"
                !CardEmbeddingAnalyzer.isReady || !ElixirDigitReader.isReady ->
                    "Модель распознавания не готова"
                cardsFresh && elixirFresh && lastCardPredictions.size == 4 && confirmedCardCount == 4 && ocr != null ->
                    "Все 4 слота и эликсир получили подтверждённые результаты"
                cardsFresh && lastCardPredictions.size == 4 && ocr != null ->
                    "Эликсир распознан • подтверждено карт: " + confirmedCardCount + "/4"
                else -> "Анализ идёт • часть данных пока не распознана"
            }

            val tactical = TacticalPlanner.decide(
                TacticalPlanner.Observation(
                    cards = if (cardsFresh) lastCardPredictions.map { prediction ->
                        TacticalPlanner.HandCard(
                            name = prediction.name ?: prediction.candidate.orEmpty(),
                            elixirCost = null,
                            confidence = prediction.similarity,
                            confirmed = prediction.confirmed && prediction.name != null
                        )
                    } else emptyList(),
                    elixir = ocr?.value,
                    elixirConfidence = ocr?.confidence ?: 0f,
                    threats = emptyList(),
                    layoutSupported = features.layoutSupported,
                    frameFresh = RecognitionFreshnessGate.isFresh(
                        SystemClock.elapsedRealtime(), lastFrameAt.get()
                    )
                )
            )
            OverlayService.updateDiagnostic(
                "ПРОВЕРКА РАСПОЗНАВАНИЯ\n" +
                "КАРТЫ\n" + cardLines + "\n" +
                "ЭЛИКСИР\n" + elixirLine + "\n" +
                "СТАТУС\n" + overall + "\n" +
                "ПОЛЕ\n" + battlefield.note + "\n" +
                "Синие признаки: " + (battlefield.player.pixelRatio * 100).toInt() + "% • " +
                "красные признаки: " + (battlefield.enemy.pixelRatio * 100).toInt() + "%\n" +
                "РЕШЕНИЕ: " + tactical.action + " • " + tactical.reason + "\n" +
                "Кадров обработано: " + count
            )
        }
    }
}
