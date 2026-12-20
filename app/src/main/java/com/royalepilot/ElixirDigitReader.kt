package com.royalepilot

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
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
        val modelFile = File(app.cacheDir, "royale_elixir_digits.onnx")
        if (!modelFile.isFile || modelFile.length() < 50_000L) {
            app.assets.open("models/elixir_digits.onnx").use { input ->
                modelFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(1)
        val loaded = try {
            env.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }
        environment = env
        session = loaded
    }

    @Synchronized
    fun read(bitmap: Bitmap): Reading? {
        val active = session ?: return null
        val env = environment ?: return null
        if (bitmap.width < 100 || bitmap.height < 200 || bitmap.height <= bitmap.width) return null

        // Reference crop: x=100..132, y=618..646 on a 368x652 battle frame.
        // Preserve the 32x28 crop at the top-left of a black 32x32 canvas.
        val left = (bitmap.width * (100f / 368f)).toInt().coerceIn(0, bitmap.width - 1)
        val right = (bitmap.width * (132f / 368f)).toInt().coerceIn(left + 1, bitmap.width)
        val top = (bitmap.height * (618f / 652f)).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (bitmap.height * (646f / 652f)).toInt().coerceIn(top + 1, bitmap.height)
        val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        try {
            val cropPixels = IntArray(crop.width * crop.height)
            crop.getPixels(cropPixels, 0, crop.width, 0, 0, crop.width, crop.height)
            for (y in 0 until minOf(INPUT_SIZE, crop.height)) {
                for (x in 0 until minOf(INPUT_SIZE, crop.width)) {
                    pixels[y * INPUT_SIZE + x] = cropPixels[y * crop.width + x]
                }
            }
        } finally {
            crop.recycle()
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
        val value = decoded.toString().toIntOrNull() ?: return null
        val confidence = confidenceSum / emitted
        if (value !in 0..10 || confidence < MIN_CONFIDENCE) return null
        return Reading(value, confidence)
    }
}
