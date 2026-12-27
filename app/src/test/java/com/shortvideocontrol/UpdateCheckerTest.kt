package com.shortvideocontrol

import com.shortvideocontrol.util.UpdateChecker
import com.shortvideocontrol.util.UpdateChecker.Result
import com.shortvideocontrol.util.UpdateChecker.Source
import com.shortvideocontrol.util.UpdateChecker.UpdateInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    private val prefix = Source.GITHUB.downloadPrefix

    private fun info(code: Int, source: Source) =
        UpdateInfo(code, "v$code", "${source.downloadPrefix}download/v$code/a.apk", "")

    @Test
    fun `valid manifest parses`() {
        val info = UpdateChecker.parseManifest(
            """{"versionCode": 5, "versionName": "2.0.1", "url": "${prefix}download/v2.0.1/a.apk", "notes": "修复若干问题"}""",
            prefix,
        )
        assertEquals(5, info?.versionCode)
        assertEquals("2.0.1", info?.versionName)
        assertEquals("${prefix}download/v2.0.1/a.apk", info?.url)
        assertEquals("修复若干问题", info?.notes)
    }

    @Test
    fun `download url outside the source repository is rejected`() {
        listOf(
            "http://github.com/xmx-emm/LazyScroll/releases/a.apk",
            "https://example.com/a.apk",
            "https://github.com/someone/LazyScroll/releases/a.apk",
            "${Source.GITEE.downloadPrefix}a.apk",
        ).forEach { url ->
            assertNull(
                url,
                UpdateChecker.parseManifest("""{"versionCode": 5, "versionName": "2.1", "url": "$url"}""", prefix),
            )
        }
    }

    @Test
    fun `manifest with missing fields is rejected`() {
        assertNull(UpdateChecker.parseManifest("""{"versionName": "2.1"}""", prefix))
        assertNull(UpdateChecker.parseManifest("""{"versionCode": 0, "versionName": "2.1", "url": "${prefix}a"}""", prefix))
        assertNull(UpdateChecker.parseManifest("not json", prefix))
    }

    @Test
    fun `both sources with the new version offer both downloads`() {
        val result = UpdateChecker.resolve(Source.entries.associateWith { info(6, it) }, 5) as Result.Available
        assertEquals(Source.entries.toSet(), result.urls.keys)
    }

    @Test
    fun `lagging mirror is not offered`() {
        val result = UpdateChecker.resolve(
            mapOf(Source.GITHUB to info(6, Source.GITHUB), Source.GITEE to info(5, Source.GITEE)), 4,
        ) as Result.Available
        assertEquals(6, result.info.versionCode)
        assertEquals(setOf(Source.GITHUB), result.urls.keys)
    }

    @Test
    fun `one reachable source is enough and none means failure`() {
        assertTrue(UpdateChecker.resolve(mapOf(Source.GITEE to info(6, Source.GITEE)), 5) is Result.Available)
        assertEquals(Result.UpToDate, UpdateChecker.resolve(mapOf(Source.GITEE to info(5, Source.GITEE)), 5))
        assertEquals(Result.Failed, UpdateChecker.resolve(emptyMap(), 5))
    }

    @Test
    fun `auto check runs at most once a day and respects the switch`() {
        val day = UpdateChecker.AUTO_CHECK_INTERVAL_MS
        assertTrue(UpdateChecker.isAutoCheckDue(true, 0, day * 100))
        assertFalse(UpdateChecker.isAutoCheckDue(true, day, day * 2 - 1))
        assertTrue(UpdateChecker.isAutoCheckDue(true, day, day * 2))
        assertTrue(UpdateChecker.isAutoCheckDue(true, day * 5, day))
        assertFalse(UpdateChecker.isAutoCheckDue(false, 0, day * 100))
    }
}
