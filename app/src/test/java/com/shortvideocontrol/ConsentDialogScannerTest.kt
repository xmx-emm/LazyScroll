package com.shortvideocontrol

import com.shortvideocontrol.accessibility.ConsentDialogScanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentDialogScannerTest {

    @Test
    fun `accepts common agree labels and rejects disagree`() {
        assertTrue(ConsentDialogScanner.isAgreeLabel("同意"))
        assertTrue(ConsentDialogScanner.isAgreeLabel(" 同意并继续 "))
        assertTrue(ConsentDialogScanner.isAgreeLabel("同意并使用"))
        assertFalse(ConsentDialogScanner.isAgreeLabel("不同意"))
        assertFalse(ConsentDialogScanner.isAgreeLabel("我再想想"))
        assertFalse(ConsentDialogScanner.isAgreeLabel("确定"))
    }

    @Test
    fun `accepts a wide centered agree button`() {
        assertTrue(
            ConsentDialogScanner.looksLikeAgreeButton(
                label = "同意并继续",
                left = 180,
                top = 1500,
                right = 900,
                bottom = 1640,
                screenLeft = 0,
                screenTop = 0,
                screenRight = 1080,
                screenBottom = 2248,
                clickable = true,
            ),
        )
    }

    @Test
    fun `rejects tiny or non-clickable agree-looking nodes`() {
        assertFalse(
            ConsentDialogScanner.looksLikeAgreeButton(
                label = "同意",
                left = 20,
                top = 40,
                right = 80,
                bottom = 70,
                screenLeft = 0,
                screenTop = 0,
                screenRight = 1080,
                screenBottom = 2248,
                clickable = true,
            ),
        )
        assertFalse(
            ConsentDialogScanner.looksLikeAgreeButton(
                label = "同意并继续",
                left = 180,
                top = 1500,
                right = 900,
                bottom = 1640,
                screenLeft = 0,
                screenTop = 0,
                screenRight = 1080,
                screenBottom = 2248,
                clickable = false,
            ),
        )
    }
}
