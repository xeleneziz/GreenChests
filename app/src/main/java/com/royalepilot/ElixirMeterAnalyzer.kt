package com.royalepilot

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * Estimates the continuous purple elixir meter from the calibrated bottom HUD.
 * This is a visual estimate, not a game-state/API reading. Calibration must be
 * verified against real device screenshots before it can drive gameplay.
 */
internal object ElixirMeterAnalyzer {
    data class Result(
        val fraction: Float?,
        val estimatedUnits: Float?,
        val confidence: Float,
        val filledColumns: Int,
        val totalColumns: Int,
        val note: String
    )

    fun analyze(bitmap: Bitmap): Result {
        if (bitmap.width < 100 || bitmap.height < 200 || bitmap.height <= bitmap.width) {
            return Result(null, null, 0f, 0, 0, "неподдерживаемый размер кадра")
        }

        // Initial normalized HUD calibration; requires validation on actual game captures.
        val left = (bitmap.width * 0.16f).toInt().coerceIn(0, bitmap.width - 1)
        val right = (bitmap.width * 0.96f).toInt().coerceIn(left + 1, bitmap.width)
        val top = (bitmap.height * 0.958f).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (bitmap.height * 0.986f).toInt().coerceIn(top + 1, bitmap.height)

        val width = right - left
        val height = bottom - top
        val purpleByColumn = BooleanArray(width)
        val strengthByColumn = FloatArray(width)
        for (x in 0 until width) {
            var purple = 0
            var strong = 0
            for (row in 0 until 5) {
                val y = (top + (row * (height - 1) / 4)).coerceIn(top, bottom - 1)
                val color = bitmap.getPixel(left + x, y)
                val r = (color shr 16) and 255
                val g = (color shr 8) and 255
                val b = color and 255
                val max = maxOf(r, g, b)
                val min = minOf(r, g, b)
                val isPurple = r >= 75 && b >= 90 && g <= 145 &&
                    max - min >= 45 && b >= r * 0.68f && r >= g * 1.18f
                if (isPurple) {
                    purple++
                    if (max >= 125 && abs(r - b) <= 115) strong++
                }
            }
            purpleByColumn[x] = purple >= 3
            strengthByColumn[x] = strong / 5f
        }

        // Find the filled prefix; tolerate small gaps caused by text/shine/particles.
        var filled = 0
        var gaps = 0
        var seenEmptyAfterFill = false
        for (x in purpleByColumn.indices) {
            if (purpleByColumn[x]) {
                if (seenEmptyAfterFill) gaps++
                filled = x + 1
                if (gaps > width * 0.035f) break
            } else if (filled > 0) {
                seenEmptyAfterFill = true
            }
        }
        val fraction = (filled.toFloat() / width).coerceIn(0f, 1f)
        val purpleCoverage = purpleByColumn.count { it }.toFloat() / width
        val strength = strengthByColumn.average().toFloat()
        val confidence = when {
            purpleCoverage < 0.025f -> 0f
            purpleCoverage > 0.97f -> 0.25f
            else -> (0.35f + strength * 0.45f + (1f - gaps.toFloat() / width) * 0.2f).coerceIn(0f, 0.85f)
        }
        if (confidence < 0.35f) {
            return Result(null, null, confidence, filled, width,
                "шкала не выделена уверенно; оценка эликсира отключена")
        }
        val units = (fraction * 10f).coerceIn(0f, 10f)
        return Result(fraction, units, confidence, filled, width,
            "предварительная оценка по заполнению шкалы; требуется проверка калибровки")
    }
}
