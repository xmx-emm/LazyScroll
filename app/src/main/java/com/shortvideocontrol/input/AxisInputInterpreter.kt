package com.shortvideocontrol.input

import com.shortvideocontrol.accessibility.GamepadCommand
import java.util.Locale
import kotlin.math.abs

internal enum class SidewaysRotation { NONE, LEFT, RIGHT }

internal data class AxisVector(val x: Float, val y: Float)

/** Prevents one controller from changing an axis action held by another controller. */
internal class AxisDeviceLatch {
    var ownerDeviceId: Int? = null
        private set

    fun claim(deviceId: Int): Boolean {
        val owner = ownerDeviceId
        if (owner == null) {
            ownerDeviceId = deviceId
            return true
        }
        return owner == deviceId
    }

    fun owns(deviceId: Int): Boolean = ownerDeviceId == deviceId

    fun release(deviceId: Int): Boolean {
        if (!owns(deviceId)) return false
        ownerDeviceId = null
        return true
    }

    /** A disconnected controller cannot send the neutral event that normally releases an axis. */
    fun releaseForDeviceRemoval(deviceId: Int): Boolean = release(deviceId)

    fun reset() {
        ownerDeviceId = null
    }
}

/** Pure axis interpretation kept separate from Android events for regression testing. */
internal object AxisInputInterpreter {

    fun strongerAxis(primary: Float, secondary: Float): Float =
        if (abs(primary) >= abs(secondary)) primary else secondary

    fun sidewaysRotationFor(deviceName: String?): SidewaysRotation {
        val normalized = deviceName.orEmpty().trim().lowercase(Locale.ROOT)
        if (!normalized.contains("joy-con") && !normalized.contains("joycon")) {
            return SidewaysRotation.NONE
        }
        return if (LEFT_MARKER.containsMatchIn(normalized)) {
            SidewaysRotation.LEFT
        } else {
            SidewaysRotation.RIGHT
        }
    }

    /** 任天堂内核驱动的命名（Nintendo Switch Left Joy-Con），按竖握方向上报真实摇杆轴 */
    fun isUprightJoyCon(deviceName: String?): Boolean =
        UPRIGHT_MARKER.containsMatchIn(deviceName.orEmpty().lowercase(Locale.ROOT))

    /** 当前握法下需要的补偿：HAT 上报对齐横握，竖握才转；内核驱动上报对齐竖握，横握才反向转 */
    private fun gripRotation(deviceName: String?, sidewaysGrip: Boolean): SidewaysRotation {
        val side = sidewaysRotationFor(deviceName)
        return when {
            !isUprightJoyCon(deviceName) -> if (sidewaysGrip) SidewaysRotation.NONE else side
            !sidewaysGrip -> SidewaysRotation.NONE
            side == SidewaysRotation.LEFT -> SidewaysRotation.RIGHT
            else -> SidewaysRotation.LEFT
        }
    }

    fun rotateNavigationAxes(
        x: Float,
        y: Float,
        rotation: SidewaysRotation,
    ): AxisVector = when (rotation) {
        SidewaysRotation.LEFT -> AxisVector(-y, x)
        SidewaysRotation.RIGHT -> AxisVector(y, -x)
        SidewaysRotation.NONE -> AxisVector(x, y)
    }

    /**
     * 没有任天堂内核驱动时，单只 JoyCon 的摇杆以 HAT 方向帽上报，系统将其合成 DPAD 按键而不是模拟轴
     * （小米 8 getevent：Joy-Con (L) = ABS_HAT0X/Y）。
     *
     * 真机结论：HAT 原生坐标系对齐**横握**（SL/SR 朝上时用户上下 = DPAD 上下）。
     * 竖握时用户"上"会报成 DPAD_LEFT，需要 90° 补偿；横握模式打开则保持原样。
     */
    fun effectiveNavigationAxes(
        x: Float,
        y: Float,
        deviceName: String?,
        sidewaysGrip: Boolean,
    ): AxisVector {
        return rotateNavigationAxes(x, y, gripRotation(deviceName, sidewaysGrip))
    }

    fun effectiveDpadKeyCode(
        keyCode: Int,
        deviceName: String?,
        sidewaysGrip: Boolean,
    ): Int {
        return rotateDpadKeyCode(keyCode, gripRotation(deviceName, sidewaysGrip))
    }

    /**
     * 竖握补偿：JoyCon (L) 用户"上"=设备 DPAD_LEFT；(R) 用户"上"=设备 DPAD_RIGHT。
     */
    fun rotateDpadKeyCode(keyCode: Int, rotation: SidewaysRotation): Int = when (rotation) {
        SidewaysRotation.NONE -> keyCode
        SidewaysRotation.LEFT -> when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> android.view.KeyEvent.KEYCODE_DPAD_UP
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
            android.view.KeyEvent.KEYCODE_DPAD_UP -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
            else -> keyCode
        }
        SidewaysRotation.RIGHT -> when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> android.view.KeyEvent.KEYCODE_DPAD_UP
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            android.view.KeyEvent.KEYCODE_DPAD_UP -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
            else -> keyCode
        }
    }

    fun navigationCommand(x: Float, y: Float, deadzone: Float): GamepadCommand? {
        val strength = maxOf(abs(x), abs(y))
        return when {
            strength < deadzone -> null
            abs(y) >= abs(x) -> if (y > 0f) GamepadCommand.NAV_DOWN else GamepadCommand.NAV_UP
            x > 0f -> GamepadCommand.NAV_RIGHT
            else -> GamepadCommand.NAV_LEFT
        }
    }

    fun fastScrollCommand(rz: Float, ry: Float, deadzone: Float): GamepadCommand? =
        fastScrollCommand(strongerAxis(rz, ry), deadzone)

    fun fastScrollCommand(value: Float, deadzone: Float): GamepadCommand? {
        return when {
            abs(value) < deadzone -> null
            value > 0f -> GamepadCommand.FAST_SCROLL_DOWN
            else -> GamepadCommand.FAST_SCROLL_UP
        }
    }

    private val UPRIGHT_MARKER = Regex("\\b(?:left|right) joy-?con\\b")
    private val LEFT_MARKER = Regex("(?:\\(\\s*l\\s*\\)|\\bleft\\b|joy-?con[\\s_-]+l\\b)")
}
