package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.input.PauseComboTracker
import com.shortvideocontrol.input.PauseComboTracker.KeyDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseComboTrackerTest {

    private val select = KeyEvent.KEYCODE_BUTTON_SELECT
    private val start = KeyEvent.KEYCODE_BUTTON_START

    @Test
    fun `short press of a member key defers dispatch to key up`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(select, isDown = true, nowMs = 0L))
        assertEquals(KeyDecision.DISPATCH, tracker.onKey(select, isDown = false, nowMs = 120L))
    }

    @Test
    fun `non member keys are ignored`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        assertEquals(
            KeyDecision.IGNORE,
            tracker.onKey(KeyEvent.KEYCODE_BUTTON_A, isDown = true, nowMs = 0L),
        )
    }

    @Test
    fun `holding both keys past threshold toggles once and swallows releases`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(select, isDown = true, nowMs = 0L))
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(start, isDown = true, nowMs = 50L))
        // 按键重复事件驱动阈值判断
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(start, isDown = true, nowMs = 300L))
        assertEquals(KeyDecision.TOGGLE, tracker.onKey(start, isDown = true, nowMs = 700L))
        // 触发后继续按住不再重复触发
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(start, isDown = true, nowMs = 900L))
        // 抬起两键都被吞掉，不派发映射指令
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(select, isDown = false, nowMs = 1000L))
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(start, isDown = false, nowMs = 1010L))
    }

    @Test
    fun `aborted combo below threshold dispatches nothing`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        tracker.onKey(select, isDown = true, nowMs = 0L)
        tracker.onKey(start, isDown = true, nowMs = 50L)
        // 未达阈值就放开：两个键的抬起都不再派发
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(start, isDown = false, nowMs = 200L))
        assertEquals(KeyDecision.SWALLOW, tracker.onKey(select, isDown = false, nowMs = 210L))
    }

    @Test
    fun `delayed check fires when no repeat events arrive`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        tracker.onKey(select, isDown = true, nowMs = 0L)
        tracker.onKey(start, isDown = true, nowMs = 40L)
        assertTrue(tracker.isArmed)
        assertFalse(tracker.checkHold(nowMs = 400L))
        assertTrue(tracker.checkHold(nowMs = 700L))
        // 只触发一次
        assertFalse(tracker.checkHold(nowMs = 900L))
    }

    @Test
    fun `combo can fire again after full release`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        tracker.onKey(select, isDown = true, nowMs = 0L)
        tracker.onKey(start, isDown = true, nowMs = 10L)
        assertEquals(KeyDecision.TOGGLE, tracker.onKey(start, isDown = true, nowMs = 700L))
        tracker.onKey(select, isDown = false, nowMs = 800L)
        tracker.onKey(start, isDown = false, nowMs = 810L)

        tracker.onKey(select, isDown = true, nowMs = 2000L)
        tracker.onKey(start, isDown = true, nowMs = 2010L)
        assertEquals(KeyDecision.TOGGLE, tracker.onKey(select, isDown = true, nowMs = 2700L))
    }

    @Test
    fun `key up without tracked key down is ignored after reset`() {
        val tracker = PauseComboTracker(holdMs = 600L)
        tracker.onKey(select, isDown = true, nowMs = 0L)
        tracker.reset()
        assertEquals(KeyDecision.IGNORE, tracker.onKey(select, isDown = false, nowMs = 100L))
    }
}
