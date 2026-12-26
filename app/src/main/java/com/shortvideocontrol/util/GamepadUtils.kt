package com.shortvideocontrol.util

import android.view.InputDevice
import android.view.KeyEvent

/**
 * 手柄相关工具函数
 * 统一手柄类型判断与可映射按键检测，支持 JoyCon、Xbox、第三方手柄
 */
object GamepadUtils {

    /**
     * 判断是否为手柄类输入设备（包括 SOURCE_CLASS_JOYSTICK 以兼容更多设备）
     */
    fun InputDevice.isGamepadInput(): Boolean {
        val sources = sources
        return (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (sources and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD ||
                (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
                (sources and InputDevice.SOURCE_CLASS_JOYSTICK) == InputDevice.SOURCE_CLASS_JOYSTICK
    }

    /**
     * 判断 sources 位掩码是否表示手柄类输入
     */
    fun isGamepadSources(sources: Int): Boolean {
        return (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (sources and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD ||
                (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
                (sources and InputDevice.SOURCE_CLASS_JOYSTICK) == InputDevice.SOURCE_CLASS_JOYSTICK
    }

    /** Android always exposes a synthetic id=-1 DPAD device; it is not a connected controller. */
    internal fun isUsableGamepadDevice(id: Int, isVirtual: Boolean, sources: Int): Boolean =
        id >= 0 && !isVirtual && isGamepadSources(sources)

    /**
     * 判断按键是否可映射（方向键、ABXY、肩键等）
     */
    fun isMappableKeyCode(keyCode: Int): Boolean {
        return keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE ||
                (keyCode >= KeyEvent.KEYCODE_BUTTON_1 && keyCode <= KeyEvent.KEYCODE_BUTTON_16)
    }

    internal fun isUsableGamepadKey(
        keyCode: Int,
        deviceId: Int,
        isVirtual: Boolean,
        sources: Int,
    ): Boolean =
        isMappableKeyCode(keyCode) && isUsableGamepadDevice(deviceId, isVirtual, sources)
}
