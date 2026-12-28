package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 无障碍节点遍历/查找工具
 * 统一深度上限与常用谓词，避免各处重复递归代码
 */
object NodeUtils {

    /** 抖音视频页的关注按钮在第 30 层，留出余量 */
    const val MAX_DEPTH = 36

    /** 同时向宿主读取的路数。K30 实测整页中位耗时：1 路 356ms、4 路 135ms、8 路 99ms */
    private const val LOADER_THREADS = 6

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

    /** 已读取过的节点；[children] 在第一次遍历到时才读取 */
    private class CachedNode(val snap: NodeSnapshot, val parent: CachedNode?) {
        @Volatile
        var children: List<CachedNode>? = null

        /** 并行读取时按序号放子节点 */
        var slots: Array<CachedNode?>? = null
    }

    private val treeCache = ThreadLocal<IdentityHashMap<AccessibilityNodeInfo, CachedNode>?>()

    /**
     * [block] 内对同一棵树的多次遍历只向宿主 App 读取一次。
     * 读取节点要等宿主主线程应答，而一次页面识别要遍历整棵树好几遍。仅对当前线程有效，
     * 不要在里面等待界面变化。
     */
    fun <T> withTreeCache(block: () -> T): T {
        if (treeCache.get() != null) return block()
        treeCache.set(IdentityHashMap())
        try {
            return block()
        } finally {
            treeCache.remove()
        }
    }

    /**
     * 在 [withTreeCache] 内一次读完 [root] 整棵树。逐个 getChild 时每次都要重新等宿主主线程轮到，
     * 刚切页面时最慢；同时发出几个请求，宿主一次就能应答一批。
     */
    fun preload(root: AccessibilityNodeInfo) {
        val cache = treeCache.get() ?: return
        if (cache.containsKey(root)) return
        val top = CachedNode(snapshotOf(root, 0), null)
        TreeLoader().load(top)
        fun register(entry: CachedNode) {
            cache[entry.snap.node] = entry
            val slots = entry.slots ?: return
            entry.slots = null
            entry.children = slots.filterNotNull().onEach { register(it) }
        }
        register(top)
    }

    private class TreeLoader {
        private val pending = AtomicInteger(1)
        private val done = CountDownLatch(1)

        fun load(top: CachedNode) {
            expand(top)
            finishOne()
            done.await()
        }

        private fun expand(entry: CachedNode) {
            if (entry.snap.depth >= MAX_DEPTH) return
            val count = if (isOffScreen(entry)) 0 else entry.snap.node.childCount
            val slots = arrayOfNulls<CachedNode>(count)
            entry.slots = slots
            pending.addAndGet(count)
            for (i in 0 until count) loaders.execute { fetch(entry, slots, i) }
        }

        private fun fetch(parent: CachedNode, slots: Array<CachedNode?>, index: Int) {
            try {
                val child = parent.snap.node.getChild(index) ?: return
                val entry = CachedNode(snapshotOf(child, parent.snap.depth + 1), parent)
                slots[index] = entry
                expand(entry)
            } catch (_: RuntimeException) {
                // 页面正在销毁：当作没有这个节点
            } finally {
                finishOne()
            }
        }

        private fun finishOne() {
            if (pending.decrementAndGet() == 0) done.countDown()
        }
    }

    private val loaders by lazy {
        val id = AtomicInteger()
        ThreadPoolExecutor(LOADER_THREADS, LOADER_THREADS, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
            Thread(task, "node-loader-${id.incrementAndGet()}").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }
    }

    /** 本次扫描读取的节点数，供性能日志使用 */
    fun cacheStats(): String {
        val nodes = treeCache.get()?.keys ?: return "无缓存"
        return "节点 ${nodes.size}（不可见 ${nodes.count { !it.isVisibleToUser }}）"
    }

    private fun snapshotOf(node: AccessibilityNodeInfo, depth: Int): NodeSnapshot {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return NodeSnapshot(
            node = node,
            bounds = rect,
            text = node.text?.toString() ?: "",
            desc = node.contentDescription?.toString() ?: "",
            viewId = node.viewIdResourceName?.substringAfterLast('/') ?: "",
            className = node.className?.toString() ?: "",
            clickable = node.isClickable,
            scrollable = node.isScrollable,
            depth = depth,
        )
    }

    /** 遍历整棵树，对每个节点调用 visitor；visitor 返回 false 时不再深入其子树 */
    fun walk(root: AccessibilityNodeInfo, visitor: (NodeSnapshot) -> Boolean) {
        val cache = treeCache.get()
        if (cache != null) {
            walkCached(cache, root, visitor)
            return
        }
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH) return
            if (!visitor(snapshotOf(node, depth))) return
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { visit(it, depth + 1) }
            }
        }
        visit(root, 0)
    }

    private fun walkCached(
        cache: IdentityHashMap<AccessibilityNodeInfo, CachedNode>,
        root: AccessibilityNodeInfo,
        visitor: (NodeSnapshot) -> Boolean,
    ) {
        val top = cache.getOrPut(root) { CachedNode(snapshotOf(root, 0), null) }
        fun visit(entry: CachedNode, depth: Int) {
            if (depth > MAX_DEPTH) return
            // 从子树开始遍历时，depth 仍相对本次的起点
            val snap = if (entry.snap.depth == depth) entry.snap else entry.snap.copy(depth = depth)
            if (!visitor(snap)) return
            val node = entry.snap.node
            val children = entry.children ?: (if (isOffScreen(entry)) IntRange.EMPTY else 0 until node.childCount).mapNotNull { i ->
                node.getChild(i)?.let { child ->
                    CachedNode(snapshotOf(child, entry.snap.depth + 1), entry).also { cache[child] = it }
                }
            }.also { entry.children = it }
            children.forEach { visit(it, depth + 1) }
        }
        visit(top, 0)
    }

    /**
     * 整块在窗口外的容器（翻页列表里前后两个视频、没切过去的标签页）不再往下读：
     * 抖音视频页约七成节点属于这类，还会让别的标签页的控件干扰识别。
     */
    private fun isOffScreen(entry: CachedNode): Boolean {
        if (entry.parent == null || entry.snap.node.isVisibleToUser) return false
        var top: CachedNode = entry
        while (true) top = top.parent ?: break
        val bounds = entry.snap.bounds
        return bounds.isEmpty || (!top.snap.bounds.isEmpty && !Rect.intersects(bounds, top.snap.bounds))
    }

    /** 直接子节点；在 [withTreeCache] 内优先用已读到的 */
    fun childrenOf(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        treeCache.get()?.get(node)?.children?.map { it.snap.node }
            ?: (0 until node.childCount).mapNotNull { node.getChild(it) }

    fun parentOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        treeCache.get()?.get(node)?.parent?.snap?.node ?: node.parent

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

    fun hasClickableSelfOrAncestor(node: AccessibilityNodeInfo): Boolean =
        clickableSelfOrAncestor(node) != null

    fun clickableSelfOrAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 5) {
            if (current.isClickable) return current
            current = parentOf(current)
            hops++
        }
        return null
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
