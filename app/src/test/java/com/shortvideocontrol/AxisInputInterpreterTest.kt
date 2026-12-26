package com.shortvideocontrol

import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.input.AxisDeviceLatch
import com.shortvideocontrol.input.AxisInputInterpreter
import com.shortvideocontrol.input.AxisVector
import com.shortvideocontrol.input.SidewaysRotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AxisInputInterpreterTest {

    @Test
    fun `recognizes JoyCon name variants and applies side-specific rotation`() {
        val left = AxisInputInterpreter.sidewaysRotationFor("Nintendo JoyCon (L)")
        val right = AxisInputInterpreter.sidewaysRotationFor("Joy-Con (R)")

        assertEquals(SidewaysRotation.LEFT, left)
        assertEquals(SidewaysRotation.RIGHT, right)
        assertEquals(SidewaysRotation.NONE, AxisInputInterpreter.sidewaysRotationFor("Xbox Controller"))
        assertEquals(AxisVector(-0.75f, 0.25f), AxisInputInterpreter.rotateNavigationAxes(0.25f, 0.75f, left))
        assertEquals(AxisVector(0.75f, -0.25f), AxisInputInterpreter.rotateNavigationAxes(0.25f, 0.75f, right))
    }

    @Test
    fun `vertical JoyCon L remaps hat dpad keys so physical left means up`() {
        // 小米 8 真机：HAT 原生对齐横握。竖握时 (L) 用户"上"对应 DPAD_LEFT
        val rotation = SidewaysRotation.LEFT
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_UP,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_LEFT, rotation),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_DOWN,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_RIGHT, rotation),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_UP, rotation),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_LEFT,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_DOWN, rotation),
        )
    }

    @Test
    fun `vertical JoyCon R remaps hat dpad keys so physical right means up`() {
        val rotation = SidewaysRotation.RIGHT
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_UP,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_RIGHT, rotation),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_DOWN,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_LEFT, rotation),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_LEFT,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_UP, rotation),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_DOWN, rotation),
        )
    }

    @Test
    fun `sideways grip keeps JoyCon hat identity and vertical grip remaps left to up`() {
        val leftName = "Nintendo Switch Joy-Con (L)"
        val up = android.view.KeyEvent.KEYCODE_DPAD_UP
        val left = android.view.KeyEvent.KEYCODE_DPAD_LEFT

        assertEquals(up, AxisInputInterpreter.effectiveDpadKeyCode(up, leftName, sidewaysGrip = true))
        assertEquals(left, AxisInputInterpreter.effectiveDpadKeyCode(left, leftName, sidewaysGrip = true))
        assertEquals(up, AxisInputInterpreter.effectiveDpadKeyCode(left, leftName, sidewaysGrip = false))
        assertEquals(up, AxisInputInterpreter.effectiveDpadKeyCode(up, "Xbox Wireless Controller", sidewaysGrip = false))
        val sidewaysUp = AxisInputInterpreter.effectiveNavigationAxes(0f, -1f, leftName, sidewaysGrip = true)
        assertEquals(GamepadCommand.NAV_UP, AxisInputInterpreter.navigationCommand(sidewaysUp.x, sidewaysUp.y, 0.35f))
        val verticalUp = AxisInputInterpreter.effectiveNavigationAxes(-1f, 0f, leftName, sidewaysGrip = false)
        assertEquals(GamepadCommand.NAV_UP, AxisInputInterpreter.navigationCommand(verticalUp.x, verticalUp.y, 0.35f))
    }

    @Test
    fun `dpad remap leaves non-directional keys and non-JoyCon devices untouched`() {
        assertEquals(
            android.view.KeyEvent.KEYCODE_BUTTON_A,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_BUTTON_A, SidewaysRotation.LEFT),
        )
        assertEquals(
            android.view.KeyEvent.KEYCODE_DPAD_UP,
            AxisInputInterpreter.rotateDpadKeyCode(android.view.KeyEvent.KEYCODE_DPAD_UP, SidewaysRotation.NONE),
        )
    }

    @Test
    fun `resolves dominant axes while respecting the release deadzone`() {
        val deadzone = 0.35f

        assertNull(AxisInputInterpreter.navigationCommand(0.34f, -0.2f, deadzone))
        assertEquals(GamepadCommand.NAV_UP, AxisInputInterpreter.navigationCommand(0.4f, -0.8f, deadzone))
        assertEquals(GamepadCommand.NAV_RIGHT, AxisInputInterpreter.navigationCommand(0.8f, -0.4f, deadzone))
        assertEquals(GamepadCommand.FAST_SCROLL_UP, AxisInputInterpreter.fastScrollCommand(0.2f, -0.9f, deadzone))
        assertEquals(GamepadCommand.FAST_SCROLL_DOWN, AxisInputInterpreter.fastScrollCommand(0.7f, -0.6f, deadzone))
    }

    @Test
    fun `axis ownership ignores other controllers until the owner releases`() {
        val latch = AxisDeviceLatch()

        assertTrue(latch.claim(4))
        assertFalse(latch.claim(9))
        assertFalse(latch.release(9))
        assertEquals(4, latch.ownerDeviceId)
        assertTrue(latch.release(4))
        assertTrue(latch.claim(9))
        assertEquals(9, latch.ownerDeviceId)
    }

    @Test
    fun `device removal releases only the controller that owns an axis`() {
        val latch = AxisDeviceLatch()
        assertTrue(latch.claim(4))

        assertFalse(latch.releaseForDeviceRemoval(9))
        assertEquals(4, latch.ownerDeviceId)
        assertTrue(latch.releaseForDeviceRemoval(4))
        assertNull(latch.ownerDeviceId)
    }
}
