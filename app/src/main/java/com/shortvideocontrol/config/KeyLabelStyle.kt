package com.shortvideocontrol.config

import android.view.KeyEvent

/** 手柄外壳上印的按键文字。键码统一后，提示仍要显示用户手里那只手柄的标记。 */
enum class KeyLabelStyle {
    STANDARD,
    PLAYSTATION,
    SWITCH_PRO,
    RIGHT_JOYCON,
    LEFT_JOYCON,
    LEFT_JOYCON_SIDEWAYS;

    /** 单只 Joy-Con：没有单独的方向键，方向只能用摇杆 */
    val isSingleJoyCon: Boolean
        get() = this == RIGHT_JOYCON || this == LEFT_JOYCON || this == LEFT_JOYCON_SIDEWAYS

    /** 返回 null 表示沿用通用名称，空串表示这只手柄没有该按键 */
    fun printed(keyCode: Int): String? = when (this) {
        STANDARD -> null
        PLAYSTATION -> PLAYSTATION_LABELS[keyCode]
        SWITCH_PRO -> SWITCH_PRO_LABELS[keyCode]
        RIGHT_JOYCON -> RIGHT_LABELS[keyCode]
        LEFT_JOYCON -> LEFT_VERTICAL[keyCode] ?: LEFT_COMMON[keyCode]
        LEFT_JOYCON_SIDEWAYS -> LEFT_SIDEWAYS[keyCode] ?: LEFT_COMMON[keyCode]
    }

    private companion object {
        val PLAYSTATION_LABELS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to "✕",
            KeyEvent.KEYCODE_BUTTON_B to "○",
            KeyEvent.KEYCODE_BUTTON_X to "□",
            KeyEvent.KEYCODE_BUTTON_Y to "△",
            KeyEvent.KEYCODE_BUTTON_SELECT to "Share",
            KeyEvent.KEYCODE_BUTTON_START to "Options",
            KeyEvent.KEYCODE_BUTTON_MODE to "PS",
        )

        /** 系统按位置给键码，任天堂的 A/B、X/Y 印字与位置相反 */
        val SWITCH_PRO_LABELS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to "B",
            KeyEvent.KEYCODE_BUTTON_B to "A",
            KeyEvent.KEYCODE_BUTTON_X to "Y",
            KeyEvent.KEYCODE_BUTTON_Y to "X",
            KeyEvent.KEYCODE_BUTTON_L1 to "L",
            KeyEvent.KEYCODE_BUTTON_R1 to "R",
            KeyEvent.KEYCODE_BUTTON_L2 to "ZL",
            KeyEvent.KEYCODE_BUTTON_R2 to "ZR",
            KeyEvent.KEYCODE_BUTTON_SELECT to "－",
            KeyEvent.KEYCODE_BUTTON_START to "＋",
        )

        /** 单只右 Joy-Con 走通用按键表，只有 A/B 与印字相反 */
        val RIGHT_LABELS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to "B",
            KeyEvent.KEYCODE_BUTTON_B to "A",
            KeyEvent.KEYCODE_BUTTON_R1 to "R",
            KeyEvent.KEYCODE_BUTTON_R2 to "ZR",
            KeyEvent.KEYCODE_BUTTON_START to "＋",
            KeyEvent.KEYCODE_BUTTON_L1 to "",
            KeyEvent.KEYCODE_BUTTON_L2 to "",
            KeyEvent.KEYCODE_BUTTON_SELECT to "",
            KeyEvent.KEYCODE_BUTTON_THUMBL to "",
        )

        /** 竖握：四个键的位置与印的箭头一致 */
        val LEFT_VERTICAL = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to "▼",
            KeyEvent.KEYCODE_BUTTON_B to "▶",
            KeyEvent.KEYCODE_BUTTON_X to "▲",
            KeyEvent.KEYCODE_BUTTON_Y to "◀",
        )

        /** 横握：印着 ◀ 的键转到了最下面 */
        val LEFT_SIDEWAYS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to "◀",
            KeyEvent.KEYCODE_BUTTON_B to "▼",
            KeyEvent.KEYCODE_BUTTON_X to "▶",
            KeyEvent.KEYCODE_BUTTON_Y to "▲",
        )

        val LEFT_COMMON = mapOf(
            KeyEvent.KEYCODE_BUTTON_L1 to "L",
            KeyEvent.KEYCODE_BUTTON_L2 to "ZL",
            KeyEvent.KEYCODE_BUTTON_R1 to "截图",
            KeyEvent.KEYCODE_BUTTON_SELECT to "－",
            KeyEvent.KEYCODE_BUTTON_R2 to "",
            KeyEvent.KEYCODE_BUTTON_START to "",
            KeyEvent.KEYCODE_BUTTON_THUMBR to "",
            KeyEvent.KEYCODE_BUTTON_MODE to "",
        )
    }
}
