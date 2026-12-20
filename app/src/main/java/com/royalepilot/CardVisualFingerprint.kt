package com.royalepilot

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Compact multi-feature descriptor for card crops.
 *
 * The descriptor combines a perceptual hash, global colour distribution,
 * spatial colour cells and a small HOG-like gradient descriptor. It is more
 * informative than a single global histogram, but still requires real
 * in-game reference crops before card names can be trusted.
 */
object CardVisualFingerprint {
    private const val GRID = 32
    private const val CELLS = 4
    private const val COLOR_BINS = 8
    private const val GRADIENT_BINS = 8

    data class Fingerprint(
        val differenceHash: Long,
        val colorHistogram: IntArray,
        val spatialColorHistogram: IntArray = IntArray(0),
        val gradientHistogram: IntArray = IntArray(0)
    )

    data class Template(val cardName: String, val fingerprint: Fingerprint)
    data class Match(val cardName: String, val similarity: Float)

    fun create(bitmap: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Fingerprint {
        require(bitmap.width > 0 && bitmap.height > 0)
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && right > left && bottom > top)

        val x0 = (bitmap.width * left).toInt().coerceIn(0, bitmap.width - 1)
        val y0 = (bitmap.height * top).toInt().coerceIn(0, bitmap.height - 1)
        val x1 = (bitmap.width * right).toInt().coerceIn(x0 + 1, bitmap.width)
        val y1 = (bitmap.height * bottom).toInt().coerceIn(y0 + 1, bitmap.height)

        val luminance = Array(GRID) { IntArray(GRID) }
        val spatialColor = IntArray(CELLS * CELLS * COLOR_BINS)
        val gradients = IntArray(CELLS * CELLS * GRADIENT_BINS)
        val globalColor = IntArray(12)
        val hashLuma = Array(8) { IntArray(9) }

        for (y in 0 until GRID) {
            for (x in 0 until GRID) {
                val px = x0 + ((x1 - x0 - 1) * x / GRID)
                val py = y0 + ((y1 - y0 - 1) * y / GRID)
                val color = bitmap.getPixel(px, py)
                val r = (color shr 16) and 255
                val g = (color shr 8) and 255
                val b = color and 255
                val lum = (299 * r + 587 * g + 114 * b) / 1000
                luminance[y][x] = lum

                val cellX = (x * CELLS / GRID).coerceIn(0, CELLS - 1)
                val cellY = (y * CELLS / GRID).coerceIn(0, CELLS - 1)
                val colorBin = colorBin(r, g, b)
                spatialColor[(cellY * CELLS + cellX) * COLOR_BINS + colorBin]++
                globalColor[colorBin]++
            }
        }

        // dHash is retained as a low-cost coarse feature.
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val px = x0 + ((x1 - x0 - 1) * x / 8)
                val py = y0 + ((y1 - y0 - 1) * y / 8)
                val color = bitmap.getPixel(px, py)
                val r = (color shr 16) and 255
                val g = (color shr 8) and 255
                val b = color and 255
                hashLuma[y][x] = (299 * r + 587 * g + 114 * b) / 1000
            }
        }
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (hashLuma[y][x] > hashLuma[y][x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }

        // Cell-local gradient orientation histograms tolerate moderate
        // brightness changes while retaining the illustration's structure.
        for (y in 1 until GRID - 1) {
            for (x in 1 until GRID - 1) {
                val gx = luminance[y][x + 1] - luminance[y][x - 1]
                val gy = luminance[y + 1][x] - luminance[y - 1][x]
                val magnitude = sqrt((gx * gx + gy * gy).toFloat())
                if (magnitude < 8f) continue
                var angle = atan2(gy.toDouble(), gx.toDouble())
                if (angle < 0.0) angle += Math.PI
                if (angle >= Math.PI) angle -= Math.PI
                val bin = ((angle / Math.PI) * GRADIENT_BINS).toInt()
                    .coerceIn(0, GRADIENT_BINS - 1)
                val cellX = (x * CELLS / GRID).coerceIn(0, CELLS - 1)
                val cellY = (y * CELLS / GRID).coerceIn(0, CELLS - 1)
                val index = (cellY * CELLS + cellX) * GRADIENT_BINS + bin
                gradients[index] += magnitude.toInt()
            }
        }

        normalizeByCell(spatialColor, COLOR_BINS)
        normalizeByCell(gradients, GRADIENT_BINS)
        val total = globalColor.sum().coerceAtLeast(1)
        val normalizedGlobal = IntArray(globalColor.size) { globalColor[it] * 1000 / total }

        return Fingerprint(hash, normalizedGlobal, spatialColor, gradients)
    }

    fun match(
        query: Fingerprint,
        templates: List<Template>,
        minimumSimilarity: Float = 0.88f,
        minimumLead: Float = 0.08f
    ): Match? {
        if (templates.isEmpty()) return null
        val ranked = templates.map { template ->
            Match(template.cardName, similarity(query, template.fingerprint))
        }.sortedByDescending { it.similarity }

        val best = ranked.first()
        val second = ranked.getOrNull(1)?.similarity ?: 0f
        // Refuse weak or ambiguous matches rather than guessing a card name.
        if (best.similarity < minimumSimilarity || best.similarity - second < minimumLead) return null
        return best
    }

    private fun similarity(a: Fingerprint, b: Fingerprint): Float {
        val hashDistance = java.lang.Long.bitCount(a.differenceHash xor b.differenceHash)
        val hashScore = 1f - hashDistance / 64f
        val globalColorScore = histogramSimilarity(a.colorHistogram, b.colorHistogram)

        // Old test fixtures / persisted descriptors without spatial data use
        // the legacy score. New descriptors use spatial and edge structure.
        if (a.spatialColorHistogram.isEmpty() || b.spatialColorHistogram.isEmpty() ||
            a.gradientHistogram.isEmpty() || b.gradientHistogram.isEmpty()) {
            val legacyColor = (1f - (a.colorHistogram.indices.sumOf {
                abs(a.colorHistogram[it] - b.colorHistogram.getOrElse(it) { 0 })
            } / 2000f).coerceIn(0f, 1f))
            return (hashScore * 0.7f + legacyColor * 0.3f).coerceIn(0f, 1f)
        }

        val spatialScore = histogramSimilarity(a.spatialColorHistogram, b.spatialColorHistogram)
        val gradientScore = histogramSimilarity(a.gradientHistogram, b.gradientHistogram)
        return (hashScore * 0.20f + globalColorScore * 0.15f +
            spatialScore * 0.35f + gradientScore * 0.30f).coerceIn(0f, 1f)
    }

    /** Bhattacharyya coefficient for non-negative normalized histograms. */
    private fun histogramSimilarity(a: IntArray, b: IntArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var coefficient = 0.0
        var aTotal = 0.0
        var bTotal = 0.0
        for (i in a.indices) {
            val av = a[i].coerceAtLeast(0).toDouble()
            val bv = b[i].coerceAtLeast(0).toDouble()
            coefficient += sqrt(av * bv)
            aTotal += av
            bTotal += bv
        }
        if (aTotal <= 0.0 || bTotal <= 0.0) return if (aTotal == bTotal) 1f else 0f
        return (coefficient / sqrt(aTotal * bTotal)).toFloat().coerceIn(0f, 1f)
    }

    private fun normalizeByCell(values: IntArray, binsPerCell: Int) {
        for (cell in 0 until CELLS * CELLS) {
            val start = cell * binsPerCell
            var total = 0
            for (i in 0 until binsPerCell) total += values[start + i]
            if (total == 0) continue
            for (i in 0 until binsPerCell) {
                values[start + i] = values[start + i] * 1000 / total
            }
        }
    }

    private fun colorBin(r: Int, g: Int, b: Int): Int {
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        if (high - low < 24) return 0
        val hue = when (high) {
            r -> 60.0 * ((g - b).toDouble() / (high - low))
            g -> 60.0 * (2.0 + (b - r).toDouble() / (high - low))
            else -> 60.0 * (4.0 + (r - g).toDouble() / (high - low))
        }.let { if (it < 0.0) it + 360.0 else it }
        return 1 + (hue / 60.0).toInt().coerceIn(0, 5)
    }
}
