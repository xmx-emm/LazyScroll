package com.shortvideocontrol.accessibility.executor

import kotlin.math.abs

internal data class GesturePoint(val x: Float, val y: Float)

internal data class GestureSegment(
    val start: GesturePoint,
    val end: GesturePoint,
)

/** Maps normalized positions and swipe travel onto inclusive display pixels. */
internal object GestureCoordinateMapper {

    fun point(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        xRatio: Float,
        yRatio: Float,
    ): GesturePoint {
        val maxX = inclusiveMax(left, width)
        val maxY = inclusiveMax(top, height)
        return GesturePoint(
            x = interpolate(left.toFloat(), maxX, xRatio),
            y = interpolate(top.toFloat(), maxY, yRatio),
        )
    }

    fun swipeFrom(
        start: GesturePoint,
        deltaX: Float,
        deltaY: Float,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
    ): GestureSegment {
        val x = axisSegment(start.x, deltaX, left.toFloat(), inclusiveMax(left, width))
        val y = axisSegment(start.y, deltaY, top.toFloat(), inclusiveMax(top, height))
        return GestureSegment(
            start = GesturePoint(x.first, y.first),
            end = GesturePoint(x.second, y.second),
        )
    }

    private fun inclusiveMax(origin: Int, size: Int): Float =
        (origin + size.coerceAtLeast(1) - 1).toFloat()

    private fun interpolate(min: Float, max: Float, ratio: Float): Float {
        val safeRatio = ratio.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.5f
        return min + (max - min) * safeRatio
    }

    private fun axisSegment(
        origin: Float,
        delta: Float,
        min: Float,
        max: Float,
    ): Pair<Float, Float> {
        val start = origin.takeIf(Float::isFinite)?.coerceIn(min, max) ?: (min + max) / 2f
        if (!delta.isFinite() || delta == 0f) return start to start

        val travel = abs(delta).coerceAtMost(max - min)
        return if (delta < 0f) {
            val end = (start - travel).coerceAtLeast(min)
            if (start - end < travel) (min + travel) to min else start to end
        } else {
            val end = (start + travel).coerceAtMost(max)
            if (end - start < travel) (max - travel) to max else start to end
        }
    }
}
