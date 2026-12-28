package com.shortvideocontrol

import com.shortvideocontrol.accessibility.GridScanner
import com.shortvideocontrol.accessibility.nav.GridNavigator
import com.shortvideocontrol.accessibility.overlay.ControllerGuide.Box
import com.shortvideocontrol.accessibility.nav.GridNavigator.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GridNavigatorTest {

    // B站首页：两行普通卡片中间夹一张整行宽的视频
    private val topLeft = Box(14, 300, 551, 950)
    private val topRight = Box(565, 300, 1102, 950)
    private val wide = Box(14, 964, 1102, 1700)
    private val bottomLeft = Box(14, 1714, 551, 2360)
    private val bottomRight = Box(565, 1714, 1102, 2360)
    private val page = listOf(topLeft, topRight, wide, bottomLeft, bottomRight)

    private fun from(box: Box, direction: Direction): Box? =
        GridNavigator.neighborIndex(page, box, direction)?.let { page[it] }

    @Test
    fun `wide card is reached from either column`() {
        assertEquals(wide, from(topLeft, Direction.DOWN))
        assertEquals(wide, from(topRight, Direction.DOWN))
        assertEquals(wide, from(bottomLeft, Direction.UP))
        assertEquals(wide, from(bottomRight, Direction.UP))
    }

    @Test
    fun `wide card moves up and down but has no side neighbours`() {
        assertEquals(topLeft, from(wide, Direction.UP))
        assertEquals(bottomLeft, from(wide, Direction.DOWN))
        assertNull(from(wide, Direction.LEFT))
        assertNull(from(wide, Direction.RIGHT))
    }

    @Test
    fun `left and right stay within a row next to a wide card`() {
        assertEquals(topRight, from(topLeft, Direction.RIGHT))
        assertEquals(bottomLeft, from(bottomRight, Direction.LEFT))
        assertNull(from(topLeft, Direction.LEFT))
        assertNull(from(topRight, Direction.RIGHT))
    }

    @Test
    fun `counters and durations do not identify a card`() {
        listOf("22.3万", "0:21", "165", "12:30 / 1:02:03", "-").forEach { assertTrue(it, GridNavigator.isVolatileText(it)) }
        listOf("2024年总结", "UP", "1万点赞", "猫咪为什么喜欢晒太阳呢？").forEach { assertFalse(it, GridNavigator.isVolatileText(it)) }
    }

    @Test
    fun `only card sized full width items count as wide cards`() {
        assertTrue(GridScanner.isWideCardSize(1088, 736, 1116f, 2480f))
        assertFalse("标签栏", GridScanner.isWideCardSize(1116, 120, 1116f, 2480f))
        assertFalse("整页容器", GridScanner.isWideCardSize(1116, 2226, 1116f, 2480f))
        assertFalse("普通卡片", GridScanner.isWideCardSize(537, 649, 1116f, 2480f))
    }
}
