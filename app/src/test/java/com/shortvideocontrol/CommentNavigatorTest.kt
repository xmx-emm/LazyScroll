package com.shortvideocontrol

import com.shortvideocontrol.accessibility.nav.CommentNavigator
import org.junit.Assert.assertEquals
import org.junit.Test

class CommentNavigatorTest {

    @Test
    fun `repeated expand rows resolve to the nearest one instead of the first`() {
        val keys = listOf("甲", "展开 2 条回复", "乙", "展开 2 条回复", "丙")
        val tops = listOf(100, 300, 400, 700, 800)
        assertEquals(3, CommentNavigator.nearestIndex(keys, tops, "展开 2 条回复", 690))
        assertEquals(1, CommentNavigator.nearestIndex(keys, tops, "展开 2 条回复", 310))
        assertEquals(-1, CommentNavigator.nearestIndex(keys, tops, "没有", 310))
    }
}
