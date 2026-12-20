package com.royalepilot

import android.graphics.Bitmap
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
    private val cardSlotDetector = CardSlotChangeDetector()\n    @Volatile private var cardTemplatesStarted = false

    fun setCaptureReady(ready: Boolean) {
        captureReady = ready
        if (!ready) {
            stopAfk()
            frames.set(0)
            lastFrameResult = null
            lastGameFeatures = null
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
        return "АФК пока недоступен: карты и эликсир ещё не распознаются. Касания отключены; работает только наблюдение."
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
        if (!cardTemplatesStarted) {\n            cardTemplatesStarted = true\n            CardTemplateRepository.start(AppContextHolder.context)\n        }\n        val diagnostic = FrameDiagnostics.inspect(bitmap)
        val features = GameScreenAnalyzer.analyze(bitmap)
        lastFrameResult = diagnostic
        lastGameFeatures = features
        val count = frames.incrementAndGet()

        val slotChanges = if (features.layoutSupported) {
            cardSlotDetector.update(features.cardSlotFeatures, count).messages
                .mapIndexed { index, message -> "${index + 1}: $message" }
                .joinToString(" | ")
                .ifEmpty { "нет подтверждённых изменений" }
        } else {
            cardSlotDetector.reset()
            "отключено: формат экрана не соответствует калибровке"
        }

        if (count == 1L || count % 15L == 0L) {
            val slots = if (features.layoutSupported) {
                features.cardSlotFeatures.mapIndexed { index, stats ->
                    "${index + 1}: RGB ${stats.meanRed},${stats.meanGreen},${stats.meanBlue}; S ${stats.saturation}; C ${stats.contrast}"
                }.joinToString(" | ")
            } else {
                "не отображаются: зонам нельзя доверять на этом формате экрана"
            }
            val changeText = diagnostic.changedCellsPercent?.let { "${it}% ячеек изменилось" }
                ?: "ожидание второго кадра"
            val recognizedCards = if (features.layoutSupported) {\n                val templates = CardTemplateRepository.templates()\n                features.cardFingerprints.mapIndexed { index, fingerprint ->\n                    val match = CardVisualFingerprint.match(fingerprint, templates)\n                    "${index + 1}: ${match?.let { it.cardName + " (" + (it.similarity * 100).toInt() + "%)" } ?: "не определена"}"\n                }.joinToString(" | ")\n            } else "недоступно"\n            val elixir = features.elixirMeter
            val elixirText = if (features.layoutSupported && elixir.estimatedUnits != null) {
                "Эликсир: ~${"%.1f".format(java.util.Locale.US, elixir.estimatedUnits)}/10 • уверенность ${(elixir.confidence * 100).toInt()}% (предварительно)"
            } else {
                "Эликсир: пока не определён • ${elixir.note}"
            }
            OverlayService.updateDiagnostic(
                "Захват активен • кадров: $count\n" +
                "Экран: ${features.width}×${features.height} • яркость: ${diagnostic.meanLuma}\n" +
                "Изменение изображения: $changeText\n" +
                "$elixirText\n" +
                "Профили 4 слотов (только цветовые признаки): $slots\n" +
                "Изменения слотов: $slotChanges\n" +
                "Карты: $recognizedCards\\n${CardTemplateRepository.status}\\nЭликсир пока предварительный"
            )
        }
    }
}
