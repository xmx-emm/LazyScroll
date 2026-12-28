package com.shortvideocontrol

import com.shortvideocontrol.accessibility.ActiveWindowPolicy
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.PageState
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.config.ActionPositionRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveWindowPolicyTest {

    private val douyinPage = PageContext(
        app = VideoApp.DOUYIN,
        layout = PageLayout.VERTICAL_VIDEO,
        packageName = "com.ss.android.ugc.aweme",
    )
    private val douyinSharePage = douyinPage.copy(state = PageState.SHARE_PANEL)

    @Test
    fun `normal and compatibility overlay windows require the same video host`() {
        assertTrue(
            belongs(rootPackage = "COM.SS.ANDROID.UGC.AWEME:main", page = douyinPage)
        )
        assertTrue(
            belongs(
                rootPackage = "com.shortvideocontrol",
                foregroundPackage = "com.ss.android.ugc.aweme:overlay",
                lastVideoPackage = "com.ss.android.ugc.aweme",
                page = douyinPage,
            )
        )
        val litePage = douyinPage.copy(packageName = "com.ss.android.ugc.aweme.lite")
        assertTrue(
            belongs(rootPackage = "com.ss.android.ugc.aweme.lite", page = litePage)
        )
        assertFalse(belongs(rootPackage = "", page = douyinPage))
        assertFalse(belongs(rootPackage = "com.example.game", page = douyinPage))
        assertFalse(
            belongs(rootPackage = "com.ss.android.ugc.aweme.lite", page = douyinPage)
        )
        assertFalse(
            belongs(
                rootPackage = "com.shortvideocontrol",
                foregroundPackage = "tv.danmaku.bili",
                lastVideoPackage = "com.ss.android.ugc.aweme",
                page = douyinPage,
            )
        )
        assertFalse(
            belongs(
                rootPackage = "com.shortvideocontrol",
                foregroundPackage = "com.ss.android.ugc.aweme.lite",
                lastVideoPackage = "com.ss.android.ugc.aweme",
                page = douyinPage,
            )
        )
    }

    @Test
    fun `share windows require a matching remembered host and reject stale pages`() {
        assertTrue(
            belongs(
                rootPackage = "com.android.intentresolver",
                lastVideoPackage = "com.ss.android.ugc.aweme:share",
                page = douyinSharePage,
            )
        )
        assertTrue(
            belongs(
                rootPackage = "com.vendor.sharesheet:ui",
                lastVideoPackage = "com.ss.android.ugc.aweme",
                page = douyinSharePage,
            )
        )
        assertFalse(
            belongs(
                rootPackage = "com.android.intentresolver",
                lastVideoPackage = "com.ss.android.ugc.aweme",
                page = douyinPage,
            )
        )
        assertFalse(
            belongs(
                rootPackage = "com.android.intentresolver",
                lastVideoPackage = "com.ss.android.ugc.aweme.lite",
                page = douyinSharePage,
            )
        )
        assertFalse(
            belongs(
                rootPackage = "com.android.intentresolver",
                lastVideoPackage = "tv.danmaku.bili",
                page = douyinSharePage,
            )
        )
        assertFalse(
            belongs(
                rootPackage = "com.vendor.sharesheet",
                lastVideoPackage = "",
                page = douyinSharePage,
            )
        )
    }

    @Test
    fun `non-video roots always force a fresh input page scan`() {
        assertFalse(ActiveWindowPolicy.requiresFreshPageForInput(""))
        assertFalse(
            ActiveWindowPolicy.requiresFreshPageForInput("com.ss.android.ugc.aweme:player")
        )
        assertTrue(
            ActiveWindowPolicy.requiresFreshPageForInput("com.android.intentresolver")
        )
        assertTrue(
            ActiveWindowPolicy.requiresFreshPageForInput("com.vendor.sharesheet")
        )
        assertTrue(
            ActiveWindowPolicy.requiresFreshPageForInput("com.example.game")
        )
        assertTrue(
            ActiveWindowPolicy.requiresFreshPageForInput("com.google.android.youtube")
        )
        assertTrue(
            ActiveWindowPolicy.requiresFreshPageForInput("com.vendor.bilibili.release")
        )
    }

    @Test
    fun `focused compatibility overlay is read through to the video host`() {
        val own = "com.shortvideocontrol"
        assertEquals("tv.danmaku.bili", ActiveWindowPolicy.hostBehindOwnWindow(own, own, "tv.danmaku.bili"))
        // 其他应用持有焦点、没有记住视频 App、记住的不是受控 App 时都不能越过活动窗口去读
        assertNull(ActiveWindowPolicy.hostBehindOwnWindow("com.example.game", own, "tv.danmaku.bili"))
        assertNull(ActiveWindowPolicy.hostBehindOwnWindow("", own, "tv.danmaku.bili"))
        assertNull(ActiveWindowPolicy.hostBehindOwnWindow(own, own, ""))
        assertNull(ActiveWindowPolicy.hostBehindOwnWindow(own, own, "com.example.game"))
        assertFalse(ActiveWindowPolicy.requiresFreshPageForInput(own, own))
        assertTrue(ActiveWindowPolicy.requiresFreshPageForInput("com.example.game", own))
    }

    @Test
    fun `floating views over a video app are not treated as leaving it`() {
        val bili = "tv.danmaku.bili"
        assertTrue(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.widget", "android.widget.LinearLayout", bili))
        assertTrue(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.widget", "android.view.View", bili))
        assertFalse(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.widget", "com.miui.home.launcher.Launcher", bili))
        assertFalse(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.widget", "android.app.Dialog", bili))
        assertFalse(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.widget", "android.widget.FrameLayout", "com.example.game"))
        assertFalse(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.widget", "", bili))
    }

    @Test
    fun `volume panel and other system windows do not end the video session`() {
        val douyin = "com.ss.android.ugc.aweme"
        val volumeClass = "com.android.systemui.miui.volume.MiuiVolumeDialogImpl\$CustomDialog"
        assertTrue(ActiveWindowPolicy.isFloatingViewOverVideo("miui.systemui.plugin", volumeClass, douyin))
        assertTrue(ActiveWindowPolicy.isFloatingViewOverVideo("com.vendor.volume", "android.app.Dialog", douyin, false))
        assertFalse(ActiveWindowPolicy.isFloatingViewOverVideo("com.example.game", "android.app.Dialog", douyin, true))
        assertFalse(ActiveWindowPolicy.isFloatingViewOverVideo("miui.systemui.plugin", volumeClass, "com.example.game"))
    }

    @Test
    fun `host scoped state normalizes process suffixes and isolates complete packages`() {
        assertEquals(
            douyinPage.modeKey,
            douyinPage.copy(packageName = "COM.SS.ANDROID.UGC.AWEME:player").modeKey,
        )
        assertNotEquals(
            douyinPage.modeKey,
            douyinPage.copy(packageName = "com.ss.android.ugc.aweme.lite").modeKey,
        )

        val layout = PageLayout.VERTICAL_VIDEO
        assertEquals(
            ActionPositionRepository.storageKey("com.vendor.aweme", layout),
            ActionPositionRepository.storageKey("COM.VENDOR.AWEME:remote", layout),
        )
        assertNotEquals(
            ActionPositionRepository.storageKey("com.vendor.aweme", layout),
            ActionPositionRepository.storageKey("org.example.aweme", layout),
        )
    }

    @Test
    fun `only text fields of the controlled app ask for the keyboard`() {
        val bili = "tv.danmaku.bili"
        assertTrue(ActiveWindowPolicy.isTextFieldOfHost(bili, "android.widget.EditText", bili))
        assertFalse(ActiveWindowPolicy.isTextFieldOfHost(bili, "android.widget.TextView", bili))
        assertFalse(ActiveWindowPolicy.isTextFieldOfHost("com.example.chat", "android.widget.EditText", "com.example.chat"))
        assertFalse(ActiveWindowPolicy.isTextFieldOfHost(bili, "android.widget.EditText", "com.ss.android.ugc.aweme"))
    }

    private fun belongs(
        rootPackage: String,
        foregroundPackage: String = "",
        lastVideoPackage: String = "",
        page: PageContext,
    ): Boolean = ActiveWindowPolicy.belongsToActiveWindow(
        page = page,
        rootPackage = rootPackage,
        ownPackage = "com.shortvideocontrol",
        foregroundPackage = foregroundPackage,
        lastVideoPackage = lastVideoPackage,
    )
}
