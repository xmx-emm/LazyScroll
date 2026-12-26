package com.shortvideocontrol

import com.shortvideocontrol.config.NormalizedCoordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NormalizedCoordinatesTest {

    @Test
    fun `only finite ratios inside the screen are accepted`() {
        val valid = requireNotNull(NormalizedCoordinates.fromRatios(0f, 1f))
        assertEquals(0f, valid.xRatio)
        assertEquals(1f, valid.yRatio)

        assertNull(NormalizedCoordinates.fromRatios(Float.NaN, 0.5f))
        assertNull(NormalizedCoordinates.fromRatios(0.5f, Float.POSITIVE_INFINITY))
        assertNull(NormalizedCoordinates.fromRatios(-0.01f, 0.5f))
        assertNull(NormalizedCoordinates.fromRatios(0.5f, 1.01f))
    }

    @Test
    fun `percentages reject invalid form input instead of clamping it`() {
        val valid = requireNotNull(NormalizedCoordinates.fromPercentages(25f, 100f))
        assertEquals(0.25f, valid.xRatio)
        assertEquals(1f, valid.yRatio)

        assertNull(NormalizedCoordinates.fromPercentages(-0.01f, 50f))
        assertNull(NormalizedCoordinates.fromPercentages(50f, 100.01f))
        assertNull(NormalizedCoordinates.fromPercentages(Float.NaN, 50f))
    }
}
