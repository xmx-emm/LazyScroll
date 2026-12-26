package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 首次启动/更新后的隐私同意弹窗。弹窗常常成为无障碍根窗口，
 * 右栏和底栏都看不见，会被误判成未知页。
 */
object ConsentDialogScanner {

    const val TAG = "consent_dialog"

    internal val agreeLabels = setOf("同意", "同意并继续", "同意并使用")

    fun isAgreeLabel(text: String): Boolean {
        val label = text.trim()
        if (label.startsWith("不同意")) return false
        return label in agreeLabels
    }

    fun looksLikeAgreeButton(
        label: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenLeft: Int,
        screenTop: Int,
        screenRight: Int,
        screenBottom: Int,
        clickable: Boolean,
    ): Boolean {
        if (!clickable) return false
        if (!isAgreeLabel(label)) return false
        val width = right - left
        val height = bottom - top
        val screenWidth = (screenRight - screenLeft).coerceAtLeast(1)
        val screenHeight = (screenBottom - screenTop).coerceAtLeast(1)
        if (width <= 0 || height <= 0) return false
        if (width < screenWidth * 0.22f) return false
        if (height < screenHeight * 0.03f) return false
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2
        return cx in (screenLeft + (screenWidth * 0.18f).toInt())..(screenRight - (screenWidth * 0.18f).toInt()) &&
            cy in (screenTop + (screenHeight * 0.38f).toInt())..(screenBottom - (screenHeight * 0.06f).toInt())
    }

    fun looksLikeAgreeButton(
        label: String,
        bounds: Rect,
        screen: Rect,
        clickable: Boolean,
    ): Boolean = looksLikeAgreeButton(
        label,
        bounds.left,
        bounds.top,
        bounds.right,
        bounds.bottom,
        screen.left,
        screen.top,
        screen.right,
        screen.bottom,
        clickable,
    )

    /** 返回同意按钮的屏幕区域；没有弹窗则 null。 */
    fun detect(root: AccessibilityNodeInfo, screen: Rect): Rect? {
        if (screen.isEmpty) return null
        var best: Rect? = null
        var bestArea = 0
        NodeUtils.walk(root) { snap ->
            if (looksLikeAgreeButton(snap.label, snap.bounds, screen, snap.clickable)) {
                val area = snap.bounds.width() * snap.bounds.height()
                if (area > bestArea) {
                    bestArea = area
                    best = Rect(snap.bounds)
                }
            }
            true
        }
        return best
    }
}
