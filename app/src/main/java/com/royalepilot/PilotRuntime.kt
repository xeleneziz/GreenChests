package com.royalepilot

import android.content.Context
import android.graphics.Bitmap
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object PilotRuntime {
    private val afkRequested = AtomicBoolean(false)
    private val frames = AtomicLong(0)

    @Volatile var captureReady = false
        private set
    @Volatile var lastFrameResult: FrameDiagnostics.Result? = null
        private set
    @Volatile var lastGameFeatures: GameScreenAnalyzer.Result? = null
        private set
    @Volatile private var lastCardPredictions: List<CardEmbeddingAnalyzer.Prediction> = emptyList()
    @Volatile private var cardModelError: String? = null
    @Volatile private var lastElixirReading: ElixirDigitReader.Reading? = null
    @Volatile private var elixirModelError: String? = null
    private val cardSlotDetector = CardSlotChangeDetector()

    fun initializeCardRecognition(context: Context) {
        try {
            CardEmbeddingAnalyzer.initialize(context)
            cardModelError = null
            ElixirDigitReader.initialize(context)
            elixirModelError = null
            OverlayService.updateDiagnostic("Модели распознавания карт и эликсира загружены • ожидание игрового кадра")
        } catch (error: Exception) {
            cardModelError = error.javaClass.simpleName
            lastCardPredictions = emptyList()
            elixirModelError = error.javaClass.simpleName
            lastElixirReading = null
            OverlayService.updateDiagnostic("Ошибка загрузки моделей распознавания • " + error.javaClass.simpleName)
        }
    }

    fun setCaptureReady(ready: Boolean) {
        captureReady = ready
        if (!ready) {
            stopAfk()
            frames.set(0)
            lastFrameResult = null
            lastGameFeatures = null
            lastCardPredictions = emptyList()
            lastElixirReading = null
            cardModelError = null
            elixirModelError = null
            cardSlotDetector.reset()
            FrameDiagnostics.reset()
            OverlayService.updateDiagnostic("Захват экрана выключен")
        } else {
            cardSlotDetector.reset()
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
        if (!x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f) {
            return "Касание отменено: координаты вне экрана"
        }
        val frame = lastFrameResult ?: return "Касание отменено: ещё нет кадра экрана"
        val service = GameAccessibilityService.current
            ?: return "Касание отменено: служба управления не подключена"
        val accepted = service.tapNormalized(x, y, frame.width, frame.height)
        return if (accepted) "Команда касания передана Android" else "Android отклонил команду касания"
    }

    fun isAfkRequested() = afkRequested.get()

    fun onFrame(bitmap: Bitmap) {
        val diagnostic = FrameDiagnostics.inspect(bitmap)
        val features = GameScreenAnalyzer.analyze(bitmap)
        lastFrameResult = diagnostic
        lastGameFeatures = features
        val count = frames.incrementAndGet()

        if (features.layoutSupported && count % 4L == 0L) {
            if (CardEmbeddingAnalyzer.isReady) {
                try {
                    lastCardPredictions = CardEmbeddingAnalyzer.recognize(bitmap)
                    cardModelError = null
                } catch (error: Exception) {
                    // Never keep labels from an older frame after inference fails.
                    lastCardPredictions = emptyList()
                    cardModelError = error.javaClass.simpleName
                }
            } else {
                lastCardPredictions = emptyList()
            }
            if (ElixirDigitReader.isReady) {
                try {
                    lastElixirReading = ElixirDigitReader.read(bitmap)
                    elixirModelError = null
                } catch (error: Exception) {
                    // A failed OCR frame invalidates the previous OCR value.
                    lastElixirReading = null
                    elixirModelError = error.javaClass.simpleName
                }
            } else {
                lastElixirReading = null
            }
        } else if (!features.layoutSupported) {
            lastCardPredictions = emptyList()
            lastElixirReading = null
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

        if (count == 1L || count % 15L == 0L) {
            val slots = if (features.layoutSupported) {
                features.cardSlotFeatures.mapIndexed { index, stats ->
                    (index + 1).toString() + ": RGB " + stats.meanRed + "," + stats.meanGreen + "," +
                        stats.meanBlue + "; S " + stats.saturation + "; C " + stats.contrast
                }.joinToString(" | ")
            } else {
                "не отображаются: зонам нельзя доверять на этом формате экрана"
            }
            val changeText = diagnostic.changedCellsPercent?.let { it.toString() + "% ячеек изменилось" }
                ?: "ожидание второго кадра"
            val recognizedCards = when {
                !CardEmbeddingAnalyzer.isReady -> "модель не готова" + (cardModelError?.let { " (" + it + ")" } ?: "")
                lastCardPredictions.size != 4 -> "ожидание анализа четырёх слотов"
                else -> lastCardPredictions.joinToString(" | ") { prediction ->
                    val label = if (prediction.confirmed) {
                        prediction.name ?: "пусто"
                    } else {
                        "кандидат " + (prediction.candidate ?: "?") + "?"
                    }
                    (prediction.slot + 1).toString() + ": " + label +
                        " (" + String.format(Locale.US, "%.2f", prediction.similarity) + ")"
                }
            }
            val elixir = features.elixirMeter
            val ocr = lastElixirReading
            val elixirText = when {
                !features.layoutSupported -> "Эликсир: OCR отключён • неподтверждённая раскладка"
                ocr != null -> "Эликсир: " + ocr.value + "/10 • OCR " +
                    (ocr.confidence * 100).toInt() + "% уверенности"
                elixir.estimatedUnits != null -> "Эликсир: ~" +
                    String.format(Locale.US, "%.1f", elixir.estimatedUnits) +
                    "/10 • шкала, предварительно; OCR не подтвердил" +
                    (elixirModelError?.let { " (" + it + ")" } ?: "")
                else -> "Эликсир: не определён • OCR не подтвердил" +
                    (elixirModelError?.let { " (" + it + ")" } ?: "") + " • " + elixir.note
            }
            OverlayService.updateDiagnostic(
                "Захват активен • кадров: " + count + "\n" +
                "Экран: " + features.width + "×" + features.height + " • яркость: " + diagnostic.meanLuma + "\n" +
                "Изменение изображения: " + changeText + "\n" +
                elixirText + "\n" +
                "Профили 4 слотов: " + slots + "\n" +
                "Изменения слотов: " + slotChanges + "\n" +
                "Распознавание карт: " + recognizedCards + "\n" +
                "Названия предварительные до проверки на реальном скриншоте"
            )
        }
    }
}
