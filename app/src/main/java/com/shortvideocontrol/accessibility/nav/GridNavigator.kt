package com.shortvideocontrol.accessibility.nav

import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.GridScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot
import com.shortvideocontrol.accessibility.overlay.ControllerGuide
import com.shortvideocontrol.accessibility.overlay.HighlightStyle
import com.shortvideocontrol.accessibility.router.ControlContext

/**
 * 双列/宫格卡片导航
 * 方向键在卡片间移动选中（高亮边框），到达边缘自动滚动；确认键打开选中卡片
 */
class GridNavigator {

    enum class Direction(val dx: Int, val dy: Int) {
        UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0)
    }

    private var anchorKey: String? = null
    private var anchorBounds: Rect? = null
    private var anchorNode: AccessibilityNodeInfo? = null
    @Volatile
    private var following = false

    @Volatile
    private var lastMovedAt = 0L
    private var followUntil = 0L

    /** 滚动后新选中的卡片，等它停稳再显示选中框 */
    private var showWhenStable = false

    /** 选中框因滚动而隐去，停稳后要恢复 */
    private var hiddenByScroll = false
    private var busy = false
    private var sessionEpoch = 0L

    /** 打开过的卡片；从视频返回列表时恢复选中 */
    private class Opened(val pageKey: String, val cardKey: String, val bounds: Rect)

    /** 新的在前。保留几条：从首页进视频再进 UP 主页打开别的视频，一路返回时各页都能对上 */
    private val opened = ArrayDeque<Opened>()

    private var confirmedAt = 0L

    fun forgetOpened() = opened.clear()

    private fun remember(pageKey: String, card: NodeSnapshot) {
        val key = keyOf(card)
        opened.removeAll { it.cardKey == key }
        opened.addFirst(Opened(pageKey, key, Rect(card.bounds)))
        while (opened.size > MAX_OPENED) opened.removeLast()
    }

    /** 手指点开的卡片同样要记住，返回后手柄从这里继续；[node] 为空表示查不到点了哪里 */
    fun rememberTouched(node: AccessibilityNodeInfo?, pageKey: String, ctx: ControlContext) =
        NodeUtils.withTreeCache {
            if (node == null) {
                // 按 A 打开也会触发点击事件，那次已经记好；手指点的查不到就别恢复到更早的卡片
                if (SystemClock.uptimeMillis() - confirmedAt > CONFIRM_CLICK_MS) forgetOpened()
                return@withTreeCache
            }
            val card = NodeUtils.findFirst(node) { true }
            if (card != null && GridScanner.isCardSize(card.bounds, ctx.screen)) {
                remember(pageKey, card)
                Log.d(TAG, "记住点开的卡片 ${card.bounds.toShortString()}")
            }
        }

    /**
     * 立即恢复选中项，这样返回后马上按方向键也从原来的卡片出发；
     * 选中框要等返回动画结束、核对过卡片位置后再显示。
     */
    fun restoreOpened(pageKey: String, ctx: ControlContext) {
        val last = opened.firstOrNull { it.pageKey == pageKey }
        Log.d(TAG, "回到双列页，上次打开 ${last?.bounds?.toShortString()}")
        if (last == null) return
        anchorKey = last.cardKey
        anchorBounds = Rect(last.bounds)
        val epoch = sessionEpoch
        ctx.handler.postDelayed({ showRestored(pageKey, epoch, ctx, RESTORE_TRIES) }, RESTORE_DELAY_MS)
    }

    private fun showRestored(pageKey: String, epoch: Long, ctx: ControlContext, triesLeft: Int) {
        // 等待期间已经按过方向键或又换了页面
        if (epoch != sessionEpoch || busy || anchorNode != null || anchorKey == null) return
        val root = ctx.gestures.root
        val cell = root?.let {
            NodeUtils.withTreeCache {
                val cells = scanCells(it, ctx.screen)
                val byKey = cells.associateBy(::keyOf)
                opened.firstNotNullOfOrNull { o -> byKey[o.cardKey].takeIf { o.pageKey == pageKey } }
                    ?: resolveAnchor(cells)
            }
        }
        Log.d(TAG, "恢复选中：页面${if (root == null) "读不到" else "可读"}，卡片 ${cell?.bounds?.toShortString()}")
        when {
            cell != null -> select(cell, ctx, afterScroll = true)
            triesLeft <= 1 -> clearAnchor()
            else -> ctx.handler.postDelayed({ showRestored(pageKey, epoch, ctx, triesLeft - 1) }, RESTORE_RETRY_MS)
        }
    }

    fun reset() {
        sessionEpoch++
        clearAnchor()
        busy = false
        following = false
    }

    /** 选中卡片正在随列表滚动 */
    fun isScrolling(): Boolean =
        following && lastMovedAt != 0L && SystemClock.uptimeMillis() - lastMovedAt < SETTLE_MS

    private fun clearAnchor() {
        anchorKey = null
        anchorBounds = null
        anchorNode = null
        showWhenStable = false
        hiddenByScroll = false
    }

    /**
     * 列表滚动时隐去选中框，并留意选中卡片何时停下。只刷新这一个节点，不重扫整页；
     * 停下后用卡片文字核对一次再显示，因为列表会把同一个控件复用给别的视频。
     */
    fun onContentMoved(ctx: ControlContext) {
        if (anchorNode == null || following) return
        lastMovedAt = SystemClock.uptimeMillis()
        following = true
        followStep(sessionEpoch, ctx)
    }

    /**
     * 刷新节点要等宿主主线程应答（最长 5 秒），必须放在后台：
     * 兼容悬浮窗持有焦点时，本应用主线程被拖住会直接触发"没有响应"。
     */
    private fun followStep(epoch: Long, ctx: ControlContext) {
        val node = anchorNode
        if (epoch != sessionEpoch || node == null) {
            following = false
            return
        }
        worker.post {
            val bounds = Rect()
            val alive = try {
                node.refresh() && node.isVisibleToUser
            } catch (_: Exception) {
                false
            }
            node.getBoundsInScreen(bounds)
            ctx.handler.post { onFollowResult(epoch, node, alive, bounds, ctx) }
        }
    }

    private fun onFollowResult(
        epoch: Long,
        node: AccessibilityNodeInfo,
        alive: Boolean,
        bounds: Rect,
        ctx: ControlContext,
    ) {
        if (epoch != sessionEpoch) {
            following = false
            return
        }
        if (node !== anchorNode) {
            // 等待期间换了选中项：继续跟随新的
            followStep(epoch, ctx)
            return
        }
        val previous = anchorBounds
        val now = SystemClock.uptimeMillis()
        val sameCard = alive && previous != null && bounds.width() == previous.width() &&
            kotlin.math.abs(bounds.top - previous.top) < ctx.screen.height() / 2
        if (!sameCard) {
            following = false
            hiddenByScroll = true
            ctx.overlays.parkHighlight()
            if (!busy) ctx.handler.postDelayed({ realign(epoch, ctx) }, SETTLE_MS)
            return
        }
        if (bounds != previous) {
            lastMovedAt = now
            anchorBounds = bounds
            if (kotlin.math.abs(bounds.top - previous.top) > MOVE_TOLERANCE_PX) {
                hiddenByScroll = true
                ctx.overlays.parkHighlight()
            } else {
                ctx.overlays.moveHighlight(bounds)
            }
        }
        if (now - lastMovedAt >= STABLE_MS) {
            if (showWhenStable) {
                showWhenStable = false
                hiddenByScroll = false
                ctx.overlays.highlight(bounds, HighlightStyle.CARD)
            } else if (hiddenByScroll) {
                following = false
                if (!busy) realign(epoch, ctx)
                return
            }
        }
        if (now - lastMovedAt < SETTLE_MS || now < followUntil) {
            ctx.handler.postDelayed({ followStep(epoch, ctx) }, FRAME_MS)
        } else {
            following = false
            if (!busy) realign(epoch, ctx)
        }
    }

    /** 滚动停下后核对选中项；卡片已不在屏幕上就取消选中，避免 A 打开别的视频 */
    private fun realign(epoch: Long, ctx: ControlContext) = NodeUtils.withTreeCache {
        realignSelection(epoch, ctx)
    }

    private fun realignSelection(epoch: Long, ctx: ControlContext) {
        if (epoch != sessionEpoch || busy || following) return
        val key = anchorKey ?: return
        val root = ctx.gestures.root ?: run {
            anchorBounds?.let { showSettled(it, ctx) }
            return
        }
        val cell = scanCells(root, ctx.screen).firstOrNull { keyOf(it) == key }
        if (cell == null) {
            Log.d(TAG, "选中的卡片不在屏幕上，取消选中")
            clearAnchor()
            ctx.overlays.clearHighlight()
        } else {
            anchorBounds = Rect(cell.bounds)
            anchorNode = cell.node
            showSettled(cell.bounds, ctx)
        }
    }

    private fun showSettled(bounds: Rect, ctx: ControlContext) {
        hiddenByScroll = false
        if (showWhenStable) {
            showWhenStable = false
            ctx.overlays.highlight(bounds, HighlightStyle.CARD)
        } else {
            ctx.overlays.settleHighlight(bounds)
        }
    }

    fun move(direction: Direction, ctx: ControlContext): Boolean =
        NodeUtils.withTreeCache { moveSelection(direction, ctx) }

    private fun moveSelection(direction: Direction, ctx: ControlContext): Boolean {
        if (busy) return true
        val root = ctx.gestures.root ?: return false
        val cells = scanCells(root, ctx.screen)
        if (cells.isEmpty()) return false

        val current = resolveAnchor(cells)
        if (current == null) {
            // 首次按键：选中可视区内最靠左上的卡片
            val first = cells
                .filter { isMostlyVisible(it.bounds, ctx.screen) }
                .minByOrNull { it.bounds.top * 3 + it.bounds.left }
                ?: cells.first()
            select(first, ctx)
            return true
        }

        val target = findNeighbor(cells, current, direction)
        if (target != null && isMostlyVisible(target.bounds, ctx.screen)) {
            select(target, ctx)
            return true
        }

        if (direction.dy != 0) {
            // 垂直方向到边缘：滚动后重新锚定并前进
            val currentKey = keyOf(current)
            ctx.overlays.parkHighlight()
            return scrollFeed(direction.dy, ctx) {
                stepAfterScroll(currentKey, direction, ctx)
            }
        }

        // 水平方向没有目标：保持原选中；框可能已自动隐去，重新亮出来让用户知道在哪
        select(current, ctx)
        return true
    }

    fun fastScroll(directionY: Int, ctx: ControlContext): Boolean {
        if (busy) return true
        clearAnchor()
        ctx.overlays.clearHighlight()
        return scrollFeed(directionY, ctx, distanceRatio = 0.7f, onSettled = null)
    }

    /** 打开选中卡片 */
    fun confirmSelected(pageKey: String, ctx: ControlContext): Boolean =
        NodeUtils.withTreeCache { openSelection(pageKey, ctx) }

    private fun openSelection(pageKey: String, ctx: ControlContext): Boolean {
        if (busy) return true
        val root = ctx.gestures.root ?: return false
        val cells = scanCells(root, ctx.screen)
        val current = resolveAnchor(cells) ?: run {
            ctx.showFeedback("先用方向键选中一个视频")
            return true
        }
        remember(pageKey, current)
        confirmedAt = SystemClock.uptimeMillis()
        if (NodeUtils.clickNode(current.node)) return true
        // 节点点击失败时按坐标轻点卡片中心
        val b = current.bounds
        val ok = ctx.gestures.tap(b.exactCenterX(), b.exactCenterY())
        if (!ok) ctx.showFeedback("打开视频失败", isError = true)
        return true
    }

    // ---------------- 内部 ----------------

    private fun scanCells(root: AccessibilityNodeInfo, screen: Rect): List<NodeSnapshot> {
        NodeUtils.preload(root)
        return GridScanner.scan(root, screen).cells.sortedWith(
            compareBy({ it.bounds.top }, { it.bounds.left })
        )
    }

    private fun keyOf(cell: NodeSnapshot): String {
        var texts = ""
        var numbers = ""
        NodeUtils.walk(cell.node) { snap ->
            if (snap.depth > 6 || texts.length > 48) return@walk false
            if (snap.text.length > 1) {
                if (isVolatileText(snap.text)) numbers += snap.text + "|" else texts += snap.text + "|"
            }
            true
        }
        return texts.ifEmpty { numbers }.take(48).ifEmpty { "${cell.bounds.width()}x${cell.bounds.height()}" }
    }

    private fun resolveAnchor(cells: List<NodeSnapshot>): NodeSnapshot? {
        val key = anchorKey
        if (key != null && key.isNotEmpty()) {
            cells.firstOrNull { keyOf(it) == key }?.let { return it }
        }
        val bounds = anchorBounds ?: return null
        var best: NodeSnapshot? = null
        var bestOverlap = 0L
        for (cell in cells) {
            val inter = Rect()
            if (inter.setIntersect(cell.bounds, bounds)) {
                val overlap = inter.width().toLong() * inter.height()
                if (overlap > bestOverlap) {
                    bestOverlap = overlap
                    best = cell
                }
            }
        }
        val boundsArea = bounds.width().toLong() * bounds.height()
        return if (best != null && boundsArea > 0 && bestOverlap * 100 / boundsArea > 30) best else null
    }

    private fun select(cell: NodeSnapshot, ctx: ControlContext, afterScroll: Boolean = false) {
        anchorKey = keyOf(cell)
        anchorBounds = Rect(cell.bounds)
        anchorNode = cell.node
        hiddenByScroll = false
        showWhenStable = afterScroll
        if (afterScroll) lastMovedAt = SystemClock.uptimeMillis()
        else ctx.overlays.highlight(cell.bounds, HighlightStyle.CARD)
        // 选中框显示期间就开始跟随，不必等宿主的事件（系统会合并、延迟派发）
        followUntil = SystemClock.uptimeMillis() + FOLLOW_AFTER_SELECT_MS
        onContentMoved(ctx)
    }

    private fun findNeighbor(
        cells: List<NodeSnapshot>,
        current: NodeSnapshot,
        direction: Direction,
    ): NodeSnapshot? {
        val others = cells.filter { it !== current }
        return neighborIndex(others.map { ControllerGuide.box(it.bounds) }, ControllerGuide.box(current.bounds), direction)
            ?.let { others[it] }
    }

    private fun isMostlyVisible(bounds: Rect, screen: Rect): Boolean {
        val safe = Rect(
            screen.left,
            screen.top + (screen.height() * 0.05f).toInt(),
            screen.right,
            screen.bottom - (screen.height() * 0.06f).toInt(),
        )
        // 读到的边界已按屏幕裁过：整行宽的卡片扁成一条，说明下半截还在屏幕外
        if (bounds.width() > screen.width() * 0.85f && bounds.bottom > safe.bottom &&
            bounds.height() < bounds.width() * 0.45f
        ) return false
        val inter = Rect()
        if (!inter.setIntersect(bounds, safe)) return false
        return inter.height() >= bounds.height() * 0.66f
    }

    private fun stepAfterScroll(prevKey: String, direction: Direction, ctx: ControlContext) =
        NodeUtils.withTreeCache {
            selectAfterScroll(prevKey, direction, ctx)
            // 高卡片可能只露出一截：再滚一点让它完整露出来
            val selected = anchorBounds
            if (selected != null && !isMostlyVisible(selected, ctx.screen)) {
                val key = anchorKey.orEmpty()
                scrollFeed(direction.dy, ctx, distanceRatio = 0.25f) { reselect(key, ctx) }
            }
        }

    private fun reselect(key: String, ctx: ControlContext) = NodeUtils.withTreeCache {
        val cells = ctx.gestures.root?.let { scanCells(it, ctx.screen) }.orEmpty()
        cells.firstOrNull { keyOf(it) == key }?.let { select(it, ctx, afterScroll = true) }
    }

    private fun selectAfterScroll(prevKey: String, direction: Direction, ctx: ControlContext) {
        val root = ctx.gestures.root ?: return
        val cells = scanCells(root, ctx.screen)
        if (cells.isEmpty()) return
        val prev = cells.firstOrNull { keyOf(it) == prevKey }
        if (prev != null) {
            anchorKey = prevKey
            anchorBounds = Rect(prev.bounds)
            anchorNode = prev.node
            val target = findNeighbor(cells, prev, direction)
            if (target != null) {
                select(target, ctx, afterScroll = true)
                return
            }
            select(prev, ctx, afterScroll = true)
            return
        }
        // 原卡片已滚出屏幕：选中滚动方向一侧进入屏幕的卡片
        val visible = cells.filter { isMostlyVisible(it.bounds, ctx.screen) }
        val target = if (direction.dy > 0) {
            visible.maxByOrNull { it.bounds.top }
        } else {
            visible.minByOrNull { it.bounds.top }
        } ?: cells.first()
        select(target, ctx, afterScroll = true)
    }

    private fun scrollFeed(
        directionY: Int,
        ctx: ControlContext,
        distanceRatio: Float = 0.45f,
        onSettled: (() -> Unit)? = { },
    ): Boolean {
        val root = ctx.gestures.root
        val scrollable = root?.let { NodeUtils.findLargestScrollable(it) }
        val area = scrollable?.bounds?.takeIf { it.height() > ctx.screen.height() * 0.3f } ?: ctx.screen
        // 从区域中部开始滑，避免顶部下拉刷新/底部导航栏
        val x = area.centerX().toFloat()
        val travel = (area.height() * distanceRatio).coerceAtMost(area.height() * 0.72f)
        val centerY = area.centerY().toFloat()
        val fromY: Float
        val toY: Float
        if (directionY > 0) {
            fromY = (centerY + travel / 2).coerceAtMost(area.bottom - area.height() * 0.08f)
            toY = fromY - travel
        } else {
            fromY = (centerY - travel / 2).coerceAtLeast(area.top + area.height() * 0.08f)
            toY = fromY + travel
        }
        val callbackEpoch = sessionEpoch
        busy = true
        val ok = ctx.gestures.swipe(x, fromY, x, toY, durationMs = 400L) {
            val settle = Runnable {
                if (callbackEpoch != sessionEpoch) return@Runnable
                busy = false
                onSettled?.invoke()
            }
            ctx.handler.postDelayed(settle, 180L)
        }
        if (!ok) busy = false
        return ok
    }

    companion object {
        /** 播放量、时长、倒计时：看完返回或卡片自动播放时会变，不能用来认卡片 */
        internal fun isVolatileText(text: String): Boolean = VOLATILE_TEXT.matches(text)

        private val VOLATILE_TEXT = Regex("[\\d\\s:：.,/%+\\-万亿千wWkK]+")

        /**
         * 方向邻居查找：
         * 优先选择在垂直（或水平）方向上有投影重叠的最近卡片，其次放宽为该方向上评分最优者
         */
        internal fun neighborIndex(boxes: List<ControllerGuide.Box>, cur: ControllerGuide.Box, direction: Direction): Int? {
            var bestAligned: Int? = null
            var bestAlignedScore = Float.MAX_VALUE
            var bestAny: Int? = null
            var bestAnyScore = Float.MAX_VALUE

            boxes.forEachIndexed { index, b ->
                if (b == cur) return@forEachIndexed
                val dx = b.centerX - cur.centerX
                val dy = b.centerY - cur.centerY
                val inDirection = when (direction) {
                    Direction.UP -> dy < -10
                    Direction.DOWN -> dy > 10
                    Direction.LEFT -> dx < -10
                    Direction.RIGHT -> dx > 10
                }
                if (!inDirection) return@forEachIndexed
                val overlapX = overlapLen(cur.left, cur.right, b.left, b.right)
                val narrower = minOf(cur.width, b.width)
                // 整行宽的卡片左右没有邻居，不能跳到上下行去
                if (direction.dx != 0 && overlapX * 2 > narrower) return@forEachIndexed

                val mainDist: Int
                val lateralDist: Int
                val aligned: Boolean
                if (direction.dy != 0) {
                    mainDist = kotlin.math.abs(dy)
                    // 整行宽的卡片正对着上下行的每一列
                    lateralDist = if (overlapX >= narrower * 0.9f) 0 else kotlin.math.abs(dx)
                    aligned = overlapX > cur.width * 0.3f
                } else {
                    mainDist = kotlin.math.abs(dx)
                    lateralDist = kotlin.math.abs(dy)
                    aligned = overlapLen(cur.top, cur.bottom, b.top, b.bottom) > minOf(cur.height, b.height) * 0.3f
                }
                val score = mainDist + lateralDist * 2.2f
                if (aligned && score < bestAlignedScore) {
                    bestAlignedScore = score
                    bestAligned = index
                }
                if (score < bestAnyScore) {
                    bestAnyScore = score
                    bestAny = index
                }
            }
            return bestAligned ?: bestAny
        }

        private fun overlapLen(a1: Int, a2: Int, b1: Int, b2: Int): Int =
            (minOf(a2, b2) - maxOf(a1, b1)).coerceAtLeast(0)

        private val worker by lazy {
            Handler(HandlerThread("grid-follow").apply { start() }.looper)
        }

        private const val TAG = "GridNavigator"
        private const val FRAME_MS = 50L
        private const val RESTORE_DELAY_MS = 80L
        private const val MAX_OPENED = 4
        private const val CONFIRM_CLICK_MS = 1500L

        /** 返回的瞬间页面常常读不到，慢的手机要一两秒，多试几次 */
        private const val RESTORE_TRIES = 8
        private const val RESTORE_RETRY_MS = 250L

        /** 小于这个位移当作布局微调，不隐去选中框 */
        private const val MOVE_TOLERANCE_PX = 4
        private const val SETTLE_MS = 220L

        /** 卡片这么久没动才显示选中框，避开滚动末尾的减速 */
        private const val STABLE_MS = 110L

        /** 与选中框的自动隐藏时间一致 */
        private const val FOLLOW_AFTER_SELECT_MS = 4000L
    }
}
