package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.PageState
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.accessibility.overlay.ControllerLegend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerLegendTest {

    private val defaults = mapOf(
        KeyEvent.KEYCODE_DPAD_UP to GamepadCommand.NAV_UP,
        KeyEvent.KEYCODE_DPAD_DOWN to GamepadCommand.NAV_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT to GamepadCommand.NAV_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT to GamepadCommand.NAV_RIGHT,
        KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM,
        KeyEvent.KEYCODE_BUTTON_B to GamepadCommand.BACK,
        KeyEvent.KEYCODE_BUTTON_X to GamepadCommand.LIKE,
        KeyEvent.KEYCODE_BUTTON_Y to GamepadCommand.OPEN_COMMENTS,
        KeyEvent.KEYCODE_BUTTON_R1 to GamepadCommand.COLLECT,
        KeyEvent.KEYCODE_BUTTON_L1 to GamepadCommand.FOLLOW,
        KeyEvent.KEYCODE_BUTTON_SELECT to GamepadCommand.SHARE,
        KeyEvent.KEYCODE_BUTTON_START to GamepadCommand.PLAY_PAUSE,
    )

    @Test
    fun `unknown app has no legend mode`() {
        val page = PageContext(VideoApp.UNKNOWN, PageLayout.UNKNOWN, "com.android.launcher")
        assertNull(ControllerLegend.modeFor(page))
    }

    @Test
    fun `consent sheet maps A to agree`() {
        val page = PageContext(
            VideoApp.XIAOHONGSHU,
            PageLayout.HOME_FEED,
            "com.xingin.xhs",
            "引导弹窗",
            tag = PageDetector.TAG_CONSENT,
        )
        assertEquals(ControllerLegend.Mode.CONSENT, ControllerLegend.modeFor(page))
        val lines = ControllerLegend.lines(defaults, ControllerLegend.Mode.CONSENT)
        assertEquals(listOf("A" to "同意", "B" to "返回"), lines.map { it.keys to it.action })
    }

    @Test
    fun `vertical video uses live mapping and stick for switching`() {
        val page = PageContext(
            VideoApp.DOUYIN,
            PageLayout.VERTICAL_VIDEO,
            "com.ss.android.ugc.aweme",
            "竖屏视频",
        )
        assertEquals(ControllerLegend.Mode.VIDEO, ControllerLegend.modeFor(page))
        val lines = ControllerLegend.lines(defaults, ControllerLegend.Mode.VIDEO)
        assertEquals("切视频", lines.first().action)
        assertTrue(lines.first().keys.contains("左摇杆"))
        assertTrue(lines.any { it.keys == "A / Start" && it.action == "暂停/播放" })
        assertTrue(lines.any { it.keys == "X" && it.action == "点赞" })
        assertTrue(lines.any { it.keys == "Y" && it.action == "评论" })
        assertFalse(lines.any { "按钮" in it.keys })
    }

    @Test
    fun `comment mode merges close keys`() {
        val page = PageContext(
            VideoApp.DOUYIN,
            PageLayout.VERTICAL_VIDEO,
            "com.ss.android.ugc.aweme",
            "竖屏视频",
            state = PageState.COMMENT_PANEL,
        )
        assertEquals(ControllerLegend.Mode.COMMENT, ControllerLegend.modeFor(page))
        val lines = ControllerLegend.lines(defaults, ControllerLegend.Mode.COMMENT)
        val close = lines.single { it.action == "关闭评论" }
        assertTrue(close.keys.contains("B"))
        assertTrue(close.keys.contains("Y"))
        assertTrue(lines.any { it.action == "展开回复" && it.keys == "A" })
    }

    @Test
    fun `grid includes horizontal dpad`() {
        val lines = ControllerLegend.lines(defaults, ControllerLegend.Mode.GRID)
        val nav = lines.first()
        assertEquals("选卡片", nav.action)
        assertTrue(nav.keys.contains("←"))
        assertTrue(nav.keys.contains("→"))
        assertTrue(lines.any { it.action == "打开" && it.keys == "A" })
    }

    @Test
    fun `unmapped commands are omitted`() {
        val sparse = mapOf(KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM)
        val lines = ControllerLegend.lines(sparse, ControllerLegend.Mode.CONSENT)
        assertEquals(listOf("A" to "同意"), lines.map { it.keys to it.action })
    }

    @Test
    fun `full guide keeps the original xbox table even on a grid page`() {
        val guide = ControllerLegend.fullGuide(defaults)
        val pairs = guide.map { it.keys to it.action }
        assertTrue(pairs.any { it.second == "切视频 / 选卡片 / 翻评论" && it.first.contains("左摇杆") })
        assertTrue(pairs.contains("A" to "确认"))
        assertTrue(pairs.contains("B" to "返回"))
        assertTrue(pairs.contains("X" to "点赞"))
        assertTrue(pairs.contains("Y" to "评论"))
        assertTrue(pairs.contains("L1" to "关注"))
        assertTrue(pairs.contains("R1" to "收藏"))
        assertTrue(pairs.contains("Select" to "分享"))
        assertTrue(pairs.any { it.second == "快翻" && it.first.contains("右摇杆") })
    }
}
