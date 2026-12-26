package com.shortvideocontrol

import com.shortvideocontrol.accessibility.SharePanelScanner
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.xiaohongshu.XiaohongshuPageDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePanelScannerTest {

    @Test
    fun `recognizes Chinese share sheet titles`() {
        val titles = listOf("分享", "分享到微信", "分享至朋友圈", "分享给好友")

        titles.forEach { title ->
            assertTrue("应识别分享标题: $title", SharePanelScanner.isShareTitle(title))
        }
    }

    @Test
    fun `recognizes English share sheet titles ignoring whitespace and case`() {
        assertTrue(SharePanelScanner.isShareTitle(" Share "))
        assertTrue(SharePanelScanner.isShareTitle("Share To"))
        assertTrue(SharePanelScanner.isShareTitle("Share via"))
        assertTrue(SharePanelScanner.isShareTitle("shareto"))
    }

    @Test
    fun `does not treat ordinary share text as a panel title`() {
        val ordinaryLabels = listOf(
            "分享视频", "分享按钮", "分享后即可获得奖励", "朋友分享",
            "Share toolbar", "Share today",
        )

        ordinaryLabels.forEach { label ->
            assertFalse("不应识别普通文案: $label", SharePanelScanner.isShareTitle(label))
        }
    }

    @Test
    fun `dismiss labels do not match closed captions`() {
        assertTrue(SharePanelScanner.isDismissLabel("Close"))
        assertTrue(SharePanelScanner.isDismissLabel("关闭按钮"))
        assertTrue(SharePanelScanner.isDismissLabel("取消分享"))
        assertFalse(SharePanelScanner.isDismissLabel("Closed captions"))
        assertFalse(SharePanelScanner.isDismissLabel("关闭字幕"))
    }

    @Test
    fun `share sheet requires independent corroborating signals`() {
        assertFalse(SharePanelScanner.hasEnoughSignals(2, false, false))
        assertTrue(SharePanelScanner.hasEnoughSignals(3, false, false))
        assertTrue(SharePanelScanner.hasEnoughSignals(2, true, false))
        assertTrue(SharePanelScanner.hasEnoughSignals(2, false, true))
        assertTrue(SharePanelScanner.hasEnoughSignals(1, true, true))
    }

    @Test
    fun `resolver grid requires two targets and a static title or dismiss control`() {
        assertFalse(SharePanelScanner.hasEnoughResolverSignals(1, true, true))
        // A clickable ordinary Share action is not a static sheet title.
        assertFalse(SharePanelScanner.hasEnoughResolverSignals(2, false, false))
        assertTrue(SharePanelScanner.hasEnoughResolverSignals(2, true, false))
        assertTrue(SharePanelScanner.hasEnoughResolverSignals(2, false, true))
    }

    @Test
    fun `repeated card actions count as one semantic target`() {
        assertEquals(
            1,
            SharePanelScanner.effectiveKeywordTargetCount(
                clickableAnchorCount = 3,
                targetKinds = listOf("微信", "微信", "微信"),
            ),
        )
        assertEquals(
            3,
            SharePanelScanner.effectiveKeywordTargetCount(
                clickableAnchorCount = 3,
                targetKinds = listOf("微信", "朋友圈", "复制链接"),
            ),
        )
    }

    @Test
    fun `own activity events are distinguished from compatibility overlays`() {
        assertTrue(
            ShortVideoAccessibilityService.isOwnActivityClass(
                "com.shortvideocontrol.MainActivity"
            )
        )
        assertFalse(ShortVideoAccessibilityService.isOwnActivityClass("android.view.View"))
        assertFalse(
            ShortVideoAccessibilityService.isOwnActivityClass(
                "com.shortvideocontrol.accessibility.overlay.ModeIndicatorView"
            )
        )
    }

    @Test
    fun `normalizes whitespace and ASCII case`() {
        assertEquals("shareto微信", SharePanelScanner.normalize("  Share To  微信 "))
        assertEquals("分享到好友", SharePanelScanner.normalize("分 享 到 好 友"))
    }

    @Test
    fun `matches share target keywords without matching generic labels`() {
        assertTrue(SharePanelScanner.matchingTargetKeywords("微信").contains("微信"))
        assertTrue(SharePanelScanner.matchingTargetKeywords(" Copy  Link ").contains("copy link"))
        assertFalse(SharePanelScanner.matchingTargetKeywords("复制链接").contains("复制"))
        assertFalse(SharePanelScanner.matchingTargetKeywords("保存本地").contains("保存"))
        assertTrue(SharePanelScanner.matchingTargetKeywords("WhatsApp").contains("whatsapp"))
        assertTrue(SharePanelScanner.matchingTargetKeywords("朋友圈").contains("朋友圈"))
        assertTrue(SharePanelScanner.matchingTargetKeywords("分享视频").isEmpty())
        assertTrue(SharePanelScanner.matchingTargetKeywords("更多").isEmpty())
        assertTrue(SharePanelScanner.matchingTargetKeywords("举报").isEmpty())
        assertTrue(SharePanelScanner.matchingTargetKeywords("复制").isEmpty())
        assertTrue(SharePanelScanner.matchingTargetKeywords("Save offline").isEmpty())
        assertTrue(SharePanelScanner.matchingTargetKeywords("copyright").isEmpty())
        assertTrue(SharePanelScanner.matchingTargetKeywords("LINE").contains("line"))
    }

    @Test
    fun `recognizes known video app package ids`() {
        val expected = mapOf(
            "com.ss.android.ugc.aweme" to VideoApp.DOUYIN,
            "tv.danmaku.bili" to VideoApp.BILIBILI,
            "com.smile.gifmaker" to VideoApp.KUAISHOU,
            "com.xingin.xhs" to VideoApp.XIAOHONGSHU,
            "com.tencent.weishi" to VideoApp.WEISHI,
            "com.google.android.youtube" to VideoApp.YOUTUBE,
        )

        expected.forEach { (packageName, app) ->
            assertEquals(packageName, app, VideoApp.fromPackage(packageName))
            assertEquals("大小写应不影响识别: $packageName", app, VideoApp.fromPackage(packageName.uppercase()))
        }

        assertEquals(VideoApp.DOUYIN, VideoApp.fromPackage("com.ss.android.ugc.aweme.lite"))
        assertEquals(VideoApp.KUAISHOU, VideoApp.fromPackage("com.kuaishou.nebula"))
        assertEquals(VideoApp.BILIBILI, VideoApp.fromPackage("com.vendor.bilibili.release"))
        assertEquals(VideoApp.KUAISHOU, VideoApp.fromPackage("com.smile.gifmaker:push"))
        assertTrue(VideoApp.isControlPackage("com.ss.android.ugc.aweme:main"))
        assertTrue(VideoApp.isControlPackage("com.kuaishou.nebula"))
        assertFalse(VideoApp.isControlPackage("com.vendor.bilibili.release"))
    }

    @Test
    fun `recognized non-target apps never enter the control pipeline`() {
        assertFalse(VideoApp.WEISHI.supportsControl)
        assertFalse(VideoApp.YOUTUBE.supportsControl)
        assertFalse(PageContext(VideoApp.WEISHI, PageLayout.HOME_FEED, "com.tencent.weishi").isShortVideoApp)
        assertFalse(PageContext(VideoApp.YOUTUBE, PageLayout.HOME_FEED, "com.google.android.youtube").isShortVideoApp)
    }

    @Test
    fun `does not classify unrelated packages as supported apps`() {
        listOf(
            "com.example.camera",
            "com.android.systemui",
            "",
            "tv.danmaku.foo",
            "com.example.awemeplayer",
            "com.fake.bilibilihelper",
            "com.smile.gifmakerplus",
            "com.xingin.xhsclone",
        ).forEach {
            assertEquals("不应误识别: $it", VideoApp.UNKNOWN, VideoApp.fromPackage(it))
        }
    }

    @Test
    fun `xhs player hint wins over generic note container hint`() {
        assertTrue(XiaohongshuPageDetector.hasVideoHint(listOf("note_container", "video_player")))
        assertTrue(XiaohongshuPageDetector.hasVideoHint(listOf("player_view")))
        assertFalse(XiaohongshuPageDetector.hasVideoHint(listOf("note_detail", "music_player")))
        assertFalse(XiaohongshuPageDetector.hasVideoHint(listOf("note_detail", "audio_player")))
        assertFalse(XiaohongshuPageDetector.hasVideoHint(listOf("note_detail", "image_note")))
    }

    @Test
    fun `xhs generic note container is not a detail-page hint`() {
        assertFalse(XiaohongshuPageDetector.hasExplicitImageNoteHint(listOf("note_container")))
        assertTrue(XiaohongshuPageDetector.hasExplicitImageNoteHint(listOf("note_detail")))
        assertTrue(XiaohongshuPageDetector.hasExplicitImageNoteHint(listOf("image_note")))
    }
}
