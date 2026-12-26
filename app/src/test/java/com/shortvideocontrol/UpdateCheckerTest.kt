package com.shortvideocontrol

import com.shortvideocontrol.util.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `valid manifest parses`() {
        val info = UpdateChecker.parseManifest(
            """{"versionCode": 5, "versionName": "2.1", "url": "https://example.com/app.apk", "notes": "修复若干问题"}"""
        )
        assertEquals(5, info?.versionCode)
        assertEquals("2.1", info?.versionName)
        assertEquals("https://example.com/app.apk", info?.url)
        assertEquals("修复若干问题", info?.notes)
    }

    @Test
    fun `manifest without https url is rejected`() {
        assertNull(
            UpdateChecker.parseManifest(
                """{"versionCode": 5, "versionName": "2.1", "url": "http://example.com/app.apk"}"""
            )
        )
    }

    @Test
    fun `manifest with missing fields is rejected`() {
        assertNull(UpdateChecker.parseManifest("""{"versionName": "2.1"}"""))
        assertNull(UpdateChecker.parseManifest("""{"versionCode": 0, "versionName": "2.1", "url": "https://x"}"""))
        assertNull(UpdateChecker.parseManifest("not json"))
    }
}
