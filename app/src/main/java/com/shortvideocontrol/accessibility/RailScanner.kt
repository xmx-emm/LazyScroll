package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot
import com.shortvideocontrol.accessibility.overlay.ControllerGuide

/**
 * 竖屏视频右侧操作栏扫描
 * 识别点赞/评论/收藏/分享/关注按钮（抖音、快手、B站竖屏、小红书视频页通用）
 */
object RailScanner {

    data class RailButtons(
        val like: NodeSnapshot? = null,
        val comment: NodeSnapshot? = null,
        val collect: NodeSnapshot? = null,
        val share: NodeSnapshot? = null,
        val follow: NodeSnapshot? = null,
        val coin: NodeSnapshot? = null,
    ) {
        val foundCount: Int
            get() = listOfNotNull(like, comment, collect, share).size

        /** 至少找到两个右栏按钮时，认为处于竖屏视频页 */
        val looksLikeVerticalVideo: Boolean get() = foundCount >= 2
    }

    private val likeKeywords = listOf("点赞", "未点赞", "已点赞", "喜欢", "like")
    private val commentKeywords = listOf("评论", "comment", "聊聊", "弹幕")
    private val collectKeywords = listOf("收藏", "collect", "bookmark")
    private val shareKeywords = listOf("分享", "转发", "share")

    /**
     * 只认明确的「未关注」文案。已关注、互相关注等状态点下去会取消关注或弹出菜单，
     * 「你的关注」这类说明文字也不是按钮，都必须排除。
     */
    internal fun isFollowLabel(label: String): Boolean {
        val value = label.replace(FOLLOW_NOISE, "").lowercase()
        return value == "关注" || value == "回关" || value == "follow" || value.startsWith("关注@")
    }

    private fun isFollowButton(snap: NodeSnapshot): Boolean =
        isFollowLabel(snap.text) ||
            (isFollowLabel(snap.desc) && !isEmptiedButton(snap.className, snap.text, snap.node.childCount))

    /**
     * 抖音关注后按钮仍在原处、描述仍是「关注」，只是里面的「+」图标没了。
     * 这时再点可能取消关注，按没有关注按钮处理。
     */
    internal fun isEmptiedButton(className: String, text: String, childCount: Int): Boolean =
        className == "android.widget.Button" && text.isEmpty() && childCount == 0

    /** 「6.5万人点赞」「99 人收藏」是说明文字，点下去会打开评论等别的内容 */
    internal fun isSocialProof(label: String): Boolean = SOCIAL_PROOF.containsMatchIn(label)

    private val SOCIAL_PROOF = Regex("人.{0,3}(点赞|喜欢|评论|收藏|分享|转发)")

    private fun buttonForLabel(snap: NodeSnapshot): RailButton? = when {
        isSocialProof(snap.label) -> null
        NodeUtils.matchesAny(snap, likeKeywords) -> RailButton.LIKE
        NodeUtils.matchesAny(snap, commentKeywords) -> RailButton.COMMENT
        NodeUtils.matchesAny(snap, collectKeywords) -> RailButton.COLLECT
        NodeUtils.matchesAny(snap, shareKeywords) -> RailButton.SHARE
        else -> null
    }

    private val FOLLOW_NOISE = Regex("[\\s+＋]|[，,]?\\s*按钮$")

    /** B站竖屏视频的翻页容器，右栏按钮都在它里面 */
    private const val STORY_PAGER_ID = "story_view_pager"

    internal enum class RailButton { LIKE, COMMENT, COIN, COLLECT, SHARE }

    /**
     * B站竖屏视频的按钮没有任何文案，只能按 resource-id 认。
     * 关注按钮（follow）看不出是否已关注，误点会弹出取消关注，因此不在此列。
     */
    internal fun storyButtonForId(viewId: String): RailButton? = when (viewId) {
        "like_layout" -> RailButton.LIKE
        "comment_layout" -> RailButton.COMMENT
        "coin_layout" -> RailButton.COIN
        "favorite_layout" -> RailButton.COLLECT
        "share_layout" -> RailButton.SHARE
        else -> null
    }

    /** 顶部 feed 切换 tab 的常见文案（"关注"出现在这里时是 tab 而不是关注按钮） */
    private val topTabTexts = setOf(
        "关注", "发现", "精选", "附近", "同城", "推荐", "热点", "朋友",
        "直播", "商城", "团购", "经验", "首页",
    )

    fun scan(root: AccessibilityNodeInfo, screen: Rect): RailButtons =
        NodeUtils.withTreeCache {
            NodeUtils.preload(root)
            scanTree(root, screen)
        }

    private fun scanTree(root: AccessibilityNodeInfo, screen: Rect): RailButtons {
        if (screen.isEmpty) return RailButtons()
        val railLeft = screen.left + (screen.width() * 0.70f).toInt()
        val topBandLimit = screen.top + (screen.height() * 0.16f).toInt()

        var like: NodeSnapshot? = null
        var comment: NodeSnapshot? = null
        var collect: NodeSnapshot? = null
        var share: NodeSnapshot? = null
        val followCandidates = mutableListOf<NodeSnapshot>()
        var topTabCount = 0
        var inStory = false
        val storyButtons = mutableMapOf<RailButton, NodeSnapshot>()
        val bottomButtons = mutableMapOf<RailButton, NodeSnapshot>()

        NodeUtils.walk(root) { snap ->
            val b = snap.bounds
            if (snap.viewId == STORY_PAGER_ID) inStory = true
            if (b.isEmpty) return@walk true

            // 统计顶部 tab 条（推荐/关注/同城...同处顶部横条）
            if (b.bottom <= topBandLimit && snap.label.trim() in topTabTexts) {
                topTabCount++
            }
            if (!NodeUtils.hasClickableSelfOrAncestor(snap.node)) return@walk true

            // 右栏按钮：中心在屏幕右侧 30% 区域，且尺寸较小（排除整宽的输入条等）
            val inRail = b.centerX() >= railLeft &&
                    b.width() < screen.width() * 0.35f &&
                    b.height() < screen.height() * 0.2f
            // 翻页容器里还有上一个/下一个视频的按钮，只认当前屏幕内的
            if (inStory && inRail && screen.contains(b.centerX(), b.centerY())) {
                storyButtonForId(snap.viewId)?.let { button ->
                    storyButtons.getOrPut(button) { snap }
                    return@walk true
                }
            }
            if (isBottomBarButton(ControllerGuide.box(b), ControllerGuide.box(screen))) {
                buttonForLabel(snap)?.let { bottomButtons.getOrPut(it) { snap } }
            }
            if (inRail) {
                when {
                    isSocialProof(snap.label) -> Unit
                    like == null && NodeUtils.matchesAny(snap, likeKeywords) -> like = snap
                    comment == null && NodeUtils.matchesAny(snap, commentKeywords) -> comment = snap
                    collect == null && NodeUtils.matchesAny(snap, collectKeywords) -> collect = snap
                    share == null && NodeUtils.matchesAny(snap, shareKeywords) -> share = snap
                    isFollowButton(snap) ->
                        followCandidates.add(snap)
                }
            } else if (isFollowButton(snap) &&
                b.width() < screen.width() * 0.3f && b.height() < screen.height() * 0.1f
            ) {
                // 关注按钮可能在头像下方或标题旁
                followCandidates.add(snap)
            }
            true
        }

        // 顶部存在 tab 条时，落在顶部横条内的"关注"是 feed tab，不能当关注按钮
        val hasTopTabBar = topTabCount >= 2
        val follow = followCandidates.firstOrNull { cand ->
            !(hasTopTabBar && cand.bounds.bottom <= topBandLimit)
        }
        // 小红书把点赞、收藏、评论横排在屏幕底部；至少认出两个才算，避免底部标签栏混进来
        if (bottomButtons.size >= 2) {
            like = bottomButtons[RailButton.LIKE] ?: bottomButtons[RailButton.COLLECT]?.let(::buttonBefore)
            comment = bottomButtons[RailButton.COMMENT] ?: comment
            collect = bottomButtons[RailButton.COLLECT] ?: collect
            share = bottomButtons[RailButton.SHARE] ?: share
        }
        return RailButtons(
            like = storyButtons[RailButton.LIKE] ?: like,
            comment = storyButtons[RailButton.COMMENT] ?: comment,
            collect = storyButtons[RailButton.COLLECT] ?: collect,
            share = storyButtons[RailButton.SHARE] ?: share,
            follow = follow,
            coin = storyButtons[RailButton.COIN],
        )
    }

    /** 底部操作栏里的按钮：贴着屏幕底边、不太宽，且不在左侧输入框的位置 */
    internal fun isBottomBarButton(b: ControllerGuide.Box, screen: ControllerGuide.Box): Boolean =
        ControllerGuide.isInBottomBar(b, screen) &&
            b.width < screen.width * 0.35f && b.height < screen.height * 0.08f

    /** 点赞图标没有文案时，取收藏左边紧挨着的那个按钮 */
    private fun buttonBefore(button: NodeSnapshot): NodeSnapshot? {
        val self = NodeUtils.clickableSelfOrAncestor(button.node) ?: return null
        val parent = NodeUtils.parentOf(self) ?: return null
        val own = Rect().also(self::getBoundsInScreen)
        return NodeUtils.collect(parent) { snap ->
            snap.depth == 1 && snap.clickable && !snap.bounds.isEmpty &&
                snap.bounds.right <= own.left + own.width() / 10 &&
                kotlin.math.abs(snap.bounds.height() - own.height()) <= own.height() / 5 &&
                snap.bounds.width() < own.width() * 1.5f
        }.maxByOrNull { it.bounds.left }
    }
}
