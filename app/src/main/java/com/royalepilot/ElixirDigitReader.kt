package com.royalepilot

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * CTC OCR for the Clash Royale elixir counter.
 * The upstream model expects a 32x32 RGB uint8 canvas and emits 8x11
 * probabilities (blank=0, digits 0..9=1..10).
 */
object ElixirDigitReader {
    data class Reading(val value: Int, val confidence: Float)

    private const val INPUT_SIZE = 32
    private const val MIN_CONFIDENCE = 0.80f
    @Volatile private var environment: OrtEnvironment? = null
    @Volatile private var session: OrtSession? = null

    val isReady: Boolean get() = session != null

    @Synchronized
    fun initialize(context: Context) {
        if (isReady) return
        val app = context.applicationContext
        val modelFile = ModelAssetInstaller.ensure(
            app,
            "models/elixir_digits.onnx",
            "royale_elixir_digits.onnx",
            "39b8ef9a1f0bd1ba1e2c8b4410990928c4e9bfcd85773ee6df1cc746b45b8f92",
            50_000L
        )
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(1)
        val loaded = try {
            env.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }
        try {
            // Run one zero-frame through ONNX so incompatible model signatures
            // fail during startup instead of interrupting live frame analysis.
            val warmup = ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3)
                .order(ByteOrder.nativeOrder())
            val tensor = OnnxTensor.createTensor(
                env, warmup, longArrayOf(1L, 32L, 32L, 3L), OnnxJavaType.UINT8
            )
            try {
                loaded.run(mapOf(loaded.inputNames.first() to tensor)).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    val output = result.get(loaded.outputNames.first()).get().getValue()
                        as? Array<Array<FloatArray>>
                    require(output != null && output.size == 1 &&
                        output[0].size == 8 && output[0].all { it.size == 11 }) {
                        "Elixir model output shape is incompatible"
                    }
                }
            } finally {
                tensor.close()
            }
        } catch (error: Exception) {
            loaded.close()
            throw IllegalStateException("Elixir model warmup failed: ${error.javaClass.simpleName}", error)
        }
        environment = env
        session = loaded
    }

    @Synchronized
    fun read(bitmap: Bitmap): Reading? {
        val active = session ?: return null
        val env = environment ?: return null
        if (bitmap.width < 100 || bitmap.height < 200 || bitmap.height <= bitmap.width) return null

        // The tall 688x1536 HUD in the supplied device screenshots places the
        // elixir digits at a different normalized location than the 368x652
        // reference. Keep a separate calibration for that aspect-ratio family.
        val tallHud = bitmap.width.toFloat() / bitmap.height.toFloat() in 0.44f..0.46f
        val leftRatio = if (tallHud) 0.266f else 100f / 368f
        val rightRatio = if (tallHud) 0.346f else 132f / 368f
        val topRatio = if (tallHud) 0.955f else 618f / 652f
        val bottomRatio = if (tallHud) 0.984f else 646f / 652f
        val left = (bitmap.width * leftRatio).toInt().coerceIn(0, bitmap.width - 1)
        val right = (bitmap.width * rightRatio).toInt().coerceIn(left + 1, bitmap.width)
        val top = (bitmap.height * topRatio).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (bitmap.height * bottomRatio).toInt().coerceIn(top + 1, bitmap.height)
        val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        val scaled = Bitmap.createScaledBitmap(crop, INPUT_SIZE, 28, true)
        if (scaled !== crop) crop.recycle()
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        try {
            val cropPixels = IntArray(INPUT_SIZE * 28)
            scaled.getPixels(cropPixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, 28)
            for (i in cropPixels.indices) pixels[i] = cropPixels[i]
        } finally {
            scaled.recycle()
        }

        val input = ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3).order(ByteOrder.nativeOrder())
        for (pixel in pixels) {
            input.put(((pixel shr 16) and 255).toByte())
            input.put(((pixel shr 8) and 255).toByte())
            input.put((pixel and 255).toByte())
        }
        input.rewind()
        val tensor = OnnxTensor.createTensor(env, input, longArrayOf(1L, 32L, 32L, 3L), OnnxJavaType.UINT8)
        val output = try {
            active.run(mapOf(active.inputNames.first() to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                result.get(active.outputNames.first()).get().getValue() as Array<Array<FloatArray>>
            }
        } finally {
            tensor.close()
        }
        val steps = output.firstOrNull() ?: return null
        if (steps.size != 8 || steps.any { it.size != 11 }) return null

        return decodeSteps(steps)
    }

    internal fun decodeSteps(steps: Array<FloatArray>): Reading? {
        if (steps.size != 8 || steps.any {
                it.size != 11 || it.any { p -> !p.isFinite() || p !in 0f..1f }
            }) return null
        val decoded = StringBuilder()
        var confidenceSum = 0f
        var emitted = 0
        var previous = -1
        for (step in steps) {
            var bestIndex = 0
            var bestProbability = Float.NEGATIVE_INFINITY
            for (i in step.indices) {
                if (step[i] > bestProbability) {
                    bestProbability = step[i]
                    bestIndex = i
                }
            }
            if (bestIndex != 0 && bestIndex != previous) {
                decoded.append(('0'.code + bestIndex - 1).toChar())
                confidenceSum += bestProbability.coerceIn(0f, 1f)
                emitted++
            }
            previous = bestIndex
        }
        if (emitted == 0) return null
        // The game counter is a single digit from 0..9 or exactly "10".
        // Reject malformed multi-character readings such as "00" or "111".
        val text = decoded.toString()
        if (text.length > 2 || (text.length > 1 && text[0] == '0')) return null
        val value = text.toIntOrNull() ?: return null
        val confidence = confidenceSum / emitted
        if (value !in 0..10 || confidence < MIN_CONFIDENCE) return null
        return Reading(value, confidence)

    }
}
