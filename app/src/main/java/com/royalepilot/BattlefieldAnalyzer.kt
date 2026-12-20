package com.royalepilot

import android.graphics.Bitmap
import kotlin.math.max

/**
 * Conservative visual cues from the arena. This is NOT a trained troop/tower detector:
 * it reports broad blue/red pixel clusters and deliberately withholds unit identities
 * and tower health. It must not be used as sole authorization for game actions.
 */
object BattlefieldAnalyzer {
    data class SideCue(
        val pixelRatio: Float,
        val centroidX: Float?,
        val centroidY: Float?,
        val confidence: Float
    )

    data class Result(
        val player: SideCue,
        val enemy: SideCue,
        val arenaVisible: Boolean,
        val note: String
    )

    fun analyze(bitmap: Bitmap): Result {
        if (bitmap.width < 100 || bitmap.height < 200 || bitmap.height <= bitmap.width) {
            val empty = SideCue(0f, null, null, 0f)
            return Result(empty, empty, false, "Неподдерживаемый размер кадра")
        }
        val left = (bitmap.width * 0.06f).toInt()
        val right = (bitmap.width * 0.94f).toInt()
        val top = (bitmap.height * 0.12f).toInt()
        val bottom = (bitmap.height * 0.78f).toInt()
        val stepX = max(1, (right - left) / 96)
        val stepY = max(1, (bottom - top) / 112)
        var blueCount = 0
        var redCount = 0
        var blueX = 0.0
        var blueY = 0.0
        var redX = 0.0
        var redY = 0.0
        var sampled = 0
        var arenaColor = 0
        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val c = bitmap.getPixel(x, y)
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255
                val hi = max(r, max(g, b))
                val lo = minOf(r, g, b)
                val saturated = hi - lo > 55
                if (saturated && b > r * 1.22f && b > g * 1.08f && b > 90) {
                    blueCount++
                    blueX += x.toDouble() / bitmap.width
                    blueY += y.toDouble() / bitmap.height
                } else if (saturated && r > b * 1.25f && r > g * 1.12f && r > 100) {
                    redCount++
                    redX += x.toDouble() / bitmap.width
                    redY += y.toDouble() / bitmap.height
                }
                if (hi > 80 && lo < 100) arenaColor++
                sampled++
                x += stepX
            }
            y += stepY
        }
        fun cue(count: Int, sx: Double, sy: Double): SideCue {
            val ratio = if (sampled == 0) 0f else count.toFloat() / sampled
            val confidence = when {
                count < 8 -> 0f
                ratio > 0.35f -> 0.15f
                else -> (ratio * 8f).coerceIn(0.15f, 0.65f)
            }
            return SideCue(
                ratio,
                if (count == 0) null else (sx / count).toFloat(),
                if (count == 0) null else (sy / count).toFloat(),
                confidence
            )
        }
        val player = cue(blueCount, blueX, blueY)
        val enemy = cue(redCount, redX, redY)
        val visible = sampled > 0 && arenaColor.toFloat() / sampled > 0.08f
        return Result(
            player, enemy, visible,
            "Цветовые признаки приблизительные: типы войск и здоровье башен не определяются"
        )
    }
}
