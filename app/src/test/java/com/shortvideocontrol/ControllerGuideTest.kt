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
    fun `rail like badge sits on the top right corner of the icon`() {
        val like = ControllerGuide.Box(980, 720, 1060, 820)
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.VIDEO,
            mappings = defaults,
            screen = screen,
            anchors = mapOf(GamepadCommand.LIKE to like),
        )
        val badge = callouts.single { it.action == "点赞" }
        assertEquals("X", badge.keys)
        assertTrue(badge.badge.left > like.centerX)
        assertTrue(badge.badge.right <= screen.right)
        assertTrue(badge.badge.top <= like.top && badge.badge.bottom < like.centerY)
    }

    @Test
    fun `icon buttons show only the key and general actions form a compact column above the rail`() {
        val like = ControllerGuide.Box(980, 720, 1060, 820)
        val density = 3f
        val callouts = ControllerGuide.place(
            mode = ControllerLegend.Mode.VIDEO,
            mappings = defaults,
            screen = screen,
            anchors = mapOf(GamepadCommand.LIKE to like),
            densityScale = density,
        )
        assertFalse(callouts.single { it.action == "点赞" }.showAction)
        val panel = callouts.filter { it.showAction }
        assertEquals(listOf("↑↓" to "切视频", "A" to "暂停", "B" to "返回"), panel.map { it.keys to it.action })
        // 列表靠右放在按钮和头像上方，不能伸到画面中部，也不能互相重叠
        panel.forEach {
            assertTrue(it.badge.left > screen.width * 0.7f)
            assertTrue(it.badge.bottom < like.top - 60 * density)
        }
        panel.zipWithNext { a, b -> assertTrue(a.badge.bottom < b.badge.top) }
    }

    @Test
    fun `bottom bar layout puts keys on icons and the column at the lower right`() {
        val phone = ControllerGuide.Box(0, 0, 1116, 2480)
        val like = ControllerGuide.Box(504, 2307, 719, 2434)
        val collect = ControllerGuide.Box(719, 2307, 935, 2433)
        val callouts = ControllerGuide.place(
            ControllerLegend.Mode.VIDEO, defaults, phone,
            mapOf(
                GamepadCommand.LIKE to like,
                GamepadCommand.COLLECT to collect,
                GamepadCommand.OPEN_COMMENTS to ControllerGuide.Box(935, 2307, 1116, 2433),
                GamepadCommand.SHARE to ControllerGuide.Box(990, 130, 1090, 240),
            ),
            densityScale = 2.75f,
        )
        val x = callouts.single { it.action == "点赞" }.badge
        assertTrue("贴着爱心右上角", x.left in 547..600 && x.top in 2280..2320)
        assertTrue(callouts.single { it.action == "收藏" }.badge.right < collect.centerX + 40)
        val panel = callouts.filter { it.showAction }
        assertEquals(3, panel.size)
        panel.forEach {
            assertTrue(it.badge.left > phone.width * 0.7f)
            assertTrue(it.badge.top > phone.height * 0.65f && it.badge.bottom < phone.height * 0.78f)
        }
    }

    @Test
    fun `column falls back to the left when there is no room above the rail`() {
        val landscape = ControllerGuide.Box(0, 0, 1920, 1080)
        val like = ControllerGuide.Box(1780, 200, 1880, 300)
        val panel = ControllerGuide.place(
            ControllerLegend.Mode.VIDEO, defaults, landscape, mapOf(GamepadCommand.LIKE to like), densityScale = 3f,
        ).filter { it.showAction }
        assertEquals(3, panel.size)
        panel.forEach { assertTrue(it.badge.right < landscape.width * 0.3f) }
    }

    @Test
    fun `long key names are shortened on icons`() {
        val share = ControllerGuide.Box(980, 1200, 1060, 1300)
        val badge = ControllerGuide.place(
            ControllerLegend.Mode.VIDEO, defaults, screen, mapOf(GamepadCommand.SHARE to share),
        ).single { it.action == "分享" }
        assertEquals("SEL", badge.keys)
    }

    @Test
    fun `each action shows one primary key and fast scroll shows the trigger pair`() {
        val withTriggers = defaults + mapOf(
            KeyEvent.KEYCODE_BUTTON_L2 to GamepadCommand.FAST_SCROLL_UP,
            KeyEvent.KEYCODE_BUTTON_R2 to GamepadCommand.FAST_SCROLL_DOWN,
        )
        val keys = ControllerGuide.place(ControllerLegend.Mode.GRID, withTriggers, screen, emptyMap())
            .associate { it.action to it.keys }
        assertEquals("L2 R2", keys["翻页"])
        assertEquals("A", keys["打开"])
        assertEquals(4, keys.getValue("选视频").length)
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
        assertTrue(actions.contains("选视频"))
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
}
