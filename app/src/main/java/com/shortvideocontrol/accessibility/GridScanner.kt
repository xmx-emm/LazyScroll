package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot

/**
 * 瀑布流/宫格卡片扫描
 * 识别抖音双列、B站首页、小红书发现页、快手发现页、个人主页作品宫格等网格布局中的可点击卡片
 */
object GridScanner {

    data class GridResult(
        val cells: List<NodeSnapshot>,
        val columnCount: Int,
    ) {
        val isGrid: Boolean get() = cells.size >= MIN_CELLS && columnCount >= 2
    }

    private const val MIN_CELLS = 3

    fun scan(root: AccessibilityNodeInfo, screen: Rect): GridResult {
        if (screen.isEmpty) return GridResult(emptyList(), 0)
        val w = screen.width().toFloat()
        val h = screen.height().toFloat()

        // 候选：尺寸像卡片的可点击节点
        val clickables = NodeUtils.collect(root) { snap ->
            snap.clickable &&
                    !snap.bounds.isEmpty &&
                    snap.bounds.width() >= (w * 0.22f).toInt() &&
                    snap.bounds.height() in (h * 0.08f).toInt()..(h * 0.62f).toInt() &&
                    snap.bounds.bottom > screen.top + h * 0.05f &&
                    snap.bounds.top < screen.bottom - h * 0.02f
        }
        val candidates = clickables.filter { it.bounds.width() <= (w * 0.62f).toInt() }

        // 去掉嵌套重叠的候选（保留面积更大的外层卡片）
        val cells = dedupeOverlapping(candidates)
        if (cells.size < MIN_CELLS) return GridResult(cells, 0)

        // 按 x 中心聚类估算列数
        val centers = cells.map { it.bounds.centerX() }.sorted()
        var columns = 1
        var clusterStart = centers.first()
        val columnGap = (w * 0.18f).toInt()
        for (c in centers) {
            if (c - clusterStart > columnGap) {
                columns++
                clusterStart = c
            }
        }
        if (columns < 2) return GridResult(cells, columns)
        return GridResult(withWideCards(cells, clickables, w, h), columns)
    }

    /**
     * 补上占满整行的卡片（B站首页顶部的宽视频）。是不是双列页仍只看普通卡片，
     * 且宽卡片必须和它们在同一个列表里，避免把页头、标签栏当成视频。
     */
    private fun withWideCards(
        cells: List<NodeSnapshot>,
        clickables: List<NodeSnapshot>,
        w: Float,
        h: Float,
    ): List<NodeSnapshot> {
        val wide = clickables.filter { snap ->
            isWideCardSize(snap.bounds.width(), snap.bounds.height(), w, h) &&
                    // 包着多张卡片的是容器
                    cells.count { snap.bounds.contains(it.bounds) } < 2
        }
        if (wide.isEmpty()) return cells
        val lists = cells.mapNotNull { scrollParent(it.node) }
        val cards = dedupeOverlapping(wide.filter { scrollParent(it.node) in lists })
        // 宽卡片里的播放区等小块不单独算一张
        return cards + cells.filter { cell -> cards.none { it.bounds.contains(cell.bounds) } }
    }

    /** 单看尺寸像不像一张卡片（普通或整行宽） */
    fun isCardSize(bounds: Rect, screen: Rect): Boolean {
        val w = screen.width().toFloat()
        val h = screen.height().toFloat()
        return isWideCardSize(bounds.width(), bounds.height(), w, h) ||
                bounds.width() in (w * 0.22f).toInt()..(w * 0.62f).toInt() &&
                bounds.height() in (h * 0.08f).toInt()..(h * 0.62f).toInt()
    }

    internal fun isWideCardSize(width: Int, height: Int, screenW: Float, screenH: Float): Boolean =
        width >= screenW * 0.85f && height >= screenH * 0.12f && height <= screenH * 0.5f

    /** 节点所在的可滚动列表 */
    private fun scrollParent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current = NodeUtils.parentOf(node)
        var hops = 0
        while (current != null && hops < 8) {
            if (current.isScrollable) return current
            current = NodeUtils.parentOf(current)
            hops++
        }
        return null
    }

    private fun dedupeOverlapping(candidates: List<NodeSnapshot>): List<NodeSnapshot> {
        val sorted = candidates.sortedByDescending {
            it.bounds.width().toLong() * it.bounds.height()
        }
        val kept = mutableListOf<NodeSnapshot>()
        for (cand in sorted) {
            val overlaps = kept.any { existing ->
                val inter = Rect()
                if (!inter.setIntersect(existing.bounds, cand.bounds)) return@any false
                val interArea = inter.width().toLong() * inter.height()
                val candArea = cand.bounds.width().toLong() * cand.bounds.height()
                candArea > 0 && interArea * 100 / candArea > 55
            }
            if (!overlaps) kept.add(cand)
        }
        return kept
    }
}
