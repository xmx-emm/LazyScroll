package com.shortvideocontrol

import com.shortvideocontrol.accessibility.RailScanner
import com.shortvideocontrol.accessibility.RailScanner.RailButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RailScannerTest {

    @Test
    fun `recognizes unlabeled Bilibili story buttons by id`() {
        assertEquals(RailButton.LIKE, RailScanner.storyButtonForId("like_layout"))
        assertEquals(RailButton.COMMENT, RailScanner.storyButtonForId("comment_layout"))
        assertEquals(RailButton.COIN, RailScanner.storyButtonForId("coin_layout"))
        assertEquals(RailButton.COLLECT, RailScanner.storyButtonForId("favorite_layout"))
        assertEquals(RailButton.SHARE, RailScanner.storyButtonForId("share_layout"))
    }

    @Test
    fun `follow only matches a not yet followed state`() {
        listOf("关注", "+ 关注", "＋关注", "关注，按钮", "关注按钮", "回关", "Follow").forEach {
            assertTrue(it, RailScanner.isFollowLabel(it))
        }
        listOf("已关注", "已关注，按钮", "互相关注", "取消关注", "你的关注", "关注的人", "关注 12", "").forEach {
            assertFalse(it, RailScanner.isFollowLabel(it))
        }
    }

    @Test
    fun `Douyin follow button without its plus icon means already followed`() {
        assertTrue(RailScanner.isEmptiedButton("android.widget.Button", "", 0))
        assertFalse(RailScanner.isEmptiedButton("android.widget.Button", "", 1))
        assertFalse(RailScanner.isEmptiedButton("android.widget.Button", "关注", 0))
        assertFalse(RailScanner.isEmptiedButton("android.widget.ImageView", "", 0))
    }

    @Test
    fun `ignores coin follow and non-clickable children`() {
        listOf("coin_text", "follow", "like_icon", "comment_text", "").forEach {
            assertNull(it, RailScanner.storyButtonForId(it))
        }
    }
}
