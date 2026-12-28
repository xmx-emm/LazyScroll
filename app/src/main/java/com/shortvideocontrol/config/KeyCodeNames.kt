package com.shortvideocontrol.config

import android.view.KeyEvent

/**
 * 按键码对应的显示名称（用于设置界面）
 */
object KeyCodeNames {

    private val names = mapOf(
        KeyEvent.KEYCODE_DPAD_UP to "方向上",
        KeyEvent.KEYCODE_DPAD_DOWN to "方向下",
        KeyEvent.KEYCODE_DPAD_LEFT to "方向左",
        KeyEvent.KEYCODE_DPAD_RIGHT to "方向右",
        KeyEvent.KEYCODE_DPAD_CENTER to "确定/十字键中",
        KeyEvent.KEYCODE_BUTTON_A to "A 键",
        KeyEvent.KEYCODE_BUTTON_B to "B 键",
        KeyEvent.KEYCODE_BUTTON_X to "X 键",
        KeyEvent.KEYCODE_BUTTON_Y to "Y 键",
        KeyEvent.KEYCODE_BUTTON_L1 to "L1/LB",
        KeyEvent.KEYCODE_BUTTON_L2 to "L2/LT",
        KeyEvent.KEYCODE_BUTTON_R1 to "R1/RB",
        KeyEvent.KEYCODE_BUTTON_R2 to "R2/RT",
        KeyEvent.KEYCODE_BUTTON_SELECT to "Select/返回",
        KeyEvent.KEYCODE_BUTTON_START to "Start/菜单",
        KeyEvent.KEYCODE_BUTTON_THUMBL to "左摇杆按下",
        KeyEvent.KEYCODE_BUTTON_THUMBR to "右摇杆按下",
        KeyEvent.KEYCODE_BUTTON_MODE to "Mode/Home",
        KeyEvent.KEYCODE_BUTTON_1 to "按钮 1",
        KeyEvent.KEYCODE_BUTTON_2 to "按钮 2",
        KeyEvent.KEYCODE_BUTTON_3 to "按钮 3",
        KeyEvent.KEYCODE_BUTTON_4 to "按钮 4",
        KeyEvent.KEYCODE_BUTTON_5 to "按钮 5",
        KeyEvent.KEYCODE_BUTTON_6 to "按钮 6",
        KeyEvent.KEYCODE_BUTTON_7 to "按钮 7",
        KeyEvent.KEYCODE_BUTTON_8 to "按钮 8",
        KeyEvent.KEYCODE_BUTTON_9 to "按钮 9",
        KeyEvent.KEYCODE_BUTTON_10 to "按钮 10",
        KeyEvent.KEYCODE_BUTTON_11 to "按钮 11",
        KeyEvent.KEYCODE_BUTTON_12 to "按钮 12",
        KeyEvent.KEYCODE_BUTTON_13 to "按钮 13",
        KeyEvent.KEYCODE_BUTTON_14 to "按钮 14",
        KeyEvent.KEYCODE_BUTTON_15 to "按钮 15",
        KeyEvent.KEYCODE_BUTTON_16 to "按钮 16",
    )

    fun getName(keyCode: Int, style: KeyLabelStyle = KeyLabelStyle.STANDARD): String =
        style.printed(keyCode)?.takeIf { it.isNotEmpty() }?.let { "$it 键" }
            ?: names[keyCode] ?: "键码 $keyCode"
}
