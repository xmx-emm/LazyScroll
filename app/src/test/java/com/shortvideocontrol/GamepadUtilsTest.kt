package com.shortvideocontrol

import android.view.InputDevice
import android.view.KeyEvent
import com.shortvideocontrol.config.GamepadDevice
import com.shortvideocontrol.config.GamepadDeviceSelection
import com.shortvideocontrol.config.GamepadDeviceRepository
import com.shortvideocontrol.util.GamepadUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadUtilsTest {

    @Test
    fun `negative device id is excluded independently of virtual flag`() {
        assertFalse(
            GamepadUtils.isUsableGamepadDevice(
                id = -1,
                isVirtual = false,
                sources = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD,
            )
        )
    }

    @Test
    fun `virtual devices are excluded even when they advertise gamepad sources`() {
        assertFalse(
            GamepadUtils.isUsableGamepadDevice(
                id = 8,
                isVirtual = true,
                sources = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK,
            )
        )
    }

    @Test
    fun `each physical controller source remains supported including id zero`() {
        listOf(
            InputDevice.SOURCE_DPAD,
            InputDevice.SOURCE_GAMEPAD,
            InputDevice.SOURCE_JOYSTICK,
        ).forEach { sources ->
            assertTrue(
                GamepadUtils.isUsableGamepadDevice(
                    id = 0,
                    isVirtual = false,
                    sources = sources,
                )
            )
        }
    }

    @Test
    fun `physical keyboard without controller sources is excluded`() {
        assertFalse(
            GamepadUtils.isUsableGamepadDevice(
                id = 3,
                isVirtual = false,
                sources = InputDevice.SOURCE_KEYBOARD,
            )
        )
    }

    @Test
    fun `bindable keys require both a supported key code and a usable controller`() {
        assertTrue(
            GamepadUtils.isUsableGamepadKey(
                KeyEvent.KEYCODE_BUTTON_A,
                deviceId = 3,
                isVirtual = false,
                sources = InputDevice.SOURCE_GAMEPAD,
            )
        )
        assertFalse(
            GamepadUtils.isUsableGamepadKey(
                KeyEvent.KEYCODE_BACK,
                deviceId = 3,
                isVirtual = false,
                sources = InputDevice.SOURCE_GAMEPAD,
            )
        )
        assertFalse(
            GamepadUtils.isUsableGamepadKey(
                KeyEvent.KEYCODE_DPAD_UP,
                deviceId = 3,
                isVirtual = false,
                sources = InputDevice.SOURCE_KEYBOARD,
            )
        )
        assertFalse(
            GamepadUtils.isUsableGamepadKey(
                KeyEvent.KEYCODE_BUTTON_A,
                deviceId = 3,
                isVirtual = true,
                sources = InputDevice.SOURCE_GAMEPAD,
            )
        )
    }

    @Test
    fun `stable descriptor follows reconnect and rejects a reused runtime id`() {
        val original = GamepadDevice(
            id = 4,
            descriptor = "controller-a",
            name = "Controller A",
            vendorId = 1,
            productId = 1,
        )
        val selection = requireNotNull(GamepadDeviceSelection.forDescriptor(original.descriptor))

        assertTrue(GamepadDeviceSelection.matches(selection, original.copy(id = 9).descriptor))
        assertFalse(
            GamepadDeviceSelection.matches(
                selection,
                original.copy(descriptor = "controller-b").descriptor,
            )
        )
    }

    @Test
    fun `legacy runtime id migrates only when its current controller is known`() {
        val connected = listOf(
            GamepadDevice(4, "controller-a", "Controller A", 1, 1),
            GamepadDevice(9, "controller-b", "Controller B", 2, 2),
        )

        assertEquals(
            GamepadDeviceSelection.forDescriptor("controller-a"),
            GamepadDeviceSelection.fromLegacyId(4, connected),
        )
        assertNull(GamepadDeviceSelection.fromLegacyId(7, connected))
        assertEquals(
            GamepadDeviceSelection.ALL_DEVICES,
            GamepadDeviceSelection.fromLegacyId(
                GamepadDeviceRepository.ALL_DEVICES_ID,
                emptyList(),
            ),
        )
    }
}
