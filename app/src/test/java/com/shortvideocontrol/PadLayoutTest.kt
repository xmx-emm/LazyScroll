package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.overlay.ControllerGuide
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyLabelStyle
import com.shortvideocontrol.input.AxisInputInterpreter
import com.shortvideocontrol.input.PadLayout
import com.shortvideocontrol.input.PadTraits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PadLayoutTest {

    private val left = "Nintendo Switch Left Joy-Con"
    private val right = "Nintendo Switch Right Joy-Con"

    private fun PadLayout.key(keyCode: Int, scanCode: Int = 0, name: String = "", sideways: Boolean = false) =
        resolveKeyCode(keyCode, scanCode, name, sideways)

    @Test
    fun `detects how each controller reports`() {
        assertEquals(PadLayout.LEFT_JOYCON, PadLayout.detect(PadTraits(left)))
        assertEquals(PadLayout.RIGHT_JOYCON, PadLayout.detect(PadTraits(right)))
        // 小米 8：没有内核驱动，仍按 HAT 处理
        assertEquals(PadLayout.STANDARD, PadLayout.detect(PadTraits("Joy-Con (L)")))
        val sony = PadTraits("DualSense Wireless Controller", vendorId = 0x054C, hasRyAndRz = true)
        assertEquals(PadLayout.STANDARD, PadLayout.detect(sony.copy(hasTriggerAxes = true)))
        assertEquals(PadLayout.PS_RAW, PadLayout.detect(sony.copy(hasSequentialKeys = true)))
        assertEquals(PadLayout.PS_DRIVER, PadLayout.detect(sony))
        assertEquals(PadLayout.STANDARD, PadLayout.detect(sony.copy(vendorId = 0x045E)))
    }

    @Test
    fun `left JoyCon direction buttons act as face buttons by position`() {
        fun press(scan: Int, sideways: Boolean) =
            PadLayout.LEFT_JOYCON.key(KeyEvent.KEYCODE_UNKNOWN, scan, left, sideways)
        // 扫描码：544 上、545 下、546 左、547 右
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, press(544, false))
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, press(545, false))
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, press(546, false))
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, press(547, false))
        // 横握后印着「右」的键在最上面，「左」在最下面
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, press(547, true))
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, press(546, true))
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, press(544, true))
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, press(545, true))
        // 截图键代替没有的 R1；系统由摇杆合成的方向键没有扫描码，仍是方向
        assertEquals(KeyEvent.KEYCODE_BUTTON_R1, PadLayout.LEFT_JOYCON.key(KeyEvent.KEYCODE_BUTTON_Z, 309, left))
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, PadLayout.LEFT_JOYCON.key(KeyEvent.KEYCODE_DPAD_UP, 0, left))
    }

    @Test
    fun `kernel driven JoyCon sticks are upright and rotate only when held sideways`() {
        fun nav(x: Float, y: Float, name: String, sideways: Boolean): GamepadCommand? {
            val axes = AxisInputInterpreter.effectiveNavigationAxes(x, y, name, sideways)
            return AxisInputInterpreter.navigationCommand(axes.x, axes.y, 0.35f)
        }
        for (name in listOf(left, right)) {
            assertEquals(GamepadCommand.NAV_UP, nav(0f, -1f, name, false))
            assertEquals(GamepadCommand.NAV_LEFT, nav(-1f, 0f, name, false))
        }
        assertEquals(GamepadCommand.NAV_UP, nav(1f, 0f, left, true))
        assertEquals(GamepadCommand.NAV_LEFT, nav(0f, -1f, left, true))
        assertEquals(GamepadCommand.NAV_UP, nav(-1f, 0f, right, true))
        assertEquals(GamepadCommand.NAV_RIGHT, nav(0f, -1f, right, true))
    }

    @Test
    fun `direction buttons missing from the system key table still work on other controllers`() {
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, PadLayout.STANDARD.key(KeyEvent.KEYCODE_UNKNOWN, 546, "Pad"))
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, PadLayout.STANDARD.key(KeyEvent.KEYCODE_UNKNOWN, 30, "Pad"))
    }

    @Test
    fun `PlayStation controllers without a key table are corrected`() {
        // 按编号顺序上报：□ ✕ ○ △
        val raw = listOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_X,
        ).map { KeyLabelStyle.PLAYSTATION.printed(PadLayout.PS_RAW.key(it)) }
        assertEquals(listOf("□", "✕", "○", "△"), raw)
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, PadLayout.PS_DRIVER.key(KeyEvent.KEYCODE_BUTTON_X))
        // 松开的扳机读数为 -1，不能触发快速滚动
        assertEquals(0f, PadLayout.PS_RAW.rightStickY(rz = 0f, ry = -1f))
        assertEquals(0f, PadLayout.PS_DRIVER.rightStickY(rz = -1f, ry = 0f))
    }

    @Test
    fun `hints use what is printed on the controller in hand`() {
        val keys = mapOf(
            GamepadCommand.NAV_UP to listOf(KeyEvent.KEYCODE_DPAD_UP),
            GamepadCommand.CONFIRM to listOf(KeyEvent.KEYCODE_BUTTON_A),
            GamepadCommand.BACK to listOf(KeyEvent.KEYCODE_BUTTON_B),
            GamepadCommand.COIN to listOf(KeyEvent.KEYCODE_BUTTON_THUMBR),
        )
        fun hint(command: GamepadCommand, style: KeyLabelStyle) =
            ControllerGuide.keysFor(listOf(command), keys, style)
        assertEquals("✕", hint(GamepadCommand.CONFIRM, KeyLabelStyle.PLAYSTATION))
        assertEquals("▼", hint(GamepadCommand.CONFIRM, KeyLabelStyle.LEFT_JOYCON))
        assertEquals("◀", hint(GamepadCommand.CONFIRM, KeyLabelStyle.LEFT_JOYCON_SIDEWAYS))
        assertEquals("B", hint(GamepadCommand.CONFIRM, KeyLabelStyle.RIGHT_JOYCON))
        assertEquals("A", hint(GamepadCommand.BACK, KeyLabelStyle.SWITCH_PRO))
        assertEquals("摇杆", hint(GamepadCommand.NAV_UP, KeyLabelStyle.RIGHT_JOYCON))
        assertEquals("↑", hint(GamepadCommand.NAV_UP, KeyLabelStyle.PLAYSTATION))
        // 手柄上没有的按键不显示
        assertNull(hint(GamepadCommand.COIN, KeyLabelStyle.LEFT_JOYCON))
        assertEquals("○ 键", KeyCodeNames.getName(KeyEvent.KEYCODE_BUTTON_B, KeyLabelStyle.PLAYSTATION))
        assertEquals("B 键", KeyCodeNames.getName(KeyEvent.KEYCODE_BUTTON_B))
    }
}
