package com.shortvideocontrol

import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.config.CustomControlPoint
import com.shortvideocontrol.config.CustomControlPointSelector
import com.shortvideocontrol.config.GestureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomControlPointSelectorTest {

    @Test
    fun `exact app and page scopes override broader rules`() {
        val points = listOf(
            point("global-any", "*", PageLayout.UNKNOWN),
            point("global-page", "*", PageLayout.VERTICAL_VIDEO),
            point("app-any", "com.ss.android.ugc.aweme", PageLayout.UNKNOWN),
            point("app-page", "com.ss.android.ugc.aweme", PageLayout.VERTICAL_VIDEO),
        )

        val selected = CustomControlPointSelector.selectByKeyCode(
            points,
            keyCode = 96,
            appPackage = "com.ss.android.ugc.aweme",
            layout = PageLayout.VERTICAL_VIDEO,
        )

        assertEquals("app-page", selected?.id)
        assertEquals(
            "app-any",
            CustomControlPointSelector.selectByKeyCode(
                points.dropLast(1),
                keyCode = 96,
                appPackage = "com.ss.android.ugc.aweme",
                layout = PageLayout.VERTICAL_VIDEO,
            )?.id,
        )
    }

    @Test
    fun `equal scopes prefer newest while package matching stays exact`() {
        val older = point("older", "com.ss.android.ugc.aweme", PageLayout.VERTICAL_VIDEO)
        val newer = point("newer", "COM.SS.ANDROID.UGC.AWEME", PageLayout.VERTICAL_VIDEO)

        assertEquals("*", CustomControlPointSelector.normalizeAppPackage("  "))
        assertEquals(
            "newer",
            CustomControlPointSelector.selectByKeyCode(
                listOf(older, newer),
                keyCode = 96,
                appPackage = "com.ss.android.ugc.aweme:push",
                layout = PageLayout.VERTICAL_VIDEO,
            )?.id,
        )
        assertNull(
            CustomControlPointSelector.selectByKeyCode(
                listOf(older),
                keyCode = 96,
                appPackage = "com.ss.android.ugc.awemeplayer",
                layout = PageLayout.VERTICAL_VIDEO,
            )
        )
    }

    private fun point(id: String, app: String, layout: PageLayout) = CustomControlPoint(
        id = id,
        name = id,
        appPackage = app,
        pageLayout = layout,
        gestureType = GestureType.TAP,
        xRatio = 0.5f,
        yRatio = 0.5f,
        boundKeyCode = 96,
    )
}
