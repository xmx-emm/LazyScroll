package com.shortvideocontrol.config

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand

/**
 * 手柄品牌识别与推荐键位
 * 根据 vendorId 或设备名称识别品牌；Switch 系手柄物理 A/B、X/Y 位置与 Xbox 相反，提供交换预设
 */
enum class GamepadBrand(
    val displayName: String,
    val vendorIds: List<Int>,
    val namePatterns: List<String>,
) {
    XBOX("Xbox", listOf(0x045E), listOf("xbox", "microsoft")),
    PLAYSTATION("PlayStation", listOf(0x054C), listOf("playstation", "dualshock", "dualsense", "sony")),
    NINTENDO("Switch/JoyCon", listOf(0x057E), listOf("joy-con", "joycon", "nintendo", "pro controller")),
    EIGHT_BITDO("8BitDo", listOf(0x2DC8), listOf("8bitdo", "8bit")),
    BETOP("北通", listOf(0x20BC), listOf("betop", "北通")),
    FLYDIGI("飞智", listOf(0x2563), listOf("flydigi", "飞智", "apex", "direwolf")),
    GAMESIR("盖世小鸡", listOf(0x3537), listOf("gamesir")),
    GENERIC("通用手柄", emptyList(), emptyList());

    companion object {
        fun detect(vendorId: Int, productId: Int, deviceName: String): GamepadBrand {
            val nameLower = deviceName.lowercase()
            for (brand in entries) {
                if (brand == GENERIC) continue
                if (brand.vendorIds.contains(vendorId)) return brand
                if (brand.namePatterns.any { nameLower.contains(it) }) return brand
            }
            return GENERIC
        }

        /**
         * Switch 布局预设：在默认键位基础上交换 A/B 与 X/Y
         * （任天堂手柄的物理 A 在右侧，Android 上报为 BUTTON_B）
         */
        fun applySwitchLayout(defaults: Map<Int, GamepadCommand>): Map<Int, GamepadCommand> {
            val swap = mapOf(
                KeyEvent.KEYCODE_BUTTON_A to KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_B to KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BUTTON_X to KeyEvent.KEYCODE_BUTTON_Y,
                KeyEvent.KEYCODE_BUTTON_Y to KeyEvent.KEYCODE_BUTTON_X,
            )
            return defaults.mapKeys { (keyCode, _) -> swap[keyCode] ?: keyCode }
        }
    }
}
