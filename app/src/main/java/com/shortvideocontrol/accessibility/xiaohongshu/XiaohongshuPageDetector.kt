package com.shortvideocontrol.accessibility.xiaohongshu

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.GridScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.RailScanner

/** 小红书页面识别器。图文笔记和视频笔记使用不同的导航语义。 */
object XiaohongshuPageDetector {

    enum class XhsPageType(val displayName: String, val layout: PageLayout) {
        VIDEO_PLAYING("视频笔记", PageLayout.VERTICAL_VIDEO),
        EXPLORE_FEED("发现·双列", PageLayout.WATERFALL_FEED),
        FOLLOW_FEED("关注", PageLayout.HOME_FEED),
        NOTE_DETAIL("图文笔记", PageLayout.HOME_FEED),
        UNKNOWN("小红书·未知", PageLayout.UNKNOWN),
    }

    data class XhsPageResult(
        val pageType: XhsPageType,
        val layout: PageLayout,
        val pageLabel: String,
    )

    private val bottomBarNames = listOf("首页", "发现", "关注", "消息", "我")
    private val interactionKeywords = listOf("点赞", "喜欢", "收藏", "评论", "分享")

    fun detect(root: AccessibilityNodeInfo, screen: Rect): XhsPageResult {
        val ids = NodeUtils.collectResourceIds(root).map { it.lowercase() }

        // A note detail page often exposes the same interaction bar as video.
        // Require a note/content or image signal before selecting this mode.
        if (looksLikeImageNote(root, screen, ids)) {
            return result(XhsPageType.NOTE_DETAIL)
        }

        val rail = if (screen.isEmpty) null else RailScanner.scan(root, screen)
        val hasPlayerId = hasVideoHint(ids)
        val interactionBar = hasInteractionBar(root, screen)
        if (rail?.looksLikeVerticalVideo == true || (hasPlayerId && interactionBar)) {
            return result(XhsPageType.VIDEO_PLAYING)
        }

        val grid = if (screen.isEmpty) false else GridScanner.scan(root, screen).isGrid
        val hasGridId = ids.any { id ->
            id.contains("waterfall") || id.contains("explore") || id.contains("home_feed") || id.contains("feed_card")
        }
        if (grid || hasGridId) return result(XhsPageType.EXPLORE_FEED)

        if (interactionBar) {
            return result(XhsPageType.VIDEO_PLAYING)
        }
        if (!screen.isEmpty && hasBottomBar(root, screen)) {
            return result(XhsPageType.FOLLOW_FEED)
        }
        return result(XhsPageType.UNKNOWN)
    }

    /** Compatibility overload for callers outside PageDetector. */
    fun detect(root: AccessibilityNodeInfo): XhsPageResult = detect(root, Rect())

    private fun result(type: XhsPageType) = XhsPageResult(type, type.layout, type.displayName)

    private fun looksLikeImageNote(
        root: AccessibilityNodeInfo,
        screen: Rect,
        ids: List<String>,
    ): Boolean {
        val idHint = hasExplicitImageNoteHint(ids)
        // Some XHS video details retain a generic note container id. Let the
        // explicit player signal win so those pages stay in video mode.
        val hasVideoHint = hasVideoHint(ids)
        if (idHint && !hasVideoHint) return true

        var hasNoteText = false
        var hasImageNode = false
        NodeUtils.walk(root) { snap ->
            if (snap.depth > 14) return@walk false
            val label = snap.label.trim()
            if (label == "笔记" || label.contains("图文笔记")) hasNoteText = true
            val id = snap.viewId.lowercase()
            val cls = snap.className.lowercase()
            if (id.contains("image") || id.contains("photo") || cls.contains("imageview")) {
                if (screen.isEmpty || snap.bounds.width() >= screen.width() * 0.45f) hasImageNode = true
            }
            !(hasNoteText && hasImageNode)
        }
        return hasNoteText && hasImageNode && !hasVideoHint
    }

    internal fun hasVideoHint(ids: Collection<String>): Boolean = ids.any { rawId ->
        val id = rawId.lowercase()
        val nonVideoPlayer = id.contains("music_player") || id.contains("musicplayer") ||
                id.contains("audio_player") || id.contains("audioplayer")
        !nonVideoPlayer && (id.contains("video_player") || id.contains("player"))
    }

    internal fun hasExplicitImageNoteHint(ids: Collection<String>): Boolean =
        ids.any {
            it.contains("note_detail") || it.contains("note_content") ||
                    it.contains("image_note")
        }

    private fun hasInteractionBar(root: AccessibilityNodeInfo, screen: Rect): Boolean {
        val railLeft = if (screen.isEmpty) Int.MIN_VALUE else screen.left + (screen.width() * 0.66f).toInt()
        val hits = linkedSetOf<String>()
        NodeUtils.walk(root) { snap ->
            if (snap.depth > 12) return@walk false
            if (!screen.isEmpty && snap.bounds.centerX() < railLeft) return@walk true
            interactionKeywords.firstOrNull { snap.label.contains(it, true) }?.let { hits += it }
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
