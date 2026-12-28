package com.shortvideocontrol.input

import android.content.Context
import android.os.Handler
import android.view.MotionEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.config.GamepadDeviceRepository
import kotlin.math.abs

/**
 * 摇杆/十字键轴事件 → 手柄指令
 * 左摇杆与 HAT（十字键轴形式）→ 方向导航；右摇杆纵向 → 快速滚动
 * 带迟滞（按下 0.55 / 释放 0.35）与按住自动连发
 * 支持 JoyCon 握持补偿：按上报方式和握法决定左摇杆/HAT 轴是否旋转 90°
 */
class AxisCommandResolver(
    private val appContext: Context,
    private val handler: Handler,
    private val sink: (command: GamepadCommand, fromRepeat: Boolean) -> Unit,
) {

    private val deviceRepo = GamepadDeviceRepository(appContext)

    private companion object {
        const val ENGAGE = 0.55f
        const val RELEASE = 0.35f
        const val REPEAT_FIRST_MS = 420L
        const val REPEAT_MS = 250L
    }

    /** 一组轴（左摇杆+HAT / 右摇杆）的按压状态机 */
    private inner class AxisGroup {
        var engaged: GamepadCommand? = null
        private val deviceLatch = AxisDeviceLatch()
        private val repeatRunnable = object : Runnable {
            override fun run() {
                val cmd = engaged ?: return
                sink(cmd, true)
                handler.postDelayed(this, REPEAT_MS)
            }
        }

        fun update(deviceId: Int, command: GamepadCommand?, strength: Float) {
            val current = engaged
            if (current == null) {
                if (command != null && strength >= ENGAGE) engage(deviceId, command)
            } else {
                if (!deviceLatch.owns(deviceId)) return
                if (command == null || strength < RELEASE) {
                    disengage()
                } else if (command != current && strength >= ENGAGE) {
                    disengage()
                    engage(deviceId, command)
                }
            }
        }

        private fun engage(deviceId: Int, command: GamepadCommand) {
            if (!deviceLatch.claim(deviceId)) return
            engaged = command
            sink(command, false)
            if (command.repeatable) {
                handler.postDelayed(repeatRunnable, REPEAT_FIRST_MS)
            }
        }

        fun disengage() {
            engaged = null
            deviceLatch.reset()
            handler.removeCallbacks(repeatRunnable)
        }

        fun cancel(deviceId: Int) {
            if (!deviceLatch.release(deviceId)) return
            engaged = null
            handler.removeCallbacks(repeatRunnable)
        }

        fun onInputDeviceRemoved(deviceId: Int) {
            if (!deviceLatch.releaseForDeviceRemoval(deviceId)) return
            engaged = null
            handler.removeCallbacks(repeatRunnable)
        }
    }

    private val navGroup = AxisGroup()
    private val fastGroup = AxisGroup()

    fun onMotionEvent(event: MotionEvent) {
        // Ignore every event from an unselected controller, including CANCEL.
        // Resetting here would incorrectly stop a held axis on the selected device.
        val device = event.device ?: return
        if (!deviceRepo.acceptsInputFrom(
                eventDeviceId = event.deviceId,
                eventIsVirtual = device.isVirtual,
                eventSources = device.sources,
                eventDescriptor = device.descriptor,
            )
        ) return

        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            navGroup.cancel(event.deviceId)
            fastGroup.cancel(event.deviceId)
            return
        }

        // 左摇杆 + HAT（十字键）；单只右 Joy-Con 用它唯一的摇杆
        val layout = PadLayout.of(device)
        val rightStick = layout.navigatesWithRightStick
        var lx = pickAxis(event, if (rightStick) MotionEvent.AXIS_RX else MotionEvent.AXIS_X, MotionEvent.AXIS_HAT_X)
        var ly = pickAxis(event, if (rightStick) MotionEvent.AXIS_RY else MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_Y)

        // 单只 JoyCon 按握法补偿方向（见 AxisInputInterpreter）。右摇杆快速滚动不受影响。
        val rotated = AxisInputInterpreter.effectiveNavigationAxes(
            lx,
            ly,
            event.device?.name,
            ControlPreferences.isJoyconSidewaysEnabled(appContext),
        )
        lx = rotated.x
        ly = rotated.y

        val navStrength = maxOf(abs(lx), abs(ly))
        val navCommand = AxisInputInterpreter.navigationCommand(lx, ly, RELEASE)
        navGroup.update(event.deviceId, navCommand, navStrength)

        // 右摇杆纵向（不同手柄可能报 RZ 或 RY）
        val rv = layout.rightStickY(
            rz = event.getAxisValue(MotionEvent.AXIS_RZ),
            ry = event.getAxisValue(MotionEvent.AXIS_RY),
        )
        val fastCommand = AxisInputInterpreter.fastScrollCommand(rv, RELEASE)
        fastGroup.update(event.deviceId, fastCommand, abs(rv))
    }

    private fun pickAxis(event: MotionEvent, primary: Int, secondary: Int): Float {
        val p = event.getAxisValue(primary)
        val s = event.getAxisValue(secondary)
        return AxisInputInterpreter.strongerAxis(p, s)
    }

    fun reset() {
        navGroup.disengage()
        fastGroup.disengage()
    }

    /** Stop held-axis repeats when Android reports the owning controller disconnected. */
    fun onInputDeviceRemoved(deviceId: Int) {
        navGroup.onInputDeviceRemoved(deviceId)
        fastGroup.onInputDeviceRemoved(deviceId)
    }
}
