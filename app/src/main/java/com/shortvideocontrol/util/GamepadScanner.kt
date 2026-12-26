package com.shortvideocontrol.util

import android.view.InputDevice
import com.shortvideocontrol.config.GamepadDevice
import com.shortvideocontrol.config.toGamepadDevice

/**
 * 扫描已连接的手柄设备
 */
object GamepadScanner {

    fun getConnectedGamepads(): List<GamepadDevice> {
        return InputDevice.getDeviceIds()
            .map { InputDevice.getDevice(it)?.toGamepadDevice() }
            .filterNotNull()
    }
}
