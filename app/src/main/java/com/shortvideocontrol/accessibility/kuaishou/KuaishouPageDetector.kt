package com.shortvideocontrol.accessibility.kuaishou

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.GridScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.RailScanner

/** 快手页面识别器。resource-id 只作辅助，结构信号优先。 */
object KuaishouPageDetector {

    enum class KuaishouPageType(val displayName: String, val layout: PageLayout) {
        VERTICAL_VIDEO("竖版视频", PageLayout.VERTICAL_VIDEO),
        DISCOVER_FEED("发现·双列", PageLayout.WATERFALL_FEED),
        FOLLOW_FEED("关注·推荐", PageLayout.HOME_FEED),
        LIVE("直播", PageLayout.VERTICAL_VIDEO),
        UNKNOWN("快手·未知", PageLayout.UNKNOWN),
    }

    data class KuaishouPageResult(
        val pageType: KuaishouPageType,
        val layout: PageLayout,
        val pageLabel: String,
    )

    private val verticalVideoIdHints = listOf("video_player", "player_view", "slide_play")
    private val gridIdHints = listOf("grid", "waterfall", "discover", "feed_card")
    private val bottomBarNames = listOf("首页", "精选", "发现", "消息", "我")

    fun detect(root: AccessibilityNodeInfo, screen: Rect): KuaishouPageResult {
        val ids = NodeUtils.collectResourceIds(root).map { it.lowercase() }
        val rail = if (screen.isEmpty) null else RailScanner.scan(root, screen)
        val hasPlayerId = ids.any { id -> verticalVideoIdHints.any { hint -> id.contains(hint) } }
        val hasInteractionId = ids.any { it.contains("like") || it.contains("comment") || it.contains("share") }

        if (hasPlayerId && hasLiveId(ids)) {
            return result(KuaishouPageType.LIVE)
        }
        // The rail is the strongest signal and works when ids are obfuscated.
        if (rail?.looksLikeVerticalVideo == true || (hasPlayerId && hasInteractionId)) {
            return result(KuaishouPageType.VERTICAL_VIDEO)
        }

        val grid = if (screen.isEmpty) false else GridScanner.scan(root, screen).isGrid
        if (grid || ids.any { id -> gridIdHints.any { hint -> id.contains(hint) } && !id.contains("live") }) {
            return result(KuaishouPageType.DISCOVER_FEED)
        }
        if (hasVerticalVideoStructure(root, screen)) {
            return result(KuaishouPageType.VERTICAL_VIDEO)
        }
        if (!screen.isEmpty && hasBottomBar(root, screen)) {
            return result(KuaishouPageType.FOLLOW_FEED)
        }
        return result(KuaishouPageType.UNKNOWN)
    }

    /** Compatibility overload for callers outside PageDetector. */
    fun detect(root: AccessibilityNodeInfo): KuaishouPageResult = detect(root, Rect())

    private fun result(type: KuaishouPageType) =
        KuaishouPageResult(type, type.layout, type.displayName)

    private fun hasLiveId(ids: List<String>): Boolean =
        ids.any { it.contains("live_room") || it.contains("live_player") || it == "live" }

    private fun hasVerticalVideoStructure(root: AccessibilityNodeInfo, screen: Rect): Boolean {
        val railLeft = if (screen.isEmpty) Int.MIN_VALUE else screen.left + (screen.width() * 0.66f).toInt()
        val keywords = listOf("喜欢", "评论", "分享", "关注")
        val hits = linkedSetOf<String>()
        NodeUtils.walk(root) { snap ->
            if (snap.depth > 12) return@walk false
            if (!screen.isEmpty && snap.bounds.centerX() < railLeft) return@walk true
            val label = snap.label.trim()
            keywords.firstOrNull { label.contains(it, true) }?.let { hits += it }
            hits.size < 3
        }
        return hits.size >= 2
    }

    private fun hasBottomBar(root: AccessibilityNodeInfo, screen: Rect): Boolean {
        val limit = screen.bottom - (screen.height() * 0.14f).toInt()
        val hits = linkedSetOf<String>()
        NodeUtils.walk(root) { snap ->
            if (snap.bounds.isEmpty || snap.bounds.top < limit) return@walk true
            val label = snap.label.trim()
            bottomBarNames.firstOrNull { label == it || label.startsWith(it) }?.let { hits += it }
            hits.size < 3
        }
        return hits.size >= 3
    }
}
