package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.overlay.ControllerGuide
import com.shortvideocontrol.accessibility.overlay.ControllerGuideAnchors
import com.shortvideocontrol.accessibility.overlay.ControllerLegend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerGuideTest {

    private val screen = ControllerGuide.Box(0, 0, 1080, 1920)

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
    fun `rail like badge sits to the left of the button`() {
        val like = ControllerGuide.Box(980, 720, 1060, 820)
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.VIDEO,
            mappings = defaults,
            screen = screen,
            anchors = mapOf(GamepadCommand.LIKE to like),
        )
        val badge = callouts.single { it.action == "点赞" }
        assertEquals("X", badge.keys)
        assertTrue(badge.badge.right <= like.left)
        assertTrue(badge.badge.centerY in (like.top - 20)..(like.bottom + 20))
    }

    @Test
    fun `consent agree badge sits above action bounds`() {
        val agree = ControllerGuide.Box(120, 1400, 960, 1520)
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.CONSENT,
            mappings = defaults,
            screen = screen,
            anchors = mapOf(GamepadCommand.CONFIRM to agree),
        )
        val badge = callouts.single { it.action == "同意" }
        assertEquals("A", badge.keys)
        assertEquals(agree, badge.target)
        assertTrue(badge.badge.bottom <= agree.top || badge.badge.top >= agree.bottom)
    }

    @Test
    fun `grid without rail does not invent like or follow`() {
        val card = ControllerGuide.Box(40, 400, 520, 900)
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.GRID,
            mappings = defaults,
            screen = screen,
            anchors = mapOf(
                GamepadCommand.NAV_UP to card,
                GamepadCommand.CONFIRM to card,
            ),
        )
        val actions = callouts.map { it.action }
        assertTrue(actions.contains("选卡片"))
        assertTrue(actions.contains("打开"))
        assertTrue(actions.contains("返回"))
        assertFalse(actions.contains("点赞"))
        assertFalse(actions.contains("关注"))
        assertFalse(actions.contains("收藏"))
        assertFalse(actions.contains("分享"))
    }

    @Test
    fun `unmapped commands are omitted even with anchors`() {
        val sparse = mapOf(KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM)
        val agree = ControllerGuide.Box(120, 1400, 960, 1520)
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.CONSENT,
            mappings = sparse,
            screen = screen,
            anchors = mapOf(GamepadCommand.CONFIRM to agree),
        )
        assertEquals(listOf("同意"), callouts.map { it.action })
        assertEquals("A", callouts.single().keys)
    }

    @Test
    fun `stacked rail badges do not overlap`() {
        val like = ControllerGuide.Box(980, 700, 1060, 780)
        val comment = ControllerGuide.Box(980, 790, 1060, 870)
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.VIDEO,
            mappings = defaults,
            screen = screen,
            anchors = mapOf(
                GamepadCommand.LIKE to like,
                GamepadCommand.OPEN_COMMENTS to comment,
            ),
        )
        val likeBadge = callouts.single { it.action == "点赞" }.badge
        val commentBadge = callouts.single { it.action == "评论" }.badge
        val overlap = likeBadge.left < commentBadge.right && likeBadge.right > commentBadge.left &&
            likeBadge.top < commentBadge.bottom && likeBadge.bottom > commentBadge.top
        assertFalse(overlap)
    }

    @Test
    fun `video follow is omitted without a node or calibration`() {
        val merged = ControllerGuideAnchors.mergeVideoTargets(
            screen = screen,
            nodeBounds = emptyMap(),
            calibrated = emptyMap(),
        )
        assertFalse(merged.containsKey(GamepadCommand.FOLLOW))
        assertTrue(merged.containsKey(GamepadCommand.LIKE))
        assertTrue(merged.containsKey(GamepadCommand.OPEN_COMMENTS))
    }

    @Test
    fun `calibrated follow wins over missing node`() {
        val merged = ControllerGuideAnchors.mergeVideoTargets(
            screen = screen,
            nodeBounds = emptyMap(),
            calibrated = mapOf(GamepadCommand.FOLLOW to (0.9f to 0.28f)),
        )
        val follow = merged.getValue(GamepadCommand.FOLLOW)
        assertTrue(follow.centerX > screen.width * 0.7f)
    }

    @Test
    fun `first visible card prefers the top-left cell`() {
        val cells = listOf(
            ControllerGuide.Box(40, 2000, 500, 2500),
            ControllerGuide.Box(40, 420, 500, 900),
            ControllerGuide.Box(540, 420, 1000, 900),
        )
        val first = ControllerGuideAnchors.firstVisibleCard(cells, screen)
        assertEquals(ControllerGuide.Box(40, 420, 500, 900), first)
    }
}
