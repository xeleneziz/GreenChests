package com.royalepilot

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max

object FrameDiagnostics {
    data class Result(
        val width: Int,
        val height: Int,
        val meanLuma: Int,
        val sampledPixels: Int,
        val changedCellsPercent: Int?,
    )

    private const val GRID = 8
    private const val CHANGE_THRESHOLD = 12
    private var previousSignature: IntArray? = null

    @Synchronized
    fun inspect(bitmap: Bitmap): Result {
        val sx = max(1, bitmap.width / 64)
        val sy = max(1, bitmap.height / 64)
        var total = 0L
        var count = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                total += (299L * r + 587L * g + 114L * b) / 1000L
                count++
                x += sx
            }
            y += sy
        }

        val signature = sampleSignature(bitmap)
        val old = previousSignature
        val changed = if (old == null || old.size != signature.size) {
            null
        } else {
            var different = 0
            for (i in signature.indices) {
                if (abs(signature[i] - old[i]) >= CHANGE_THRESHOLD) different++
            }
            (different * 100) / signature.size
        }
        previousSignature = signature

        return Result(
            bitmap.width,
            bitmap.height,
            if (count == 0) 0 else (total / count).toInt(),
            count,
            changed
        )
    }

    @Synchronized
    fun reset() {
        previousSignature = null
    }

    private fun sampleSignature(bitmap: Bitmap): IntArray {
        val result = IntArray(GRID * GRID)
        for (row in 0 until GRID) {
            for (column in 0 until GRID) {
                val x = ((column + 0.5f) * bitmap.width / GRID).toInt()
                    .coerceIn(0, bitmap.width - 1)
                val y = ((row + 0.5f) * bitmap.height / GRID).toInt()
                    .coerceIn(0, bitmap.height - 1)
                val p = bitmap.getPixel(x, y)
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                result[row * GRID + column] =
                    ((299 * r + 587 * g + 114 * b) / 1000)
            }
        }
        return result
    }
}
