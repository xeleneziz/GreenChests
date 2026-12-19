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

    fun setCaptureReady(ready: Boolean) {
        captureReady = ready
        if (!ready) {
            stopAfk()
            frames.set(0)
            lastFrameResult = null
            lastGameFeatures = null
            OverlayService.updateDiagnostic("Захват экрана выключен")
        } else {
            OverlayService.updateDiagnostic("Захват включён • анализ кадров запущен")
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

    fun isAfkRequested() = afkRequested.get()

    fun onFrame(bitmap: Bitmap) {
        val diagnostic = FrameDiagnostics.inspect(bitmap)
        val features = GameScreenAnalyzer.analyze(bitmap)
        lastFrameResult = diagnostic
        lastGameFeatures = features
        val count = frames.incrementAndGet()

        if (count == 1L || count % 15L == 0L) {
            val slots = features.cardSlotFeatures.joinToString(" | ") {
                "${it.meanRed},${it.meanGreen},${it.meanBlue}"
            }
            OverlayService.updateDiagnostic(
                "Захват активен • кадров: $count\n" +
                "Экран: ${features.width}×${features.height} • яркость: ${diagnostic.meanLuma}\n" +
                "Цвет зоны эликсира: ${(features.elixirBarCandidate.purpleRatio * 100).toInt()}% фиолетового\n" +
                "Цветовые профили 4 слотов (RGB): $slots\n" +
                "Карты, войска и эликсир пока не распознаны"
            )
        }
    }
}
