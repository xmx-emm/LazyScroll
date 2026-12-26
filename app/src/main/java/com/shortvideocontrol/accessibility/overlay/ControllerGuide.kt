package com.shortvideocontrol.accessibility.overlay

import android.graphics.Rect
import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import kotlin.math.roundToInt

/**
 * 把当前页可执行的手柄动作贴到对应 UI 锚点旁。
 * 纯函数：叠加层与 JVM 测试共用。几何用 [Box]，避免 android.graphics.Rect 在 JVM 单测里是桩。
 */
object ControllerGuide {

    data class Box(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val isEmpty: Boolean get() = width <= 0 || height <= 0
        fun exactCenterX(): Float = (left + right) / 2f
        fun exactCenterY(): Float = (top + bottom) / 2f
    }

    fun box(rect: Rect): Box = Box(rect.left, rect.top, rect.right, rect.bottom)

    data class Callout(
        val keys: String,
        val action: String,
        val target: Box,
        val badge: Box,
    )

    data class ExtraAnchor(
        val keys: String,
        val action: String,
        val target: Box,
    )

    enum class Fallback {
        NONE,
        LEFT_EDGE,
        CENTER,
        BOTTOM_LEFT,
        PLAYER,
    }

    data class ActionSpec(
        val commands: List<GamepadCommand>,
        val action: String,
        val fallback: Fallback = Fallback.NONE,
    )

    // Geometry inputs are dp; callers supply density × HUD scale before placing on screen.
    const val BADGE_HEIGHT_DP = 36
    const val GAP_DP = 8
    const val CHAR_WIDTH_DP = 12
    const val BADGE_HORIZONTAL_PADDING_DP = 28
    const val BADGE_MIN_WIDTH_DP = 72
    const val BADGE_MAX_WIDTH_DP = 280

    fun actionsFor(mode: ControllerLegend.Mode): List<ActionSpec> = when (mode) {
        ControllerLegend.Mode.CONSENT -> listOf(
            ActionSpec(listOf(GamepadCommand.CONFIRM), "同意"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回", Fallback.BOTTOM_LEFT),
        )
        ControllerLegend.Mode.COMMENT -> listOf(
            ActionSpec(
                listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN),
                "选评论",
                Fallback.LEFT_EDGE,
            ),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "展开回复"),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞评论"),
            ActionSpec(
                listOf(GamepadCommand.BACK, GamepadCommand.OPEN_COMMENTS),
                "关闭评论",
            ),
            ActionSpec(
                listOf(GamepadCommand.FAST_SCROLL_UP, GamepadCommand.FAST_SCROLL_DOWN),
                "整屏快翻",
                Fallback.LEFT_EDGE,
            ),
        )
        ControllerLegend.Mode.SHARE -> listOf(
            ActionSpec(
                listOf(GamepadCommand.BACK, GamepadCommand.SHARE),
                "关闭分享",
                Fallback.BOTTOM_LEFT,
            ),
        )
        ControllerLegend.Mode.DETAIL -> listOf(
            ActionSpec(
                listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN),
                "滚动页面",
                Fallback.LEFT_EDGE,
            ),
            ActionSpec(
                listOf(GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE),
                "播放/暂停",
                Fallback.PLAYER,
            ),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞"),
            ActionSpec(listOf(GamepadCommand.COLLECT), "收藏"),
            ActionSpec(listOf(GamepadCommand.FOLLOW), "关注"),
            ActionSpec(listOf(GamepadCommand.SHARE), "分享"),
            ActionSpec(listOf(GamepadCommand.OPEN_COMMENTS), "打开评论"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回", Fallback.BOTTOM_LEFT),
        )
        ControllerLegend.Mode.VIDEO -> listOf(
            ActionSpec(
                listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN),
                "切视频",
                Fallback.LEFT_EDGE,
            ),
            ActionSpec(
                listOf(GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE),
                "暂停/播放",
                Fallback.CENTER,
            ),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞"),
            ActionSpec(listOf(GamepadCommand.OPEN_COMMENTS), "评论"),
            ActionSpec(listOf(GamepadCommand.FOLLOW), "关注"),
            ActionSpec(listOf(GamepadCommand.COLLECT), "收藏"),
            ActionSpec(listOf(GamepadCommand.SHARE), "分享"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回", Fallback.BOTTOM_LEFT),
        )
        ControllerLegend.Mode.GRID -> listOf(
            ActionSpec(
                listOf(
                    GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN,
                    GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT,
                ),
                "选卡片",
            ),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "打开"),
            ActionSpec(
                listOf(GamepadCommand.FAST_SCROLL_UP, GamepadCommand.FAST_SCROLL_DOWN),
                "翻页",
                Fallback.LEFT_EDGE,
            ),
            ActionSpec(listOf(GamepadCommand.BACK), "返回", Fallback.BOTTOM_LEFT),
        )
        ControllerLegend.Mode.FEED -> listOf(
            ActionSpec(
                listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN),
                "滚动",
                Fallback.LEFT_EDGE,
            ),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "点击"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回", Fallback.BOTTOM_LEFT),
        )
    }

    fun place(
        mode: ControllerLegend.Mode,
        mappings: Map<Int, GamepadCommand>,
        screen: Box,
        anchors: Map<GamepadCommand, Box>,
        extras: List<ExtraAnchor> = emptyList(),
        densityScale: Float = 1f,
    ): List<Callout> {
        val scale = safeScale(densityScale)
        val gap = toPixels(GAP_DP, scale)
        val byCommand = mappings.entries.groupBy({ it.value }, { it.key })
        val placed = mutableListOf<Callout>()
        for (spec in actionsFor(mode)) {
            val keys = keysFor(spec.commands, byCommand) ?: continue
            val target = targetFor(spec, anchors, screen, scale) ?: continue
            placed += Callout(
                keys = keys,
                action = spec.action,
                target = target,
                badge = placeBadge(target, keys, spec.action, screen, scale),
            )
        }
        for (extra in extras) {
            if (extra.keys.isBlank() || extra.target.isEmpty) continue
            placed += Callout(
                keys = extra.keys,
                action = extra.action,
                target = extra.target,
                badge = placeBadge(extra.target, extra.keys, extra.action, screen, scale),
            )
        }
        return resolveCollisions(placed, screen, gap)
    }

    fun badgeWidth(
        keys: String,
        action: String,
        densityScale: Float = 1f,
        maxAvailableWidth: Int = Int.MAX_VALUE,
    ): Int {
        val scale = safeScale(densityScale)
        val chars = keys.length + 1 + action.length
        val maxWidth = minOf(toPixels(BADGE_MAX_WIDTH_DP, scale), maxAvailableWidth).coerceAtLeast(1)
        val minWidth = minOf(toPixels(BADGE_MIN_WIDTH_DP, scale), maxWidth)
        val desired = toPixels(BADGE_HORIZONTAL_PADDING_DP + chars * CHAR_WIDTH_DP, scale)
        return desired.coerceIn(minWidth, maxWidth)
    }

    fun fallbackRect(screen: Box, fallback: Fallback, densityScale: Float = 1f): Box? {
        if (screen.isEmpty) return null
        val scale = safeScale(densityScale)
        return when (fallback) {
            Fallback.NONE -> null
            Fallback.LEFT_EDGE -> ratioRect(screen, 0.12f, 0.50f, toPixels(72, scale))
            Fallback.CENTER -> ratioRect(screen, 0.50f, 0.42f, toPixels(56, scale))
            Fallback.BOTTOM_LEFT -> ratioRect(screen, 0.12f, 0.88f, toPixels(56, scale))
            Fallback.PLAYER -> ratioRect(screen, 0.50f, 0.16f, toPixels(72, scale))
        }
    }

    fun toPixels(dp: Int, densityScale: Float): Int =
        (dp * safeScale(densityScale)).roundToInt().coerceAtLeast(1)

    private fun safeScale(scale: Float): Float =
        scale.takeIf { it.isFinite() && it > 0f } ?: 1f

    fun ratioRect(screen: Box, xRatio: Float, yRatio: Float, size: Int): Box {
        val cx = screen.left + (screen.width * xRatio).toInt()
        val cy = screen.top + (screen.height * yRatio).toInt()
        val half = (size / 2).coerceAtLeast(8)
        return Box(cx - half, cy - half, cx + half, cy + half)
    }

    fun keysFor(
        commands: List<GamepadCommand>,
        byCommand: Map<GamepadCommand, List<Int>>,
    ): String? {
        val codes = commands.flatMap { byCommand[it].orEmpty() }
        val labels = ControllerLegend.preferredLabels(codes, limit = 4).toMutableList()
        val isNav = commands.any {
            it == GamepadCommand.NAV_UP || it == GamepadCommand.NAV_DOWN ||
                it == GamepadCommand.NAV_LEFT || it == GamepadCommand.NAV_RIGHT
        }
        if (isNav && "左摇杆" !in labels) {
            labels.add(0, "左摇杆")
        }
        if (commands.any {
                it == GamepadCommand.FAST_SCROLL_UP || it == GamepadCommand.FAST_SCROLL_DOWN
            } && labels.isNotEmpty() && "右摇杆" !in labels
        ) {
            labels.add("右摇杆")
        }
        if (labels.isEmpty()) return null
        return labels.joinToString(" / ")
    }

    fun extraKeys(boundKeyCode: Int?): String? {
        val code = boundKeyCode ?: return null
        return ControllerLegend.compactName(code).takeIf { it.isNotEmpty() }
            ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    }

    private fun targetFor(
        spec: ActionSpec,
        anchors: Map<GamepadCommand, Box>,
        screen: Box,
        densityScale: Float,
    ): Box? {
        for (command in spec.commands) {
            val found = anchors[command]
            if (found != null && !found.isEmpty) return found
        }
        return fallbackRect(screen, spec.fallback, densityScale)
    }

    internal fun placeBadge(
        target: Box,
        keys: String,
        action: String,
        screen: Box,
        densityScale: Float,
    ): Box {
        val gap = toPixels(GAP_DP, densityScale)
        val badgeHeight = toPixels(BADGE_HEIGHT_DP, densityScale)
        val availableWidth = (screen.width - gap * 2).coerceAtLeast(1)
        val width = badgeWidth(keys, action, densityScale, availableWidth)
        val railLeft = screen.left + (screen.width * 0.70f).toInt()
        return if (target.centerX >= railLeft) {
            placeLeft(target, width, badgeHeight, gap, screen)
        } else {
            placeAbove(target, width, badgeHeight, gap, screen)
        }
    }

    private fun placeLeft(
        target: Box,
        width: Int,
        height: Int,
        gap: Int,
        screen: Box,
    ): Box {
        var left = target.left - gap - width
        if (left < screen.left + gap) {
            left = screen.left + gap
        }
        var top = target.centerY - height / 2
        top = top.coerceIn(screen.top + gap, (screen.bottom - gap - height).coerceAtLeast(screen.top + gap))
        return Box(left, top, left + width, top + height)
    }

    private fun placeAbove(
        target: Box,
        width: Int,
        height: Int,
        gap: Int,
        screen: Box,
    ): Box {
        var top = target.top - gap - height
        if (top < screen.top + gap) {
            top = target.bottom + gap
        }
        top = top.coerceIn(screen.top + gap, (screen.bottom - gap - height).coerceAtLeast(screen.top + gap))
        var left = target.centerX - width / 2
        left = left.coerceIn(screen.left + gap, (screen.right - gap - width).coerceAtLeast(screen.left + gap))
        return Box(left, top, left + width, top + height)
    }

    private fun resolveCollisions(
        callouts: List<Callout>,
        screen: Box,
        gap: Int,
    ): List<Callout> {
        if (callouts.size <= 1) return callouts
        val sorted = callouts.sortedBy { it.badge.top }.toMutableList()
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1].badge
            val cur = sorted[i]
            if (!overlaps(prev, cur.badge, gap)) continue
            val height = cur.badge.height
            var top = prev.bottom + gap
            val maxTop = screen.bottom - gap - height
            if (top > maxTop) {
                top = (prev.top - gap - height).coerceAtLeast(screen.top + gap)
            }
            top = top.coerceIn(screen.top + gap, maxTop.coerceAtLeast(screen.top + gap))
            sorted[i] = cur.copy(
                badge = Box(cur.badge.left, top, cur.badge.right, top + height),
            )
        }
        return sorted
    }

    private fun overlaps(a: Box, b: Box, gap: Int): Boolean {
        return a.left < b.right && a.right > b.left &&
            a.top < b.bottom + gap && a.bottom + gap > b.top
    }
}
