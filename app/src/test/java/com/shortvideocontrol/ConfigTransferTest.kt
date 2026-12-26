package com.shortvideocontrol

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.ConfigTransfer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigTransferTest {

    @Test
    fun `envelope rejects invalid json`() {
        assertNull(ConfigTransfer.parseEnvelope("not json"))
    }

    @Test
    fun `envelope rejects wrong format marker`() {
        val json = JSONObject()
            .put("format", "something-else")
            .put("version", ConfigTransfer.VERSION)
            .toString()
        assertNull(ConfigTransfer.parseEnvelope(json))
    }

    @Test
    fun `envelope rejects unknown version`() {
        val json = JSONObject()
            .put("format", ConfigTransfer.FORMAT)
            .put("version", 99)
            .toString()
        assertNull(ConfigTransfer.parseEnvelope(json))
    }

    @Test
    fun `envelope accepts current format and version`() {
        val json = JSONObject()
            .put("format", ConfigTransfer.FORMAT)
            .put("version", ConfigTransfer.VERSION)
            .toString()
        assertNotNull(ConfigTransfer.parseEnvelope(json))
    }

    @Test
    fun `key mapping parse keeps valid entries and drops invalid ones`() {
        val obj = JSONObject()
            .put(KeyEvent.KEYCODE_BUTTON_A.toString(), GamepadCommand.CONFIRM.name)
            .put(KeyEvent.KEYCODE_BUTTON_B.toString(), GamepadCommand.BACK.name)
            .put("not-a-number", GamepadCommand.LIKE.name)
            .put("-5", GamepadCommand.LIKE.name)
            .put(KeyEvent.KEYCODE_BUTTON_X.toString(), "UNKNOWN_COMMAND")

        val parsed = ConfigTransfer.parseKeyMappings(obj)

        assertEquals(2, parsed.size)
        assertEquals(GamepadCommand.CONFIRM, parsed[KeyEvent.KEYCODE_BUTTON_A])
        assertEquals(GamepadCommand.BACK, parsed[KeyEvent.KEYCODE_BUTTON_B])
    }
}
