package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 无障碍节点遍历/查找工具
 * 统一深度上限与常用谓词，避免各处重复递归代码
 */
object NodeUtils {

    const val MAX_DEPTH = 28

    /** 节点信息快照（遍历时采集，避免多次跨进程调用） */
    data class NodeSnapshot(
        val node: AccessibilityNodeInfo,
        val bounds: Rect,
        val text: String,
        val desc: String,
        val viewId: String,
        val className: String,
        val clickable: Boolean,
        val scrollable: Boolean,
        val depth: Int,
    ) {
        /** text 优先，其次 contentDescription */
        val label: String get() = text.ifEmpty { desc }
    }

    /** 遍历整棵树，对每个节点调用 visitor；visitor 返回 false 时不再深入其子树 */
    fun walk(root: AccessibilityNodeInfo, visitor: (NodeSnapshot) -> Boolean) {
        val rect = Rect()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH) return
            node.getBoundsInScreen(rect)
            val snapshot = NodeSnapshot(
                node = node,
                bounds = Rect(rect),
                text = node.text?.toString() ?: "",
                desc = node.contentDescription?.toString() ?: "",
                viewId = node.viewIdResourceName?.substringAfterLast('/') ?: "",
                className = node.className?.toString() ?: "",
                clickable = node.isClickable,
                scrollable = node.isScrollable,
                depth = depth,
            )
            if (!visitor(snapshot)) return
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { visit(it, depth + 1) }
            }
        }
        visit(root, 0)
    }

    /** 收集满足条件的所有节点快照 */
    fun collect(root: AccessibilityNodeInfo, predicate: (NodeSnapshot) -> Boolean): List<NodeSnapshot> {
        val result = mutableListOf<NodeSnapshot>()
        walk(root) { snap ->
            if (predicate(snap)) result.add(snap)
            true
        }
        return result
    }

    /** 查找第一个满足条件的节点快照 */
    fun findFirst(root: AccessibilityNodeInfo, predicate: (NodeSnapshot) -> Boolean): NodeSnapshot? {
        var found: NodeSnapshot? = null
        walk(root) { snap ->
            if (found != null) return@walk false
            if (predicate(snap)) {
                found = snap
                return@walk false
            }
            true
        }
        return found
    }

    /** 收集页面上所有 resource-id 简名 */
    fun collectResourceIds(root: AccessibilityNodeInfo): Set<String> {
        val ids = mutableSetOf<String>()
        walk(root) { snap ->
            if (snap.viewId.isNotEmpty()) ids.add(snap.viewId)
            true
        }
        return ids
    }

    /** label（text/desc）是否匹配任意关键词（忽略大小写） */
    fun matchesAny(snap: NodeSnapshot, keywords: List<String>): Boolean {
        if (keywords.isEmpty()) return false
        return keywords.any { kw ->
            snap.text.contains(kw, true) || snap.desc.contains(kw, true)
        }
    }

    /** 点击节点：自身可点击则点击，否则向上找最近的可点击祖先 */
    fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 5) {
            if (current.isClickable &&
                current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) return true
            current = current.parent
            hops++
        }
        return false
    }

    /** 找到包含指定关键词、且可点击（自身或近祖先）的第一个节点 */
    fun findClickableByKeywords(
        root: AccessibilityNodeInfo,
        keywords: List<String>,
        region: Rect? = null,
    ): NodeSnapshot? = findFirst(root) { snap ->
        matchesAny(snap, keywords) &&
                (region == null || Rect.intersects(region, snap.bounds)) &&
                hasClickableSelfOrAncestor(snap.node)
    }

    fun hasClickableSelfOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 5) {
            if (current.isClickable) return true
            current = current.parent
            hops++
        }
        return false
    }

    /** 找页面中最大的可滚动列表节点（可限定必须与 region 相交） */
    fun findLargestScrollable(root: AccessibilityNodeInfo, region: Rect? = null): NodeSnapshot? {
        var best: NodeSnapshot? = null
        var bestArea = 0L
        walk(root) { snap ->
            if (snap.scrollable && !snap.bounds.isEmpty &&
                (region == null || Rect.intersects(region, snap.bounds))
            ) {
                val area = snap.bounds.width().toLong() * snap.bounds.height()
                if (area > bestArea) {
                    bestArea = area
                    best = snap
                }
            }
            true
        }
        return best
    }
}
