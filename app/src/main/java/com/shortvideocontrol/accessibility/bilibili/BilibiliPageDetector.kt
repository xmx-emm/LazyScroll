package com.shortvideocontrol.accessibility.bilibili

import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageLayout

/**
 * Bilibili 智能页面识别器
 * 基于 UIX 分析结果，根据 resource-id、节点结构等特征识别当前页面类型
 * 用于后续活动元素导航（上下左右移动焦点）及页面专属操作
 */
object BilibiliPageDetector {

    /**
     * Bilibili 页面细分类型（便于后续扩展活动元素导航逻辑）
     */
    enum class BilibiliPageType(val displayName: String, val layout: PageLayout) {
        /** 竖版短视频 - 播放中 */
        VERTICAL_VIDEO_PLAYING("竖版视频·播放", PageLayout.VERTICAL_VIDEO),
        /** 竖版短视频 - 暂停 */
        VERTICAL_VIDEO_PAUSED("竖版视频·暂停", PageLayout.VERTICAL_VIDEO),
        /** 主页-推荐 */
        HOME_RECOMMEND("主页·推荐", PageLayout.WATERFALL_FEED),
        /** 主页-热门 */
        HOME_HOT("主页·热门", PageLayout.WATERFALL_FEED),
        /** 主页-直播 */
        HOME_LIVE("主页·直播", PageLayout.WATERFALL_FEED),
        /** 主页-追番 */
        HOME_ANIME("主页·追番", PageLayout.WATERFALL_FEED),
        /** 主页-影视 */
        HOME_MOVIE("主页·影视", PageLayout.WATERFALL_FEED),
        /** 横版视频详情 */
        HORIZONTAL_VIDEO("横版视频", PageLayout.HOME_FEED),
        /** 横版视频评论区 */
        HORIZONTAL_COMMENT("横版视频·评论", PageLayout.HOME_FEED),
        /** UP 主空间 */
        UP_SPACE("UP 主空间", PageLayout.WATERFALL_FEED),
        /** 未识别的 Bilibili 页面 */
        UNKNOWN("B站·未知", PageLayout.UNKNOWN)
    }

    data class BilibiliPageResult(val pageType: BilibiliPageType, val layout: PageLayout, val pageLabel: String)

    /**
     * 识别当前 Bilibili 页面
     * @param root 无障碍树根节点
     * @return 页面类型 + 布局 + 显示标签
     */
    fun detect(root: AccessibilityNodeInfo): BilibiliPageResult {
        val idSet = collectResourceIds(root)

        return when {
            // 1. 竖版视频：story_view_pager + video_controller
            idSet.contains("story_view_pager") && idSet.contains("video_controller") -> {
                val pageType = if (idSet.contains("story_ctrl_play")) {
                    BilibiliPageType.VERTICAL_VIDEO_PAUSED
                } else {
                    BilibiliPageType.VERTICAL_VIDEO_PLAYING
                }
                BilibiliPageResult(pageType, pageType.layout, pageType.displayName)
            }

            // 2. UP 主空间：space_live_avatar_view + fans_layout
            idSet.contains("space_live_avatar_view") && idSet.contains("fans_layout") -> {
                val pageType = BilibiliPageType.UP_SPACE
                BilibiliPageResult(pageType, pageType.layout, pageType.displayName)
            }

            // 3. 横版评论区：cmt3_recycler + comment_message
            idSet.contains("cmt3_recycler") && idSet.contains("comment_message") -> {
                val pageType = BilibiliPageType.HORIZONTAL_COMMENT
                BilibiliPageResult(pageType, pageType.layout, pageType.displayName)
            }

            // 4. 横版视频详情：author_layout + tabs(简介|评论)
            idSet.contains("author_layout") && idSet.contains("views") -> {
                val pageType = BilibiliPageType.HORIZONTAL_VIDEO
                BilibiliPageResult(pageType, pageType.layout, pageType.displayName)
            }

            // 5. 首页流：coordinatorLayout + tabs + pager
            idSet.contains("coordinatorLayout") && idSet.contains("tabs") && idSet.contains("pager") -> {
                val subtype = when {
                    idSet.contains("hot_entrance_compose") -> BilibiliPageType.HOME_HOT
                    hasLiveCardStructure(root) -> BilibiliPageType.HOME_LIVE
                    else -> {
                        val selectedTab = getSelectedTabText(root) ?: "推荐"
                        when (selectedTab) {
                            "热门" -> BilibiliPageType.HOME_HOT
                            "直播" -> BilibiliPageType.HOME_LIVE
                            "追番" -> BilibiliPageType.HOME_ANIME
                            "影视" -> BilibiliPageType.HOME_MOVIE
                            else -> BilibiliPageType.HOME_RECOMMEND
                        }
                    }
                }
                BilibiliPageResult(subtype, subtype.layout, subtype.displayName)
            }

            else -> {
                val pageType = BilibiliPageType.UNKNOWN
                BilibiliPageResult(pageType, PageLayout.UNKNOWN, pageType.displayName)
            }
        }
    }

    private fun collectResourceIds(root: AccessibilityNodeInfo): Set<String> {
        return NodeUtils.collectResourceIds(root)
    }

    private fun hasLiveCardStructure(root: AccessibilityNodeInfo): Boolean {
        var found = false
        fun scan(node: AccessibilityNodeInfo) {
            val id = node.viewIdResourceName
            if (id == null) {
                for (i in 0 until node.childCount) node.getChild(i)?.let { scan(it) }
                return
            }
            if (id.contains("watched_text") || id.contains("tvArea") || id.contains("tvTitle")) {
                found = true
                return
            }
            for (i in 0 until node.childCount) {
                if (found) return
                node.getChild(i)?.let { scan(it) }
            }
        }
        scan(root)
        return found
    }

    private fun getSelectedTabText(root: AccessibilityNodeInfo): String? {
        var result: String? = null
        fun scan(node: AccessibilityNodeInfo) {
            val id = node.viewIdResourceName ?: ""
            if (id.contains("tab_title")) {
                val text = node.text?.toString() ?: ""
                if (text.isNotEmpty()) {
                    val parent = node.parent ?: return
                    if (parent.isSelected) result = text
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { scan(it) }
            }
        }
        scan(root)
        return result
    }
}
