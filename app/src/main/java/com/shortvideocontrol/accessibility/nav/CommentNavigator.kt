package com.shortvideocontrol.accessibility.nav

import android.graphics.Rect
import com.shortvideocontrol.accessibility.CommentScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.overlay.HighlightStyle
import com.shortvideocontrol.accessibility.router.ControlContext

/**
 * 评论区逐条导航
 * 上/下选中相邻评论（高亮跟随），到达可视区边缘时自动滚动列表并重新锚定；
 * 支持对选中评论点赞、展开子评论
 */
class CommentNavigator {

    private var anchorKey: String? = null
    private var anchorBounds: Rect? = null
    private var busy = false
    private var sessionEpoch = 0L

    fun selectionBounds(): Rect? = anchorBounds?.let { Rect(it) }

    fun reset() {
        sessionEpoch++
        anchorKey = null
        anchorBounds = null
        busy = false
    }

    /**
     * @param direction +1 下一条 / -1 上一条
     */
    fun move(direction: Int, page: PageContext, ctx: ControlContext): Boolean {
        if (busy) return true
        val panel = page.commentPanel ?: return false
        val root = ctx.gestures.root ?: return false
        val items = CommentScanner.listItems(root, panel)
        android.util.Log.d(
            TAG,
            "move dir=$direction items=${items.size} hasList=${panel.list != null} viewport=${panel.listViewport}",
        )

        // 找不到评论项（图文混排等）时退化为整屏滚动
        if (items.isEmpty()) {
            return scrollPanel(direction, panel, ctx, distanceRatio = 0.5f, onSettled = null)
        }

        val currentIdx = resolveAnchor(items)
        if (currentIdx == null) {
            val first = items.firstOrNull { isMostlyVisible(it.bounds, panel.listViewport) } ?: items.first()
            select(first, panel, ctx)
            return true
        }

        val targetIdx = currentIdx + direction
        if (targetIdx in items.indices) {
            val target = items[targetIdx]
            if (isMostlyVisible(target.bounds, panel.listViewport)) {
                select(target, panel, ctx)
            } else {
                // 目标存在但被裁切：滚动到可见，再按内容指纹重新锚定
                val targetKey = target.textKey
                val viewport = panel.listViewport
                val delta = if (direction > 0) {
                    (target.bounds.bottom - viewport.bottom + 32).coerceAtMost((viewport.height() * 0.6f).toInt())
                } else {
                    (target.bounds.top - viewport.top - 32).coerceAtLeast(-(viewport.height() * 0.6f).toInt())
                }
                scrollPanelBy(delta, panel, ctx) { reAnchor(targetKey, direction, ctx) }
            }
        } else {
            // 已是树中最后/最前一项：翻半屏后前进一条
            val currentKey = items[currentIdx].textKey
            scrollPanel(direction, panel, ctx, distanceRatio = 0.5f) {
                stepAfterScroll(currentKey, direction, ctx)
            }
        }
        return true
    }

    /** 整屏快速滚动（右摇杆/扳机） */
    fun fastScroll(direction: Int, page: PageContext, ctx: ControlContext): Boolean {
        if (busy) return true
        val panel = page.commentPanel ?: return false
        ctx.overlays.clearHighlight()
        anchorKey = null
        anchorBounds = null
        return scrollPanel(direction, panel, ctx, distanceRatio = 0.72f, onSettled = null)
    }

    /** 展开选中评论的回复 */
    fun confirmSelected(page: PageContext, ctx: ControlContext): Boolean {
        if (busy) return true
        val panel = page.commentPanel ?: return false
        val root = ctx.gestures.root ?: return false
        val items = CommentScanner.listItems(root, panel)
        val idx = resolveAnchor(items) ?: return false
        val item = items[idx]

        // 1) 项内"展开N条回复"按钮（B站/快手/小红书样式）
        item.expandButton?.let {
            if (NodeUtils.clickNode(it.node)) {
                ctx.showFeedback("展开回复")
                return true
            }
        }
        // 2) 该项本身是"展开N条回复"行（抖音样式）
        if (item.isExpandRow && NodeUtils.clickNode(item.node)) {
            ctx.showFeedback("展开回复")
            return true
        }
        // 3) 下一项是展开行 → 视为本评论的展开入口
        val next = items.getOrNull(idx + 1)
        if (next != null && next.isExpandRow && NodeUtils.clickNode(next.node)) {
            ctx.showFeedback("展开回复")
            return true
        }
        ctx.showFeedback("该评论没有更多回复")
        return true
    }

    /** 点赞选中评论 */
    fun likeSelected(page: PageContext, ctx: ControlContext): Boolean {
        if (busy) return true
        val panel = page.commentPanel ?: return false
        val root = ctx.gestures.root ?: return false
        val items = CommentScanner.listItems(root, panel)
        val idx = resolveAnchor(items) ?: run {
            ctx.showFeedback("先用上下键选中一条评论")
            return true
        }
        val like = items[idx].likeButton
        if (like != null && NodeUtils.clickNode(like.node)) {
            ctx.showFeedback("评论点赞")
            return true
        }
        ctx.showFeedback("未找到该评论的点赞按钮")
        return true
    }

    // ---------------- 内部 ----------------

    private fun resolveAnchor(items: List<CommentScanner.CommentItem>): Int? {
        val key = anchorKey
        if (key != null) {
            val byKey = items.indexOfFirst { it.textKey == key }
            if (byKey >= 0) return byKey
        }
        val bounds = anchorBounds ?: return null
        var best = -1
        var bestOverlap = 0
        for ((i, item) in items.withIndex()) {
            val inter = Rect()
            if (inter.setIntersect(item.bounds, bounds)) {
                val overlap = inter.height()
                if (overlap > bestOverlap) {
                    bestOverlap = overlap
                    best = i
                }
            }
        }
        return if (best >= 0 && bestOverlap > bounds.height() * 0.4f) best else null
    }

    private fun select(
        item: CommentScanner.CommentItem,
        panel: CommentScanner.PanelInfo,
        ctx: ControlContext,
    ) {
        android.util.Log.d(TAG, "select bounds=${item.bounds} key=${item.textKey.take(16)}")
        anchorKey = item.textKey
        anchorBounds = Rect(item.bounds)
        val visible = Rect(item.bounds)
        if (visible.intersect(panel.listViewport)) {
            ctx.overlays.highlight(visible, HighlightStyle.COMMENT)
        } else {
            ctx.overlays.highlight(item.bounds, HighlightStyle.COMMENT)
        }
        ctx.refreshGuide()
    }

    private fun reAnchor(targetKey: String, direction: Int, ctx: ControlContext) {
        val page = ctx.currentPage(forceRefresh = true) ?: return
        val panel = page.commentPanel ?: return
        val root = ctx.gestures.root ?: return
        val items = CommentScanner.listItems(root, panel)
        val target = items.firstOrNull { it.textKey == targetKey }
        when {
            target != null -> select(target, panel, ctx)
            items.isNotEmpty() -> selectCentermost(items, panel, ctx)
        }
    }

    private fun stepAfterScroll(prevKey: String, direction: Int, ctx: ControlContext) {
        val page = ctx.currentPage(forceRefresh = true) ?: return
        val panel = page.commentPanel ?: return
        val root = ctx.gestures.root ?: return
        val items = CommentScanner.listItems(root, panel)
        if (items.isEmpty()) return
        val prevIdx = items.indexOfFirst { it.textKey == prevKey }
        val target = if (prevIdx >= 0) {
            items.getOrNull(prevIdx + direction) ?: items[prevIdx]
        } else null
        if (target != null) {
            select(target, panel, ctx)
        } else {
            selectCentermost(items, panel, ctx)
        }
    }

    private fun selectCentermost(
        items: List<CommentScanner.CommentItem>,
        panel: CommentScanner.PanelInfo,
        ctx: ControlContext,
    ) {
        val centerY = panel.listViewport.centerY()
        val best = items.minByOrNull { kotlin.math.abs(it.bounds.centerY() - centerY) } ?: return
        select(best, panel, ctx)
    }

    private fun isMostlyVisible(bounds: Rect, viewport: Rect): Boolean {
        val inter = Rect()
        if (!inter.setIntersect(bounds, viewport)) return false
        return inter.height() >= bounds.height() * 0.72f
    }

    private fun scrollPanel(
        direction: Int,
        panel: CommentScanner.PanelInfo,
        ctx: ControlContext,
        distanceRatio: Float,
        onSettled: (() -> Unit)?,
    ): Boolean {
        val delta = (panel.listViewport.height() * distanceRatio).toInt() * direction
        return scrollPanelBy(delta, panel, ctx, onSettled)
    }

    /** delta > 0 表示内容向下翻（手指上滑） */
    private fun scrollPanelBy(
        delta: Int,
        panel: CommentScanner.PanelInfo,
        ctx: ControlContext,
        onSettled: (() -> Unit)?,
    ): Boolean {
        if (delta == 0) {
            onSettled?.invoke()
            return true
        }
        // 手势从视口中部开始，避免从面板标题栏（会拖动关闭半屏）或底部输入栏开始
        val viewport = panel.listViewport
        val x = viewport.centerX().toFloat()
        val maxTravel = viewport.height() * 0.72f
        val travel = kotlin.math.abs(delta).toFloat().coerceAtMost(maxTravel)
        val centerY = viewport.centerY().toFloat()
        val fromY: Float
        val toY: Float
        if (delta > 0) {
            fromY = (centerY + travel / 2).coerceAtMost(viewport.bottom - viewport.height() * 0.06f)
            toY = fromY - travel
        } else {
            fromY = (centerY - travel / 2).coerceAtLeast(viewport.top + viewport.height() * 0.06f)
            toY = fromY + travel
        }
        val callbackEpoch = sessionEpoch
        busy = true
        android.util.Log.d(TAG, "scrollBy delta=$delta from=$fromY to=$toY")
        val ok = ctx.gestures.swipe(x, fromY, x, toY, durationMs = 380L) {
            // 等列表回弹/惯性结束后再重新扫描
            val settle = Runnable {
                if (callbackEpoch != sessionEpoch) return@Runnable
                busy = false
                onSettled?.invoke()
            }
            ctx.handler.postDelayed(settle, 160L)
        }
        if (!ok) busy = false
        return ok
    }

    private companion object {
        const val TAG = "CommentNav"
    }
}
