package com.shortvideocontrol

import com.shortvideocontrol.accessibility.RailScanner
import com.shortvideocontrol.accessibility.RailScanner.RailButton
import com.shortvideocontrol.accessibility.overlay.ControllerGuide.Box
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
    fun `social proof text is not a button`() {
        listOf("6.5万人点赞", "99人收藏", "等 3 人都点赞了").forEach { assertTrue(it, RailScanner.isSocialProof(it)) }
        listOf("点赞 10万+", "已点赞", "收藏8922", "评论 70", "分享").forEach { assertFalse(it, RailScanner.isSocialProof(it)) }
    }

    @Test
    fun `Xiaohongshu bottom buttons are told apart from the input box`() {
        val screen = Box(0, 0, 1116, 2480)
        assertTrue(RailScanner.isBottomBarButton(Box(504, 2307, 719, 2434), screen))
        assertTrue(RailScanner.isBottomBarButton(Box(935, 2307, 1116, 2433), screen))
        assertFalse(RailScanner.isBottomBarButton(Box(0, 2307, 504, 2434), screen))
        assertFalse(RailScanner.isBottomBarButton(Box(700, 2090, 900, 2160), screen))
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
