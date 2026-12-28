package com.shortvideocontrol

import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.PageState
import com.shortvideocontrol.accessibility.VideoApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PageContextTest {

    private val video = PageContext(VideoApp.XIAOHONGSHU, PageLayout.VERTICAL_VIDEO, "com.xingin.xhs")

    @Test
    fun `comment selection survives the page underneath being classified differently`() {
        val panel = video.copy(state = PageState.COMMENT_PANEL)
        assertEquals(panel.modeKey, panel.copy(layout = PageLayout.HOME_FEED).modeKey)
        assertEquals(panel.modeKey, panel.copy(tag = PageDetector.TAG_PARTIAL_RAIL).modeKey)
    }

    @Test
    fun `opening a panel or changing page still changes the mode`() {
        assertNotEquals(video.modeKey, video.copy(state = PageState.COMMENT_PANEL).modeKey)
        assertNotEquals(
            video.copy(state = PageState.COMMENT_PANEL).modeKey,
            video.copy(state = PageState.SHARE_PANEL).modeKey,
        )
        assertNotEquals(video.modeKey, video.copy(layout = PageLayout.HOME_FEED).modeKey)
    }
}
