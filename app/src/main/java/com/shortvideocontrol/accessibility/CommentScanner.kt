package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot

/**
 * 评论区扫描
 * 检测评论面板是否打开、面板区域、评论列表与逐条评论项
 * 适配抖音/B站/快手/小红书的评论半屏面板与全屏评论页
 */
object CommentScanner {

    /** 评论面板标题："123条评论"、"评论 123"、"全部评论"、"暂无评论" 等 */
    internal val titleRegex = Regex(
        "^\\s*(共?\\s*[\\d.,]+\\s*[万wW+]*\\s*条?\\s*评论|评论\\s*[\\d.,]*[万wW+]*|全部评论|暂无评论|条评论)\\s*$"
    )

    /** 评论输入框提示语（各 App 常见文案） */
    private val inputHints = listOf(
        "说点什么", "善语结善缘", "留下你的精彩评论", "发一条友善的评论",
        "爱评论的人", "期待你的神评论", "神评在等你", "写评论", "点我发评论",
        "友善评论", "说说你的看法", "发表你的看法", "来发一条友善的评论",
    )

    /** 展开子评论的按钮/行文案（"展开23条回复"、"查看全部 8 条回复"、"更多回复"等） */
    val expandRegex = Regex("(展开|查看)\\s*(全部)?\\s*[\\d.,]*[万wW+]*\\s*条?\\s*(回复|评论)|展开更多|更多回复|共\\s*[\\d.,]+\\s*条回复")

    private const val BILI_COMMENT_LIST = "cmt3_recycler"

    private val likeKeywords = listOf("点赞", "赞", "like")

    /** 评论项自带的点赞按钮描述："赞12"、"赞 1.2万,未选中" 等（要求带数字，排除裸"赞"） */
    internal val likeCountDescRegex = Regex("^赞\\s*[\\d.,]+[万wW+]*")

    /**
     * 单条评论行的强特征：行内"回复"入口或"赞N"按钮描述。
     * 部分抖音版本的评论面板不渲染输入栏，此特征作为输入框缺失时的替代信号。
     */
    internal fun isCommentItemSignal(text: String, desc: String): Boolean =
        text.trim() == "回复" || likeCountDescRegex.containsMatchIn(desc.trim())

    data class PanelInfo(
        /** 面板区域（含标题到屏幕底部） */
        val bounds: Rect,
        /** 评论列表可滚动节点（可能为 null，滚动手势退化为面板区域内滑动） */
        val list: NodeSnapshot?,
        /** 列表可视区域（滚动手势和选中判定用，避开输入栏） */
        val listViewport: Rect,
    )

    data class CommentItem(
        val node: AccessibilityNodeInfo,
        val bounds: Rect,
        /** 用于滚动后重新定位的内容指纹 */
        val textKey: String,
        /** 项内的点赞按钮 */
        val likeButton: NodeSnapshot?,
        /** 项内的"展开N条回复"按钮 */
        val expandButton: NodeSnapshot?,
        /** 该项本身就是"展开N条回复"行（抖音样式） */
        val isExpandRow: Boolean,
    )

    /**
     * 检测评论面板。返回 null 表示未打开评论区
     */
    fun detectPanel(root: AccessibilityNodeInfo, screen: Rect): PanelInfo? {
        if (screen.isEmpty) return null
        val h = screen.height()

        biliPanel(root, screen)?.let { return it }

        var title: NodeSnapshot? = null
        var inputHint: NodeSnapshot? = null

        NodeUtils.walk(root) { snap ->
            if (snap.bounds.isEmpty) return@walk true
            if (title == null && snap.text.length in 2..20 && titleRegex.matches(snap.text)) {
                title = snap
            }
            if (inputHint == null && snap.bounds.top > screen.top + h * 0.55f) {
                val isEditText = snap.className.contains("EditText", true)
                val matchHint = inputHints.any { snap.text.contains(it) || snap.desc.contains(it) }
                if (isEditText || matchHint) inputHint = snap
            }
            true
        }

        // 需要标题 + 第二信号（输入框，或评论列表内的评论项特征），避免把普通页面误判为评论区
        val t = title ?: return null

        val panelTop = (t.bounds.top - 8).coerceAtLeast(screen.top)
        val panel = Rect(screen.left, panelTop, screen.right, screen.bottom)

        // 评论列表必须主体位于面板内；仅按相交选会错选到底层全屏的视频翻页容器
        val list = findListWithin(root, panel)
        if (inputHint == null) {
            // 部分版本的评论面板不渲染输入栏（真机 PageDump 证据：仅有
            // 标题 + RecyclerView，底部输入区为零尺寸占位）。此时要求
            // 标题下方存在可滚动列表，且列表内至少两处评论行特征。
            val listBounds = list?.bounds ?: return null
            if (countCommentItemSignals(root, listBounds) < 2) return null
        }
        val viewportBottom = inputHint?.bounds?.top?.takeIf { it > panelTop + h * 0.15f }
            ?: (screen.bottom - (h * 0.08f).toInt())
        val viewport = Rect(
            screen.left,
            (t.bounds.bottom + 4).coerceAtLeast(panelTop),
            screen.right,
            viewportBottom,
        )
        if (viewport.height() < h * 0.15f) return null
        return PanelInfo(panel, list, viewport)
    }

    /** B站评论：标题和输入框文案不固定，直接认评论列表控件；列表底边就是输入框顶边 */
    private fun biliPanel(root: AccessibilityNodeInfo, screen: Rect): PanelInfo? {
        val list = NodeUtils.findFirst(root) { snap ->
            snap.viewId == BILI_COMMENT_LIST && snap.node.isVisibleToUser &&
                snap.bounds.width() > screen.width() * 0.6f && snap.bounds.height() > screen.height() * 0.15f
        } ?: return null
        val panel = Rect(screen.left, list.bounds.top, screen.right, screen.bottom)
        return PanelInfo(panel, list, Rect(list.bounds))
    }

    /** 统计 region 内的评论行特征数量（最多数到 2 即满足） */
    private fun countCommentItemSignals(root: AccessibilityNodeInfo, region: Rect): Int {
        var count = 0
        NodeUtils.walk(root) { snap ->
            if (count < 2 && !snap.bounds.isEmpty &&
                Rect.intersects(snap.bounds, region) &&
                isCommentItemSignal(snap.text, snap.desc)
            ) {
                count++
            }
            count < 2
        }
        return count
    }

    /**
     * 在 region 内找评论列表（要求节点面积的 75% 以上位于 region 内）。
     * 抖音把列表放在「评论 / AI 解析」的翻页容器里，两者大小相近，
     * 因此在足够大的候选中取直接子项最多的，而不是面积最大的。
     */
    private fun findListWithin(root: AccessibilityNodeInfo, region: Rect): NodeSnapshot? {
        val candidates = mutableListOf<Pair<NodeSnapshot, Long>>()
        NodeUtils.walk(root) { snap ->
            if (snap.scrollable && !snap.bounds.isEmpty) {
                val inter = Rect()
                if (inter.setIntersect(snap.bounds, region)) {
                    val nodeArea = snap.bounds.width().toLong() * snap.bounds.height()
                    val interArea = inter.width().toLong() * inter.height()
                    if (nodeArea > 0 && interArea * 100 / nodeArea >= 75) candidates += snap to nodeArea
                }
            }
            true
        }
        val index = pickList(candidates.map { it.second }, candidates.map { it.first.node.childCount })
        return candidates.getOrNull(index)?.first
    }

    /** 返回候选序号；没有候选时为 -1 */
    internal fun pickList(areas: List<Long>, childCounts: List<Int>): Int {
        val largest = areas.maxOrNull() ?: return -1
        return areas.indices.filter { areas[it] * 100 >= largest * 60 }
            .maxWith(compareBy({ childCounts[it] }, { areas[it] }))
    }

    /**
     * 采集面板中的评论项（按 y 排序）
     */
    fun listItems(root: AccessibilityNodeInfo, panel: PanelInfo): List<CommentItem> = NodeUtils.withTreeCache {
        val container = panel.list?.node ?: root
        NodeUtils.preload(container)
        readItems(container, panel)
    }

    private fun readItems(container: AccessibilityNodeInfo, panel: PanelInfo): List<CommentItem> {
        val items = mutableListOf<CommentItem>()
        val viewportH = panel.listViewport.height()
        val minHeight = (viewportH * 0.045f).coerceAtLeast(48f).toInt()
        // 单条评论不会占满整个可视区；超过 92% 视为容器误判
        val maxHeight = (viewportH * 0.92f).toInt()

        fun tryAdd(node: AccessibilityNodeInfo, rect: Rect): Boolean {
            if (rect.isEmpty || rect.height() < minHeight || rect.height() > maxHeight) return false
            if (rect.width() < panel.bounds.width() * 0.6f) return false
            if (!Rect.intersects(rect, panel.listViewport)) return false
            return buildItem(node, Rect(rect))?.let { items.add(it) } ?: false
        }

        val children = NodeUtils.childrenOf(container)
        val rect = Rect()
        for (child in children) {
            child.getBoundsInScreen(rect)
            tryAdd(child, rect)
        }

        // 列表节点不是直接父级（中间夹了容器）时，向下一层找
        if (items.size < 2 && children.size in 1..3) {
            for (child in children) {
                for (grand in NodeUtils.childrenOf(child)) {
                    grand.getBoundsInScreen(rect)
                    tryAdd(grand, rect)
                }
            }
        }

        // B站列表里还夹着「热门评论」这类标题行，不是评论
        val comments = if (panel.list?.viewId == BILI_COMMENT_LIST) items.filter { it.likeButton != null } else items
        return comments.distinctBy { it.bounds.top }.sortedBy { it.bounds.top }
    }

    private fun buildItem(node: AccessibilityNodeInfo, bounds: Rect): CommentItem? {
        val texts = mutableListOf<String>()
        var likeBtn: NodeSnapshot? = null
        var expandBtn: NodeSnapshot? = null

        NodeUtils.walk(node) { snap ->
            if (snap.depth > 8) return@walk false
            if (snap.text.length > 1) texts.add(snap.text)

            if (expandBtn == null && snap.label.isNotEmpty() &&
                expandRegex.containsMatchIn(snap.label) &&
                NodeUtils.hasClickableSelfOrAncestor(snap.node)
            ) {
                expandBtn = snap
            }
            if (likeBtn == null && snap.bounds.width() < bounds.width() * 0.35f &&
                (snap.viewId == "like_button" || NodeUtils.matchesAny(snap, likeKeywords)) &&
                !expandRegex.containsMatchIn(snap.label) &&
                NodeUtils.hasClickableSelfOrAncestor(snap.node)
            ) {
                likeBtn = snap
            }
            true
        }

        if (texts.isEmpty()) return null
        val joined = texts.joinToString("|")
        val isExpandRow = texts.size <= 2 && expandRegex.containsMatchIn(joined)
        return CommentItem(
            node = node,
            bounds = bounds,
            // 展开后「展开 N 条回复」会变，不能用来认评论
            textKey = texts.filterNot { expandRegex.containsMatchIn(it) }.ifEmpty { texts }.joinToString("|").take(48),
            likeButton = likeBtn,
            expandButton = expandBtn,
            isExpandRow = isExpandRow,
        )
    }

    /** 查找评论面板的关闭按钮 */
    fun findCloseButton(root: AccessibilityNodeInfo, panel: Rect): NodeSnapshot? {
        return NodeUtils.findFirst(root) { snap ->
            !snap.bounds.isEmpty &&
                    snap.bounds.top < panel.top + panel.height() * 0.2f &&
                    snap.bounds.width() < panel.width() * 0.25f &&
                    (snap.desc == "关闭" || snap.desc.contains("关闭") || snap.text == "关闭" ||
                            snap.desc.contains("close", true)) &&
                    NodeUtils.hasClickableSelfOrAncestor(snap.node)
        }
    }
}
