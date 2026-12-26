package com.shortvideocontrol

import com.shortvideocontrol.util.AccessibilityServiceStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityServiceStatusTest {

    private val pkg = "com.shortvideocontrol"
    private val cls = AccessibilityServiceStatus.SERVICE_CLASS

    @Test
    fun `recognizes full flattened component among other services`() {
        val setting = "com.google.android.marvin.talkback/.TalkBackService:" +
            "$pkg/$cls"
        assertTrue(AccessibilityServiceStatus.enabledInSecureSetting(setting, pkg, cls))
    }

    @Test
    fun `recognizes relative class name used by some OEM settings writers`() {
        assertTrue(
            AccessibilityServiceStatus.enabledInSecureSetting(
                "$pkg/.accessibility.ShortVideoAccessibilityService",
                pkg,
                cls,
            ),
        )
    }

    @Test
    fun `rejects empty null and unrelated services`() {
        assertFalse(AccessibilityServiceStatus.enabledInSecureSetting(null, pkg, cls))
        assertFalse(AccessibilityServiceStatus.enabledInSecureSetting("", pkg, cls))
        assertFalse(AccessibilityServiceStatus.enabledInSecureSetting(":", pkg, cls))
        assertFalse(
            AccessibilityServiceStatus.enabledInSecureSetting(
                "com.google.android.marvin.talkback/.TalkBackService",
                pkg,
                cls,
            ),
        )
    }

    @Test
    fun `rejects same package with a different service class`() {
        assertFalse(
            AccessibilityServiceStatus.matchesFlattenedComponent(
                "$pkg/.MainActivity",
                pkg,
                cls,
            ),
        )
    }
}
