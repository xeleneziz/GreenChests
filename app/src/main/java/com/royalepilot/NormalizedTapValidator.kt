package com.royalepilot

internal object NormalizedTapValidator {
    fun isValid(x: Float, y: Float, width: Int, height: Int): Boolean =
        width > 0 && height > 0 && x.isFinite() && y.isFinite() &&
            x in 0f..1f && y in 0f..1f
}
