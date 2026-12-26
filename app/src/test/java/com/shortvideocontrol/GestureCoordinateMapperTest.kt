package com.shortvideocontrol

import com.shortvideocontrol.accessibility.executor.GestureCoordinateMapper
import org.junit.Assert.assertEquals
import org.junit.Test

class GestureCoordinateMapperTest {

    @Test
    fun `normalized edges map to the last valid display pixel`() {
        val topLeft = GestureCoordinateMapper.point(10, 20, 100, 50, 0f, 0f)
        val bottomRight = GestureCoordinateMapper.point(10, 20, 100, 50, 1f, 1f)

        assertEquals(10f, topLeft.x)
        assertEquals(20f, topLeft.y)
        assertEquals(109f, bottomRight.x)
        assertEquals(69f, bottomRight.y)
    }

    @Test
    fun `outward edge swipes shift inward and preserve travel`() {
        val edge = GestureCoordinateMapper.point(10, 20, 100, 50, 1f, 0f)
        val swipe = GestureCoordinateMapper.swipeFrom(
            start = edge,
            deltaX = 30f,
            deltaY = -30f,
            left = 10,
            top = 20,
            width = 100,
            height = 50,
        )

        assertEquals(79f, swipe.start.x)
        assertEquals(50f, swipe.start.y)
        assertEquals(109f, swipe.end.x)
        assertEquals(20f, swipe.end.y)
    }
}
