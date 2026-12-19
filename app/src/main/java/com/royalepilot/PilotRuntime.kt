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
    private var previousCardSlots: List<GameScreenAnalyzer.RegionStats>? = null
    private val slotChangeFrames = IntArray(4)
    private val slotChangeConfirmedAt = LongArray(4) { Long.MIN_VALUE }
    private val slotChangeMessages = MutableList(4) { "ожидание образца" }

    fun setCaptureReady(ready: Boolean) {
        captureReady = ready
        if (!ready) {
            stopAfk()
            frames.set(0)
            lastFrameResult = null
            lastGameFeatures = null
            previousCardSlots = null
            slotChangeFrames.fill(0)
            slotChangeConfirmedAt.fill(Long.MIN_VALUE)
            slotChangeMessages.indices.forEach { slotChangeMessages[it] = "ожидание образца" }
            FrameDiagnostics.reset()
            OverlayService.updateDiagnostic("Захват экрана выключен")
        } else {
            previousCardSlots = null
            FrameDiagnostics.reset()
            OverlayService.updateDiagnostic("Захват включён • проверка кадров запущена")
        }
    }

    fun startAfk(): String {
        if (!captureReady) return "Сначала запусти захват экрана"
        if (GameAccessibilityService.current == null) return "Включи службу специальных возможностей Royale Pilot"
        afkRequested.set(false)
        return "Анализ активен. Автоигра пока не реализована."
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
        val baseline = previousCardSlots
        if (baseline == null || baseline.size != features.cardSlotFeatures.size) {
            previousCardSlots = features.cardSlotFeatures.toMutableList()
            slotChangeMessages.indices.forEach { slotChangeMessages[it] = "сбор образца" }
            slotChangeFrames.fill(0)
            slotChangeConfirmedAt.fill(Long.MIN_VALUE)
        } else {
            val updatedBaseline = baseline.toMutableList()
            features.cardSlotFeatures.forEachIndexed { index, current ->
                val reference = baseline[index]
                val rgbDelta = (kotlin.math.abs(current.meanRed - reference.meanRed) +
                    kotlin.math.abs(current.meanGreen - reference.meanGreen) +
                    kotlin.math.abs(current.meanBlue - reference.meanBlue)) / 3
                val contrastDelta = kotlin.math.abs(current.contrast - reference.contrast)
                val differs = rgbDelta >= 18 || contrastDelta >= 24
                if (differs) {
                    slotChangeFrames[index] = (slotChangeFrames[index] + 1).coerceAtMost(3)
                    slotChangeMessages[index] = if (slotChangeFrames[index] >= 3) {
                        updatedBaseline[index] = current
                        slotChangeConfirmedAt[index] = count
                        slotChangeFrames[index] = 0
                        "изменение подтверждено"
                    } else {
                        "возможное изменение ${slotChangeFrames[index]}/3"
                    }
                } else {
                    slotChangeFrames[index] = 0
                    slotChangeMessages[index] = if (slotChangeConfirmedAt[index] != Long.MIN_VALUE && count - slotChangeConfirmedAt[index] <= 15L) {
                        "изменение подтверждено"
                    } else {
                        "без заметных изменений"
                    }
                }
            }
            previousCardSlots = updatedBaseline
        }
        val slotChanges = slotChangeMessages.mapIndexed { index, message ->
            "${index + 1}: $message"
        }.joinToString(" | ")

        if (count == 1L || count % 15L == 0L) {
            val slots = features.cardSlotFeatures.mapIndexed { index, it ->
                "${index + 1}: RGB ${it.meanRed},${it.meanGreen},${it.meanBlue}; S ${it.saturation}; C ${it.contrast}"
            }.joinToString(" | ")
            val changeText = diagnostic.changedCellsPercent?.let { "${it}% ячеек изменилось" }
                ?: "ожидание второго кадра"
            OverlayService.updateDiagnostic(
                "Захват активен • кадров: $count\n" +
                "Экран: ${features.width}×${features.height} • яркость: ${diagnostic.meanLuma}\n" +
                "Изменение изображения: $changeText\n" +
                "Цвет зоны эликсира: ${(features.elixirBarCandidate.purpleRatio * 100).toInt()}% фиолетового\n" +
                "Цветовые профили 4 слотов (RGB): $slots\n" +
                "Изменения слотов между кадрами: $slotChanges\n" +
                "Это только визуальные изменения; названия карт и точный эликсир не распознаны"
            )
        }
    }
}
