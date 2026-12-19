package com.royalepilot

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * Compact visual descriptor for a card crop. Names are only returned when a
 * verified reference template is available; no card-name database is bundled yet.
 */
internal object CardVisualFingerprint {
    data class Fingerprint(val differenceHash: Long, val colorHistogram: IntArray)

    data class Template(val cardName: String, val fingerprint: Fingerprint)
    data class Match(val cardName: String, val similarity: Float)

    fun create(bitmap: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Fingerprint {
        val x0 = (bitmap.width * left).toInt().coerceIn(0, bitmap.width - 1)
        val y0 = (bitmap.height * top).toInt().coerceIn(0, bitmap.height - 1)
        val x1 = (bitmap.width * right).toInt().coerceIn(x0 + 1, bitmap.width)
        val y1 = (bitmap.height * bottom).toInt().coerceIn(y0 + 1, bitmap.height)

        val luminance = Array(8) { IntArray(9) }
        val histogram = IntArray(12)
        var total = 0
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val px = x0 + ((x1 - x0 - 1) * x / 8)
                val py = y0 + ((y1 - y0 - 1) * y / 8)
                val color = bitmap.getPixel(px, py)
                val r = (color shr 16) and 255
                val g = (color shr 8) and 255
                val b = color and 255
                luminance[y][x] = (299 * r + 587 * g + 114 * b) / 1000
                val max = maxOf(r, g, b)
                val min = minOf(r, g, b)
                val bucket = when {
                    max - min < 28 -> 0
                    max == r && g >= b -> 1
                    max == r -> 2
                    max == g && r >= b -> 3
                    max == g -> 4
                    max == b && r >= g -> 5
                    max == b -> 6
                    else -> 7
                }
                histogram[bucket]++
                total++
            }
        }
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (luminance[y][x] > luminance[y][x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return Fingerprint(hash, IntArray(histogram.size) { histogram[it] * 1000 / total })
    }

    fun match(
        query: Fingerprint,
        templates: List<Template>,
        minimumSimilarity: Float = 0.88f,
        minimumLead: Float = 0.08f
    ): Match? {
        if (templates.isEmpty()) return null
        val ranked = templates.map { template ->
            val hashDistance = java.lang.Long.bitCount(query.differenceHash xor template.fingerprint.differenceHash)
            val colorDistance = query.colorHistogram.indices.sumOf {
                abs(query.colorHistogram[it] - template.fingerprint.colorHistogram[it])
            } / 2000f
            val score = (1f - hashDistance / 64f) * 0.7f + (1f - colorDistance.coerceIn(0f, 1f)) * 0.3f
            Match(template.cardName, score.coerceIn(0f, 1f))
        }.sortedByDescending { it.similarity }

        val best = ranked.first()
        val second = ranked.getOrNull(1)?.similarity ?: 0f
        // Refuse weak or ambiguous matches rather than guessing a card name.
        if (best.similarity < minimumSimilarity || best.similarity - second < minimumLead) return null
        return best
    }
}
