package com.royalepilot

internal object ScreenLayoutValidator {
    /**
     * Recognition crops are calibrated only for two portrait HUD families:
     * the supplied tall 688x1536 layout and the 368x652 reference layout.
     * A generic portrait ratio is not enough: accepting it would run card and
     * elixir models on incorrectly positioned crops and could produce false labels.
     */
    fun supportsCurrentCalibration(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0 || height <= width) return false
        val ratio = width.toFloat() / height.toFloat()
        return ratio in 0.44f..0.46f || ratio in 0.55f..0.58f
    }
}
