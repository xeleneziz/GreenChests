package com.royalepilot

/**
 * Final coordinate gate for any future automated game tap.
 * The current arena calibration is intentionally conservative and is not
 * sufficient to enable AFK by itself.
 */
object SafeActionGate {
    fun allowsArenaTap(
        x: Float,
        y: Float,
        width: Int,
        height: Int,
        layoutSupported: Boolean,
        arenaVisible: Boolean
    ): Boolean {
        if (!layoutSupported || !arenaVisible) return false
        if (width <= 0 || height <= width) return false
        if (!x.isFinite() || !y.isFinite()) return false
        if (x !in 0f..1f || y !in 0f..1f) return false

        // Exclude screen edges, hand/cards, top HUD and lower controls.
        return x in 0.08f..0.92f && y in 0.12f..0.78f
    }
}
