package com.shortvideocontrol

import com.shortvideocontrol.accessibility.CommentScanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentScannerRegexTest {

    // ---------------- 评论面板标题 ----------------

    @Test
    fun `titleRegex matches common panel titles`() {
        val shouldMatch = listOf(
            "123条评论",
            "评论 123",
            "全部评论",
            "暂无评论",
            "1.2万条评论",
        )
        for (text in shouldMatch) {
            assertTrue("应匹配: $text", CommentScanner.titleRegex.matches(text))
        }
    }

    @Test
    fun `titleRegex rejects ordinary sentences containing the word comment`() {
        val shouldNotMatch = listOf(
            "评论视频的人真多啊",
            "我发了条评论",
        )
        for (text in shouldNotMatch) {
            assertFalse("不应匹配: $text", CommentScanner.titleRegex.matches(text))
        }
    }

    // ---------------- 展开子评论 ----------------

    @Test
    fun `expandRegex hits expand-replies labels`() {
        val shouldHit = listOf(
            "展开23条回复",
            "查看全部 8 条回复",
            "更多回复",
        )
        for (text in shouldHit) {
            assertTrue("应命中: $text", CommentScanner.expandRegex.containsMatchIn(text))
        }
    }

    @Test
    fun `expandRegex ignores bare reply or expand words`() {
        val shouldNotHit = listOf(
            "回复",
            "展开",
        )
        for (text in shouldNotHit) {
            assertFalse("不应命中: $text", CommentScanner.expandRegex.containsMatchIn(text))
        }
    }

    // ---------------- 评论行特征（输入栏缺失时的替代信号） ----------------

    @Test
    fun `comment item signal accepts reply text and like-count descriptions`() {
        assertTrue(CommentScanner.isCommentItemSignal("回复", ""))
        assertTrue(CommentScanner.isCommentItemSignal("", "赞0,未选中"))
        assertTrue(CommentScanner.isCommentItemSignal("", "赞 1.2万,已选中"))
    }

    @Test
    fun `comment item signal rejects ordinary text`() {
        assertFalse(CommentScanner.isCommentItemSignal("回复我一下", ""))
        assertFalse(CommentScanner.isCommentItemSignal("", "点赞视频"))
        assertFalse(CommentScanner.isCommentItemSignal("视频真赞", "头像"))
        assertFalse(CommentScanner.isCommentItemSignal("", ""))
    }

    @Test
    fun `comment list inside a tab pager is preferred over the pager`() {
        org.junit.Assert.assertEquals(1, CommentScanner.pickList(listOf(1000L, 950L, 80L), listOf(2, 7, 12)))
        org.junit.Assert.assertEquals(0, CommentScanner.pickList(listOf(1000L), listOf(0)))
        org.junit.Assert.assertEquals(-1, CommentScanner.pickList(emptyList(), emptyList()))
    }
}
