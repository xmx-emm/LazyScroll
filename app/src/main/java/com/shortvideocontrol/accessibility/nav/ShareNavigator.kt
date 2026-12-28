package com.shortvideocontrol.accessibility.nav

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot
import com.shortvideocontrol.accessibility.SharePanelScanner
import com.shortvideocontrol.accessibility.overlay.HighlightStyle
import com.shortvideocontrol.accessibility.router.ControlContext
import kotlin.math.abs

/**
 * 抖音分享面板导航：一行好友、一行功能，勾选好友后多出「发送」按钮。
 * 左右在行内移动（到边缘自动翻），上下换行。
 * 勾选好友不会直接发出，发送必须落在「发送」按钮上再按一次确认。
 */
class ShareNavigator {

    private class Item(val snap: NodeSnapshot, val label: String)
    /** [items] 是能完整看到的，[all] 还包括边缘露出一截的 */
    private class Row(val list: NodeSnapshot?, val items: List<Item>, val all: List<Item> = items) {
        val isSend: Boolean get() = list == null
    }

    private var selectedLabel: String? = null
    private var selectedBounds: Rect? = null
    private var sendArmedAt = 0L
    private var busy = false
    private var epoch = 0L

    fun reset() {
        epoch++
        selectedLabel = null
        selectedBounds = null
        sendArmedAt = 0L
        busy = false
    }

    fun move(dx: Int, dy: Int, ctx: ControlContext): Boolean = NodeUtils.withTreeCache {
        if (!busy) moveSelection(dx, dy, ctx)
        true
    }

    private fun moveSelection(dx: Int, dy: Int, ctx: ControlContext) {
        val rows = readRows(ctx)
        if (rows.isEmpty()) {
            ctx.showFeedback("没找到可选的分享项", isError = true)
            return
        }
        val (rowIndex, itemIndex) = locate(rows) ?: run {
            select(rows.first().items.first(), ctx)
            return
        }
        val row = rows[rowIndex]
        if (dy != 0) {
            val target = rows.getOrNull(rowIndex + dy)
            val centerX = row.items[itemIndex].snap.bounds.centerX()
            select(target?.items?.minByOrNull { abs(it.snap.bounds.centerX() - centerX) } ?: row.items[itemIndex], ctx)
            if (target?.isSend == true) sendArmedAt = SystemClock.uptimeMillis()
            return
        }
        row.items.getOrNull(itemIndex + dx)?.let {
            select(it, ctx)
            return
        }
        scrollRow(row, rowIndex, row.items[itemIndex], dx, ctx)
    }

    private fun scrollRow(row: Row, rowIndex: Int, from: Item, dx: Int, ctx: ControlContext) {
        val action = if (dx > 0) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (row.list?.node?.performAction(action) != true) {
            select(from, ctx)
            return
        }
        // 边缘露出一截的就是下一项；翻页后它可能停在另一侧边缘，按名字找回来
        val peeking = row.all.getOrNull(row.all.indexOfFirst { it.label == from.label } + dx)?.label
        busy = true
        ctx.overlays.clearHighlight()
        after(SCROLL_SETTLE_MS, ctx) {
            val scrolled = readRows(ctx).getOrNull(rowIndex) ?: return@after
            val items = scrolled.items
            val index = items.indexOfFirst { it.label == from.label }
            val next = scrolled.all.firstOrNull { peeking != null && it.label == peeking }
                ?: if (index >= 0) items.getOrNull(index + dx) ?: items[index]
            else if (dx > 0) items.first() else items.last()
            select(next, ctx)
        }
    }

    fun confirm(ctx: ControlContext): Boolean = NodeUtils.withTreeCache {
        if (!busy) confirmSelection(ctx)
        true
    }

    private fun confirmSelection(ctx: ControlContext) {
        val rows = readRows(ctx)
        val (rowIndex, itemIndex) = locate(rows) ?: run {
            ctx.showFeedback("先用方向键选一个")
            return
        }
        val row = rows[rowIndex]
        val item = row.items[itemIndex]
        if (row.isSend) {
            // 刚勾选好友时焦点会自动跳到这里，连按 A 不能直接发出去
            if (SystemClock.uptimeMillis() - sendArmedAt < SEND_GUARD_MS) return
            val ok = NodeUtils.clickNode(item.snap.node)
            ctx.showFeedback(if (ok) "已点「${item.label}」" else "发送按钮点击失败", isError = !ok)
            ctx.overlays.clearHighlight()
            ctx.invalidatePageCache()
            return
        }
        if (!NodeUtils.clickNode(item.snap.node)) {
            ctx.showFeedback("「${item.label}」点击失败", isError = true)
            return
        }
        busy = true
        after(TICK_SETTLE_MS, ctx) {
            val send = readRows(ctx).firstOrNull { it.isSend }?.items?.firstOrNull()
            if (send == null) {
                // 打开了别的页面，或取消了勾选
                ctx.invalidatePageCache()
                return@after
            }
            select(send, ctx)
            sendArmedAt = SystemClock.uptimeMillis()
            ctx.showFeedback("再按 ${ctx.keyLabel(GamepadCommand.CONFIRM)} 发送，按上继续选好友")
        }
    }

    private fun after(delayMs: Long, ctx: ControlContext, action: () -> Unit) {
        val startedEpoch = epoch
        ctx.handler.postDelayed({
            if (startedEpoch != epoch) return@postDelayed
            busy = false
            NodeUtils.withTreeCache(action)
        }, delayMs)
    }

    private fun select(item: Item, ctx: ControlContext) {
        selectedLabel = item.label
        selectedBounds = Rect(item.snap.bounds)
        ctx.overlays.highlight(item.snap.bounds, HighlightStyle.COMMENT)
    }

    private fun locate(rows: List<Row>): Pair<Int, Int>? {
        val bounds = selectedBounds ?: return null
        var best: Pair<Int, Int>? = null
        var bestScore = Int.MAX_VALUE
        rows.forEachIndexed { r, row ->
            row.items.forEachIndexed { i, item ->
                val b = item.snap.bounds
                val distance = abs(b.centerX() - bounds.centerX()) + abs(b.centerY() - bounds.centerY())
                // 面板高度会随勾选变化，文字相同优先于位置接近
                val score = if (item.label == selectedLabel) distance / 4 else distance + LABEL_MISMATCH
                if (score < bestScore) {
                    bestScore = score
                    best = r to i
                }
            }
        }
        return best.takeIf { bestScore < LABEL_MISMATCH + bounds.width() / 2 }
    }

    private fun readRows(ctx: ControlContext): List<Row> {
        val root = ctx.gestures.root ?: return emptyList()
        val panel = SharePanelScanner.detect(root, ctx.screen)?.bounds ?: return emptyList()
        val rows = mutableListOf<Row>()
        val sends = mutableListOf<Item>()
        NodeUtils.walk(root) { snap ->
            val b = snap.bounds
            if (b.isEmpty || !snap.node.isVisibleToUser) return@walk true
            if (snap.scrollable && b.top >= panel.top && b.height() < ctx.screen.height() * 0.3f) {
                readRow(snap)?.let { rows += it }
                return@walk false
            }
            if (snap.clickable && b.top >= panel.top) {
                val label = labelOf(snap)
                if (isSendLabel(label)) {
                    sends += Item(snap, label)
                    return@walk false
                }
            }
            true
        }
        rows.sortBy { it.list!!.bounds.top }
        if (sends.isNotEmpty()) rows += Row(null, sends.sortedBy { it.snap.bounds.left })
        // 只记数量，好友名字不进日志
        Log.d(TAG, "分享面板 各行=${rows.map { it.all.size }} 发送按钮=${sends.size}")
        return rows
    }

    private fun readRow(list: NodeSnapshot): Row? {
        val items = mutableListOf<Item>()
        NodeUtils.walk(list.node) { snap ->
            if (snap.depth == 0) return@walk true
            if (snap.clickable && !snap.bounds.isEmpty) items += Item(snap, labelOf(snap))
            false
        }
        // 右边缘只露出一截的先不选，继续向右会翻出来
        val full = items.maxOfOrNull { it.snap.bounds.width() } ?: return null
        items.sortBy { it.snap.bounds.left }
        return Row(list, items.filter { it.snap.bounds.width() >= full * 0.7f }, items)
    }

    private fun labelOf(item: NodeSnapshot): String =
        item.label.ifEmpty { NodeUtils.findFirst(item.node) { it.text.isNotBlank() }?.text.orEmpty() }.trim()

    companion object {
        private const val TAG = "ShareNavigator"
        private const val SCROLL_SETTLE_MS = 350L
        private const val TICK_SETTLE_MS = 600L
        private const val SEND_GUARD_MS = 800L
        private const val LABEL_MISMATCH = 10_000

        private val SEND_LABEL = Regex("^(私信|分别|确认|立即)?发送([（(]\\d+[）)])?([，,]?按钮)?$|^建群并发送.*")

        internal fun isSendLabel(label: String): Boolean = SEND_LABEL.matches(label.trim())
    }
}
