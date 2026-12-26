package com.shortvideocontrol.accessibility.douyin

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.GridScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.RailScanner

/**
 * 抖音页面识别器
 * 抖音 resource-id 高度混淆且随版本变化，因此以内容特征（右栏按钮、双列卡片、tab 文本）为主
 */
object DouyinPageDetector {

    data class DouyinPageResult(val layout: PageLayout, val pageLabel: String)

    private val topTabNames = listOf("关注", "朋友", "推荐", "同城", "热点", "经验", "商城", "团购", "直播")

    fun detect(root: AccessibilityNodeInfo, screen: Rect): DouyinPageResult {
        // 1. 右侧操作栏 → 竖屏视频页
        val rail = RailScanner.scan(root, screen)
        if (rail.looksLikeVerticalVideo) {
            val tab = findSelectedTopTab(root, screen)
            return DouyinPageResult(
                PageLayout.VERTICAL_VIDEO,
                if (tab != null) "竖屏视频·$tab" else "竖屏视频",
            )
        }

        // 2. 双列卡片 → 瀑布流（首页双列/同城/搜索结果/个人主页作品）
        val grid = GridScanner.scan(root, screen)
        if (grid.isGrid) {
            val tab = findSelectedTopTab(root, screen)
            return DouyinPageResult(
                PageLayout.WATERFALL_FEED,
                if (tab != null) "双列·$tab" else "双列瀑布流",
            )
        }

        // 3. 主框架内的其他页面（消息/我等）
        if (hasBottomBar(root, screen)) {
            return DouyinPageResult(PageLayout.HOME_FEED, "抖音·页面")
        }
        return DouyinPageResult(PageLayout.UNKNOWN, "抖音·未知")
    }

    private fun findSelectedTopTab(root: AccessibilityNodeInfo, screen: Rect): String? {
        var result: String? = null
        val topLimit = screen.top + (screen.height() * 0.14f).toInt()
        NodeUtils.walk(root) { snap ->
            if (result != null) return@walk false
            if (snap.bounds.isEmpty || snap.bounds.bottom > topLimit) return@walk true
            val text = snap.text.trim()
            if (text in topTabNames && (snap.node.isSelected || snap.desc.contains("已选中"))) {
                result = text
            }
            true
        }
        return result
    }

    private fun hasBottomBar(root: AccessibilityNodeInfo, screen: Rect): Boolean {
        val barNames = listOf("首页", "朋友", "消息", "我", "赚钱")
        var count = 0
        val bottomLimit = screen.bottom - (screen.height() * 0.12f).toInt()
        NodeUtils.walk(root) { snap ->
            if (count >= 3) return@walk false
            if (!snap.bounds.isEmpty && snap.bounds.top >= bottomLimit) {
                val label = snap.label.trim()
                if (barNames.any { label == it || label.startsWith(it) }) count++
            }
            true
        }
        return count >= 3
    }
}
