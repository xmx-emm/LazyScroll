package com.shortvideocontrol

import com.shortvideocontrol.accessibility.RailScanner
import com.shortvideocontrol.accessibility.RailScanner.RailButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RailScannerTest {

    @Test
    fun `recognizes unlabeled Bilibili story buttons by id`() {
        assertEquals(RailButton.LIKE, RailScanner.storyButtonForId("like_layout"))
        assertEquals(RailButton.COMMENT, RailScanner.storyButtonForId("comment_layout"))
        assertEquals(RailButton.COLLECT, RailScanner.storyButtonForId("favorite_layout"))
        assertEquals(RailButton.SHARE, RailScanner.storyButtonForId("share_layout"))
    }

    @Test
    fun `ignores coin follow and non-clickable children`() {
        listOf("coin_layout", "follow", "like_icon", "comment_text", "").forEach {
            assertNull(it, RailScanner.storyButtonForId(it))
        }
    }
}
