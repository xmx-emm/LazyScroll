package com.shortvideocontrol.input

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.config.GamepadBrand
import com.shortvideocontrol.config.KeyLabelStyle
import com.shortvideocontrol.util.GamepadUtils
import java.util.concurrent.ConcurrentHashMap

/** 判断手柄上报方式所需的设备特征 */
internal data class PadTraits(
    val name: String,
    val vendorId: Int = 0,
    /** 按键表里有 C 和 Z：普通手柄没有，说明按键是按编号顺序直接上报的 */
    val hasSequentialKeys: Boolean = false,
    val hasTriggerAxes: Boolean = false,
    val hasRyAndRz: Boolean = false,
)

/**
 * 手柄的上报方式。同一只手柄在不同系统上键码和轴可能不同，这里统一换算成标准键码。
 */
internal enum class PadLayout {
    STANDARD,

    /** 任天堂内核驱动下的单只 Joy-Con：摇杆是真实模拟轴，按竖握方向上报 */
    LEFT_JOYCON,
    RIGHT_JOYCON,

    /** PS4/PS5 手柄，系统既没有驱动也没有按键表：按键按编号顺序上报，RX/RY 是扳机 */
    PS_RAW,

    /** PS4/PS5 手柄，有驱动但没有按键表：□△ 对调，Z/RZ 是扳机 */
    PS_DRIVER;

    fun resolveKeyCode(keyCode: Int, scanCode: Int, deviceName: String?, sidewaysGrip: Boolean): Int {
        // 系统通用按键表没有收录这四个方向键，上报为未知键码，只能看扫描码
        val dpad = DPAD_SCAN_CODES[scanCode]
        return when {
            this == LEFT_JOYCON && dpad != null -> {
                val position = AxisInputInterpreter.effectiveDpadKeyCode(dpad, deviceName, sidewaysGrip)
                LEFT_JOYCON_FACE.getValue(position)
            }
            // 左 Joy-Con 没有 R1，截图键代替
            this == LEFT_JOYCON && keyCode == KeyEvent.KEYCODE_BUTTON_Z -> KeyEvent.KEYCODE_BUTTON_R1
            this == PS_RAW -> PS_RAW_KEYS[keyCode] ?: keyCode
            this == PS_DRIVER -> PS_DRIVER_KEYS[keyCode] ?: keyCode
            keyCode == KeyEvent.KEYCODE_UNKNOWN && dpad != null -> dpad
            else -> AxisInputInterpreter.effectiveDpadKeyCode(keyCode, deviceName, sidewaysGrip)
        }
    }

    /** 单只右 Joy-Con 只有一个摇杆，上报为右摇杆；拿它当方向用，否则选不了卡片 */
    val navigatesWithRightStick: Boolean get() = this == RIGHT_JOYCON

    /** 右摇杆纵向。PS 手柄缺按键表时另一个轴是扳机，松开时读数为 -1，不能当摇杆。 */
    fun rightStickY(rz: Float, ry: Float): Float = when (this) {
        PS_RAW -> rz
        PS_DRIVER -> ry
        RIGHT_JOYCON -> 0f
        else -> AxisInputInterpreter.strongerAxis(rz, ry)
    }

    companion object {
        private const val VENDOR_SONY = 0x054C
        private const val CACHE_LIMIT = 16

        private val DPAD_SCAN_CODES = mapOf(
            544 to KeyEvent.KEYCODE_DPAD_UP,
            545 to KeyEvent.KEYCODE_DPAD_DOWN,
            546 to KeyEvent.KEYCODE_DPAD_LEFT,
            547 to KeyEvent.KEYCODE_DPAD_RIGHT,
        )

        /** 左 Joy-Con 没有 ABXY，方向由摇杆负责，四个方向键按所在位置当 ABXY 用 */
        private val LEFT_JOYCON_FACE = mapOf(
            KeyEvent.KEYCODE_DPAD_DOWN to KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_DPAD_RIGHT to KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_DPAD_UP to KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_DPAD_LEFT to KeyEvent.KEYCODE_BUTTON_Y,
        )

        /** 实际顺序：□ ✕ ○ △ L1 R1 L2 R2 分享 选项 L3 R3 PS 触摸板 */
        private val PS_RAW_KEYS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_B to KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_C to KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X to KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_Y to KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_Z to KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L1 to KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R1 to KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_L2 to KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_R2 to KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT to KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_START to KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_THUMBL to KeyEvent.KEYCODE_BUTTON_1,
        )

        private val PS_DRIVER_KEYS = mapOf(
            KeyEvent.KEYCODE_BUTTON_X to KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_Y to KeyEvent.KEYCODE_BUTTON_X,
        )

        private val cache = ConcurrentHashMap<Int, PadLayout>()

        fun detect(traits: PadTraits): PadLayout = when {
            AxisInputInterpreter.isUprightJoyCon(traits.name) ->
                if (AxisInputInterpreter.sidewaysRotationFor(traits.name) == SidewaysRotation.LEFT) LEFT_JOYCON
                else RIGHT_JOYCON
            traits.vendorId != VENDOR_SONY || traits.hasTriggerAxes || !traits.hasRyAndRz -> STANDARD
            traits.hasSequentialKeys -> PS_RAW
            else -> PS_DRIVER
        }

        /** 每次连接的设备编号都不同，结果可以一直沿用；hasKeys 要跨进程查询，不能每个事件都查 */
        fun of(device: InputDevice): PadLayout = cache[device.id] ?: detect(traitsOf(device)).also {
            if (cache.size >= CACHE_LIMIT) cache.clear()
            cache[device.id] = it
        }

        private fun traitsOf(device: InputDevice): PadTraits {
            val sony = device.vendorId == VENDOR_SONY
            val axes = if (sony) device.motionRanges.map { it.axis }.toSet() else emptySet()
            return PadTraits(
                name = device.name.orEmpty(),
                vendorId = device.vendorId,
                hasSequentialKeys = sony &&
                    device.hasKeys(KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_Z).all { it },
                hasTriggerAxes = MotionEvent.AXIS_LTRIGGER in axes || MotionEvent.AXIS_BRAKE in axes,
                hasRyAndRz = MotionEvent.AXIS_RY in axes && MotionEvent.AXIS_RZ in axes,
            )
        }
    }
}

/** 手柄按键事件的统一入口：控制服务、按键测试和改键页都从这里取键码，保证看到的和执行的一致 */
internal object GamepadKeys {

    private const val VENDOR_NINTENDO = 0x057E
    private const val PRODUCT_SWITCH_PRO = 0x2009

    /** 换算后的标准键码；不是手柄按键时返回 null */
    fun effectiveKeyCode(context: Context, event: KeyEvent): Int? {
        val device = event.device ?: return null
        if (!GamepadUtils.isUsableGamepadDevice(event.deviceId, device.isVirtual, device.sources)) return null
        return PadLayout.of(device).resolveKeyCode(
            keyCode = event.keyCode,
            scanCode = event.scanCode,
            deviceName = device.name,
            sidewaysGrip = ControlPreferences.isJoyconSidewaysEnabled(context),
        ).takeIf(GamepadUtils::isMappableKeyCode)
    }

    fun labelStyle(context: Context, device: InputDevice): KeyLabelStyle = when {
        PadLayout.of(device) == PadLayout.LEFT_JOYCON ->
            if (ControlPreferences.isJoyconSidewaysEnabled(context)) KeyLabelStyle.LEFT_JOYCON_SIDEWAYS
            else KeyLabelStyle.LEFT_JOYCON
        PadLayout.of(device) == PadLayout.RIGHT_JOYCON -> KeyLabelStyle.RIGHT_JOYCON
        device.vendorId == VENDOR_NINTENDO && device.productId == PRODUCT_SWITCH_PRO -> KeyLabelStyle.SWITCH_PRO
        GamepadBrand.detect(device.vendorId, device.productId, device.name.orEmpty()) ==
            GamepadBrand.PLAYSTATION -> KeyLabelStyle.PLAYSTATION
        else -> KeyLabelStyle.STANDARD
    }

    /** 还没按过键时用已连接的手柄；接了多只时优先按键齐全的那只 */
    fun connectedLabelStyle(context: Context): KeyLabelStyle {
        val styles = InputDevice.getDeviceIds().toList()
            .mapNotNull(InputDevice::getDevice)
            .filter { GamepadUtils.isUsableGamepadDevice(it.id, it.isVirtual, it.sources) }
            .map { labelStyle(context, it) }
        return styles.minByOrNull { if (!it.isSingleJoyCon) 0 else if (it == KeyLabelStyle.RIGHT_JOYCON) 1 else 2 }
            ?: KeyLabelStyle.STANDARD
    }
}
