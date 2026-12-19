package com.royalepilot

internal object ScreenLayoutValidator {
    /**
     * The current arena/card zones were calibrated from a portrait screenshot.
     * Keep a deliberately broad range, but reject landscape and extreme aspect ratios.
     */
    fun supportsCurrentCalibration(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0 || height <= width) return false
        val ratio = width.toFloat() / height.toFloat()
        return ratio in 0.45f..0.80f
    }
}
