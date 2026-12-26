package com.shortvideocontrol.accessibility.overlay

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.CommentScanner
import com.shortvideocontrol.accessibility.DefaultTapPositions
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.GridScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.RailScanner
import com.shortvideocontrol.accessibility.SharePanelScanner
import com.shortvideocontrol.config.CustomControlPoint

/**
 * 从节点树、校准坐标和选中项收集引导锚点。
 * 比例/合并逻辑是纯函数，便于 JVM 测试。
 */
object ControllerGuideAnchors {

    data class Collected(
        val anchors: Map<GamepadCommand, ControllerGuide.Box>,
        val extras: List<ControllerGuide.ExtraAnchor>,
    )

    fun mergeVideoTargets(
        screen: ControllerGuide.Box,
        nodeBounds: Map<GamepadCommand, ControllerGuide.Box>,
        calibrated: Map<GamepadCommand, Pair<Float, Float>>,
        densityScale: Float = 1f,
    ): Map<GamepadCommand, ControllerGuide.Box> {
        val out = mutableMapOf<GamepadCommand, ControllerGuide.Box>()
        val commands = listOf(
            GamepadCommand.LIKE,
            GamepadCommand.OPEN_COMMENTS,
            GamepadCommand.COLLECT,
            GamepadCommand.SHARE,
            GamepadCommand.FOLLOW,
        )
        for (command in commands) {
            val node = nodeBounds[command]
            if (node != null && !node.isEmpty) {
                out[command] = node
                continue
            }
            val cal = calibrated[command]
            if (cal != null) {
                out[command] = ControllerGuide.ratioRect(
                    screen,
                    cal.first,
                    cal.second,
                    ControllerGuide.toPixels(48, densityScale),
                )
                continue
            }
            if (command == GamepadCommand.FOLLOW) continue
            val def = DefaultTapPositions.get(command) ?: continue
            out[command] = ControllerGuide.ratioRect(
                screen,
                def.x,
                def.y,
                ControllerGuide.toPixels(48, densityScale),
            )
        }
        return out
    }

    fun railNodeBounds(rail: RailScanner.RailButtons): Map<GamepadCommand, ControllerGuide.Box> {
        val out = mutableMapOf<GamepadCommand, ControllerGuide.Box>()
        rail.like?.let { out[GamepadCommand.LIKE] = ControllerGuide.box(it.bounds) }
        rail.comment?.let { out[GamepadCommand.OPEN_COMMENTS] = ControllerGuide.box(it.bounds) }
        rail.collect?.let { out[GamepadCommand.COLLECT] = ControllerGuide.box(it.bounds) }
        rail.share?.let { out[GamepadCommand.SHARE] = ControllerGuide.box(it.bounds) }
        rail.follow?.let { out[GamepadCommand.FOLLOW] = ControllerGuide.box(it.bounds) }
        return out
    }

    fun firstVisibleCard(
        cells: List<ControllerGuide.Box>,
        screen: ControllerGuide.Box,
    ): ControllerGuide.Box? {
        if (screen.isEmpty) return null
        val insetTop = screen.top + (screen.height * 0.05f).toInt()
        val insetBottom = screen.bottom - (screen.height * 0.06f).toInt()
        val visible = cells.filter { bounds ->
            val overlapH = minOf(bounds.bottom, insetBottom) - maxOf(bounds.top, insetTop)
            val overlapW = minOf(bounds.right, screen.right) - maxOf(bounds.left, screen.left)
            overlapH > 0 && overlapW > 0 && overlapH >= bounds.height * 0.66f
        }
        return visible.minByOrNull { it.top * 3 + it.left }
    }

    fun extraAnchors(
        points: List<CustomControlPoint>,
        screen: ControllerGuide.Box,
        densityScale: Float = 1f,
    ): List<ControllerGuide.ExtraAnchor> {
        if (screen.isEmpty) return emptyList()
        return points.mapNotNull { point ->
            val keys = ControllerGuide.extraKeys(point.boundKeyCode) ?: return@mapNotNull null
            ControllerGuide.ExtraAnchor(
                keys = keys,
                action = point.name.ifBlank { point.gestureType.displayName },
                target = ControllerGuide.ratioRect(
                    screen,
                    point.xRatio,
                    point.yRatio,
                    ControllerGuide.toPixels(48, densityScale),
                ),
            )
        }
    }

    fun collect(
        mode: ControllerLegend.Mode,
        page: PageContext,
        screen: Rect,
        root: AccessibilityNodeInfo?,
        calibrated: Map<GamepadCommand, Pair<Float, Float>>,
        customPoints: List<CustomControlPoint>,
        selection: Rect?,
        densityScale: Float = 1f,
    ): Collected {
        val screenBox = ControllerGuide.box(screen)
        val anchors = mutableMapOf<GamepadCommand, ControllerGuide.Box>()
        when (mode) {
            ControllerLegend.Mode.VIDEO -> {
                val rail = if (root != null) RailScanner.scan(root, screen) else RailScanner.RailButtons()
                anchors.putAll(
                    mergeVideoTargets(screenBox, railNodeBounds(rail), calibrated, densityScale),
                )
            }
            ControllerLegend.Mode.CONSENT -> {
                page.actionBounds?.takeIf { !it.isEmpty }?.let {
                    anchors[GamepadCommand.CONFIRM] = ControllerGuide.box(it)
                }
            }
            ControllerLegend.Mode.GRID -> {
                val card = selection?.takeIf { !it.isEmpty }?.let { ControllerGuide.box(it) }
                    ?: firstVisibleFromGrid(root, screen)
                if (card != null) {
                    anchors[GamepadCommand.NAV_UP] = card
                    anchors[GamepadCommand.NAV_DOWN] = card
                    anchors[GamepadCommand.NAV_LEFT] = card
                    anchors[GamepadCommand.NAV_RIGHT] = card
                    anchors[GamepadCommand.CONFIRM] = card
                }
            }
            ControllerLegend.Mode.COMMENT -> {
                val comment = selection?.takeIf { !it.isEmpty }?.let { ControllerGuide.box(it) }
                    ?: firstVisibleComment(root, page)
                if (comment != null) {
                    anchors[GamepadCommand.NAV_UP] = comment
                    anchors[GamepadCommand.NAV_DOWN] = comment
                    anchors[GamepadCommand.CONFIRM] = comment
                    anchors[GamepadCommand.LIKE] = comment
                }
                closeButton(root, page.commentPanel?.bounds)?.let {
                    anchors[GamepadCommand.BACK] = it
                    anchors[GamepadCommand.OPEN_COMMENTS] = it
                }
            }
            ControllerLegend.Mode.DETAIL -> {
                if (root != null) {
                    labeledButton(root, screen, listOf("点赞", "已点赞"))?.let {
                        anchors[GamepadCommand.LIKE] = it
                    }
                    labeledButton(root, screen, listOf("收藏", "已收藏"))?.let {
                        anchors[GamepadCommand.COLLECT] = it
                    }
                    labeledButton(root, screen, listOf("分享", "转发"))?.let {
                        anchors[GamepadCommand.SHARE] = it
                    }
                    labeledButton(root, screen, listOf("关注", "+ 关注", "＋关注"))?.let {
                        anchors[GamepadCommand.FOLLOW] = it
                    }
                    commentTab(root, screen)?.let {
                        anchors[GamepadCommand.OPEN_COMMENTS] = it
                    }
                }
            }
            ControllerLegend.Mode.SHARE -> {
                if (root != null) {
                    val panel = SharePanelScanner.detect(root, screen)
                    val close = panel?.close?.bounds
                        ?: panel?.let { SharePanelScanner.findCloseButton(root, it.bounds)?.bounds }
                    if (close != null && !close.isEmpty) {
                        val box = ControllerGuide.box(close)
                        anchors[GamepadCommand.BACK] = box
                        anchors[GamepadCommand.SHARE] = box
                    }
                }
            }
            ControllerLegend.Mode.FEED -> {
                page.actionBounds?.takeIf { !it.isEmpty }?.let {
                    anchors[GamepadCommand.CONFIRM] = ControllerGuide.box(it)
                }
            }
        }
        return Collected(anchors, extraAnchors(customPoints, screenBox, densityScale))
    }

    private fun firstVisibleFromGrid(
        root: AccessibilityNodeInfo?,
        screen: Rect,
    ): ControllerGuide.Box? {
        if (root == null) return null
        val cells = GridScanner.scan(root, screen).cells.map { ControllerGuide.box(it.bounds) }
        return firstVisibleCard(cells, ControllerGuide.box(screen))
    }

    private fun firstVisibleComment(
        root: AccessibilityNodeInfo?,
        page: PageContext,
    ): ControllerGuide.Box? {
        val panel = page.commentPanel ?: return null
        if (root == null) return null
        val items = CommentScanner.listItems(root, panel)
        val viewport = panel.listViewport
        return items.firstOrNull { item ->
            val inter = Rect()
            inter.setIntersect(item.bounds, viewport) && inter.height() >= item.bounds.height() * 0.4f
        }?.bounds?.let { ControllerGuide.box(it) }
    }

    private fun closeButton(
        root: AccessibilityNodeInfo?,
        panel: Rect?,
    ): ControllerGuide.Box? {
        if (root == null || panel == null || panel.isEmpty) return null
        return CommentScanner.findCloseButton(root, panel)?.bounds?.let { ControllerGuide.box(it) }
    }

    private fun labeledButton(
        root: AccessibilityNodeInfo,
        screen: Rect,
        keywords: List<String>,
    ): ControllerGuide.Box? {
        val snap = NodeUtils.findFirst(root) { candidate ->
            !candidate.bounds.isEmpty &&
                candidate.bounds.width() < screen.width() * 0.3f &&
                keywords.any { kw ->
                    candidate.text.trim() == kw || candidate.desc.trim() == kw
                } &&
                NodeUtils.hasClickableSelfOrAncestor(candidate.node)
        }
        return snap?.bounds?.let { ControllerGuide.box(it) }
    }

    private fun commentTab(root: AccessibilityNodeInfo, screen: Rect): ControllerGuide.Box? {
        val upperHalf = Rect(
            screen.left,
            screen.top,
            screen.right,
            screen.top + (screen.height() * 0.6f).toInt(),
        )
        val snap = NodeUtils.findFirst(root) { candidate ->
            !candidate.bounds.isEmpty &&
                upperHalf.contains(candidate.bounds.centerX(), candidate.bounds.centerY()) &&
                candidate.bounds.width() < screen.width() * 0.4f &&
                candidate.text.trim().matches(COMMENT_TAB_REGEX) &&
                NodeUtils.hasClickableSelfOrAncestor(candidate.node)
        }
        return snap?.bounds?.let { ControllerGuide.box(it) }
    }

    private val COMMENT_TAB_REGEX = Regex("^评论\\s*[\\d.,]*[万wW+]*$")
}
