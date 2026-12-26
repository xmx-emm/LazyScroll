package com.shortvideocontrol.config

/** A validated screen-relative point suitable for persistence and gestures. */
internal class NormalizedCoordinates private constructor(
    val xRatio: Float,
    val yRatio: Float,
) {
    companion object {
        fun fromRatios(xRatio: Float, yRatio: Float): NormalizedCoordinates? {
            if (!xRatio.isFinite() || !yRatio.isFinite()) return null
            if (xRatio !in 0f..1f || yRatio !in 0f..1f) return null
            return NormalizedCoordinates(xRatio, yRatio)
        }

        fun fromPercentages(xPercent: Float, yPercent: Float): NormalizedCoordinates? {
            if (!xPercent.isFinite() || !yPercent.isFinite()) return null
            if (xPercent !in 0f..100f || yPercent !in 0f..100f) return null
            return fromRatios(xPercent / 100f, yPercent / 100f)
        }
    }
}
