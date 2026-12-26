package com.shortvideocontrol

import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.config.CustomControlPointRecordDecoder
import com.shortvideocontrol.config.GestureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomControlPointRecordDecoderTest {

    @Test
    fun `explicit global wildcard and unknown page remain valid`() {
        val decoded = requireNotNull(
            CustomControlPointRecordDecoder.decode(
                id = "global",
                name = "Global action",
                appPackage = "*",
                pageLayoutName = PageLayout.UNKNOWN.name,
                gestureTypeName = GestureType.TAP.name,
                xRatio = 0.5f,
                yRatio = 0.5f,
                boundKeyCode = -1,
            )
        )

        assertEquals("*", decoded.appPackage)
        assertEquals(PageLayout.UNKNOWN, decoded.pageLayout)
        assertEquals(GestureType.TAP, decoded.gestureType)
        assertNull(decoded.boundKeyCode)
    }

    @Test
    fun `malformed records are dropped instead of broadening their scope`() {
        fun decode(
            appPackage: String? = "com.ss.android.ugc.aweme",
            pageLayoutName: String? = PageLayout.VERTICAL_VIDEO.name,
            gestureTypeName: String? = GestureType.TAP.name,
        ) = CustomControlPointRecordDecoder.decode(
            id = "point",
            name = "Point",
            appPackage = appPackage,
            pageLayoutName = pageLayoutName,
            gestureTypeName = gestureTypeName,
            xRatio = 0.5f,
            yRatio = 0.5f,
            boundKeyCode = 96,
        )

        assertNull(decode(appPackage = null))
        assertNull(decode(appPackage = "  "))
        assertNull(decode(pageLayoutName = "NEW_PAGE"))
        assertNull(decode(gestureTypeName = "DOUBLE_TAP"))
    }
}
