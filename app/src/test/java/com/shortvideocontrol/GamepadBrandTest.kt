package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.config.GamepadBrand
import org.junit.Assert.assertEquals
import org.junit.Test

class GamepadBrandTest {

    @Test
    fun `recognizes the mainland Bilibili package`() {
        assertEquals(VideoApp.BILIBILI, VideoApp.fromPackage("tv.danmaku.bili"))
    }

    // ---------------- 品牌识别 ----------------

    @Test
    fun `detect by vendorId - Xbox`() {
        assertEquals(GamepadBrand.XBOX, GamepadBrand.detect(0x045E, 0x0B12, "Wireless Controller"))
    }

    @Test
    fun `detect by vendorId - Nintendo`() {
        assertEquals(GamepadBrand.NINTENDO, GamepadBrand.detect(0x057E, 0x2009, "Pro Controller"))
    }

    @Test
    fun `detect by vendorId - 8BitDo`() {
        assertEquals(GamepadBrand.EIGHT_BITDO, GamepadBrand.detect(0x2DC8, 0x6012, "SN30 Pro"))
    }

    @Test
    fun `detect by name pattern - JoyCon left`() {
        assertEquals(GamepadBrand.NINTENDO, GamepadBrand.detect(0, 0, "Joy-Con (L)"))
    }

    @Test
    fun `detect unknown vendor falls back to GENERIC`() {
        // ShanWan 等杂牌手柄通常无已知 vendorId 与名称模式
        assertEquals(GamepadBrand.GENERIC, GamepadBrand.detect(0x1234, 0x5678, "ShanWan Android Gamepad"))
    }

    // ---------------- Switch 布局交换 ----------------

    @Test
    fun `applySwitchLayout swaps AB and XY`() {
        val defaults = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM,
            KeyEvent.KEYCODE_BUTTON_B to GamepadCommand.BACK,
            KeyEvent.KEYCODE_BUTTON_X to GamepadCommand.LIKE,
            KeyEvent.KEYCODE_BUTTON_Y to GamepadCommand.OPEN_COMMENTS,
            KeyEvent.KEYCODE_BUTTON_R1 to GamepadCommand.COLLECT,
            KeyEvent.KEYCODE_DPAD_UP to GamepadCommand.NAV_UP,
        )

        val swapped = GamepadBrand.applySwitchLayout(defaults)

        // 物理位置不变：任天堂手柄物理 A（右侧）上报 BUTTON_B
        assertEquals(GamepadCommand.CONFIRM, swapped[KeyEvent.KEYCODE_BUTTON_B])
        assertEquals(GamepadCommand.BACK, swapped[KeyEvent.KEYCODE_BUTTON_A])
        assertEquals(GamepadCommand.LIKE, swapped[KeyEvent.KEYCODE_BUTTON_Y])
        assertEquals(GamepadCommand.OPEN_COMMENTS, swapped[KeyEvent.KEYCODE_BUTTON_X])
    }

    @Test
    fun `applySwitchLayout keeps other keys unchanged`() {
        val defaults = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM,
            KeyEvent.KEYCODE_BUTTON_R1 to GamepadCommand.COLLECT,
            KeyEvent.KEYCODE_DPAD_UP to GamepadCommand.NAV_UP,
            KeyEvent.KEYCODE_BUTTON_START to GamepadCommand.PLAY_PAUSE,
        )

        val swapped = GamepadBrand.applySwitchLayout(defaults)

        assertEquals(GamepadCommand.COLLECT, swapped[KeyEvent.KEYCODE_BUTTON_R1])
        assertEquals(GamepadCommand.NAV_UP, swapped[KeyEvent.KEYCODE_DPAD_UP])
        assertEquals(GamepadCommand.PLAY_PAUSE, swapped[KeyEvent.KEYCODE_BUTTON_START])
        assertEquals(defaults.size, swapped.size)
    }
}
