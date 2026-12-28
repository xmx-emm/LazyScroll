package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.nav.ShareNavigator
import com.shortvideocontrol.config.KeyMappingRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareNavigatorTest {

    @Test
    fun `only real send buttons count as send`() {
        listOf("发送", "私信发送", "分别发送", "发送(2)", "发送，按钮", "建群并发送").forEach {
            assertTrue(it, ShareNavigator.isSendLabel(it))
        }
        listOf("私信", "建群分享", "发送失败", "已发送", "分享链接", "").forEach {
            assertFalse(it, ShareNavigator.isSendLabel(it))
        }
    }

    @Test
    fun `coin key is added to older mappings only when R3 is free`() {
        val old = mapOf(KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM)
        assertEquals(GamepadCommand.COIN, KeyMappingRepository.withCoinKey(old)[KeyEvent.KEYCODE_BUTTON_THUMBR])
        val custom = old + (KeyEvent.KEYCODE_BUTTON_THUMBR to GamepadCommand.LIKE)
        assertEquals(custom, KeyMappingRepository.withCoinKey(custom))
    }
}
