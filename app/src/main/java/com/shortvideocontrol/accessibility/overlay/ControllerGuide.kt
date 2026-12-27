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

    /** [showAction] 为 false 时只画按键：贴在图标按钮旁，图标本身已说明用途 */
    data class Callout(
        val keys: String,
        val action: String,
        val target: Box,
        val badge: Box,
        val showAction: Boolean = true,
    )

    data class ExtraAnchor(
        val keys: String,
        val action: String,
        val target: Box,
    )

    enum class Placement {
        /** 屏幕左侧的小列表：没有对应按钮的通用操作 */
        PANEL,

        /** 贴在对应按钮旁，只显示按键；找不到按钮就不显示 */
        BUTTON,

        /** 优先贴按钮，找不到按钮时放进列表 */
        BUTTON_OR_PANEL,
    }

    data class ActionSpec(
        val commands: List<GamepadCommand>,
        val action: String,
        val placement: Placement = Placement.PANEL,
    )

    // Geometry inputs are dp; callers supply density × HUD scale before placing on screen.
    const val TEXT_SIZE_DP = 10
    const val BADGE_HEIGHT_DP = 20
    const val BADGE_PADDING_DP = 6
    const val KEY_ACTION_GAP_DP = 5
    const val BUTTON_GAP_DP = 2
    const val ROW_GAP_DP = 4
    const val EDGE_DP = 8
    private const val PANEL_TOP_RATIO = 0.42f

    fun actionsFor(mode: ControllerLegend.Mode): List<ActionSpec> = when (mode) {
        ControllerLegend.Mode.CONSENT -> listOf(
            ActionSpec(listOf(GamepadCommand.CONFIRM), "同意", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.BACK), "返回"),
        )
        ControllerLegend.Mode.COMMENT -> listOf(
            ActionSpec(listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN), "选评论"),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "展开回复"),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞"),
            ActionSpec(listOf(GamepadCommand.FAST_SCROLL_UP, GamepadCommand.FAST_SCROLL_DOWN), "快翻"),
            ActionSpec(
                listOf(GamepadCommand.BACK, GamepadCommand.OPEN_COMMENTS),
                "关闭",
                Placement.BUTTON_OR_PANEL,
            ),
        )
        ControllerLegend.Mode.SHARE -> listOf(
            ActionSpec(
                listOf(GamepadCommand.BACK, GamepadCommand.SHARE),
                "关闭",
                Placement.BUTTON_OR_PANEL,
            ),
        )
        ControllerLegend.Mode.DETAIL -> listOf(
            ActionSpec(listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN), "滚动"),
            ActionSpec(listOf(GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE), "暂停"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回"),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.COLLECT), "收藏", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.FOLLOW), "关注", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.SHARE), "分享", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.OPEN_COMMENTS), "评论", Placement.BUTTON),
        )
        ControllerLegend.Mode.VIDEO -> listOf(
            ActionSpec(listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN), "切视频"),
            ActionSpec(listOf(GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE), "暂停"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回"),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.OPEN_COMMENTS), "评论", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.FOLLOW), "关注", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.COLLECT), "收藏", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.SHARE), "分享", Placement.BUTTON),
        )
        ControllerLegend.Mode.GRID -> listOf(
            ActionSpec(
                listOf(
                    GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN,
                    GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT,
                ),
                "选视频",
            ),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "打开"),
            ActionSpec(listOf(GamepadCommand.FAST_SCROLL_UP, GamepadCommand.FAST_SCROLL_DOWN), "翻页"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回"),
        )
        ControllerLegend.Mode.FEED -> listOf(
            ActionSpec(listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN), "滚动"),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "点击", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.BACK), "返回"),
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
        if (screen.isEmpty) return emptyList()
        val scale = safeScale(densityScale)
        val byCommand = mappings.entries.groupBy({ it.value }, { it.key })
        val onButtons = mutableListOf<Callout>()
        val panel = mutableListOf<Pair<String, String>>()
        for (spec in actionsFor(mode)) {
            val keys = keysFor(spec.commands, byCommand) ?: continue
            val target = spec.commands.firstNotNullOfOrNull { anchors[it]?.takeIf { box -> !box.isEmpty } }
            when {
                spec.placement != Placement.PANEL && target != null -> onButtons += Callout(
                    keys = keys,
                    action = spec.action,
                    target = target,
                    badge = placeBadge(target, badgeWidth(keys, "", scale), screen, scale),
                    showAction = false,
                )
                spec.placement != Placement.BUTTON -> panel += keys to spec.action
            }
        }
        for (extra in extras) {
            if (extra.keys.isBlank() || extra.target.isEmpty) continue
            onButtons += Callout(
                keys = extra.keys,
                action = extra.action,
                target = extra.target,
                badge = placeBadge(extra.target, badgeWidth(extra.keys, extra.action, scale), screen, scale),
            )
        }
        return placePanel(panel, screen, scale) +
            resolveCollisions(onButtons, screen, toPixels(ROW_GAP_DP, scale))
    }

    private fun placePanel(rows: List<Pair<String, String>>, screen: Box, scale: Float): List<Callout> {
        val edge = toPixels(EDGE_DP, scale)
        val height = toPixels(BADGE_HEIGHT_DP, scale)
        val step = height + toPixels(ROW_GAP_DP, scale)
        val lowest = (screen.bottom - edge - step * rows.size).coerceAtLeast(screen.top + edge)
        val top = (screen.top + (screen.height * PANEL_TOP_RATIO).toInt()).coerceAtMost(lowest)
        val left = screen.left + edge
        return rows.mapIndexed { index, (keys, action) ->
            val width = badgeWidth(keys, action, scale).coerceAtMost((screen.width - edge * 2).coerceAtLeast(1))
            val rowTop = top + step * index
            val box = Box(left, rowTop, left + width, rowTop + height)
            Callout(keys = keys, action = action, target = box, badge = box)
        }
    }

    /** 估算文字宽度：汉字和箭头按 1 个字宽，字母数字按 0.62。绘制时会按实测宽度收紧。 */
    fun badgeWidth(keys: String, action: String, densityScale: Float = 1f): Int {
        val scale = safeScale(densityScale)
        fun textWidth(text: String): Float =
            text.sumOf { if (it.code < 0x80) 0.62 else 1.0 }.toFloat() * TEXT_SIZE_DP
        val content = textWidth(keys) +
            if (action.isEmpty()) 0f else KEY_ACTION_GAP_DP + textWidth(action)
        return maxOf(
            ((BADGE_PADDING_DP * 2 + content) * scale).roundToInt(),
            toPixels(BADGE_HEIGHT_DP, scale),
        )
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

    /** 每个动作只给一个主按键；完整键位在帮助页查看。 */
    fun keysFor(
        commands: List<GamepadCommand>,
        byCommand: Map<GamepadCommand, List<Int>>,
    ): String? {
        val labels = ControllerLegend.preferredLabels(
            commands.flatMap { byCommand[it].orEmpty() },
            limit = Int.MAX_VALUE,
        )
        return when {
            commands.any { it in NAV_COMMANDS } ->
                labels.filter { it in ARROWS }.joinToString("").ifEmpty { "左摇杆" }
            commands.any { it in FAST_COMMANDS } ->
                labels.take(2).joinToString(" ").ifEmpty { null }
            else -> labels.firstOrNull()
        }
    }

    fun extraKeys(boundKeyCode: Int?): String? {
        val code = boundKeyCode ?: return null
        return ControllerLegend.compactName(code).takeIf { it.isNotEmpty() }
            ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    }

    /** 右侧按钮栏的标贴在按钮左边，其余按钮贴在上方。 */
    internal fun placeBadge(target: Box, width: Int, screen: Box, densityScale: Float): Box {
        val gap = toPixels(BUTTON_GAP_DP, densityScale)
        val edge = toPixels(EDGE_DP, densityScale)
        val height = toPixels(BADGE_HEIGHT_DP, densityScale)
        val railLeft = screen.left + (screen.width * 0.70f).toInt()
        val left: Int
        var top: Int
        if (target.centerX >= railLeft) {
            left = target.left - gap - width
            top = target.centerY - height / 2
        } else {
            left = target.centerX - width / 2
            top = target.top - gap - height
            if (top < screen.top + edge) top = target.bottom + gap
        }
        val clampedLeft = left.coerceIn(
            screen.left + edge,
            (screen.right - edge - width).coerceAtLeast(screen.left + edge),
        )
        top = top.coerceIn(
            screen.top + edge,
            (screen.bottom - edge - height).coerceAtLeast(screen.top + edge),
        )
        return Box(clampedLeft, top, clampedLeft + width, top + height)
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

    private val NAV_COMMANDS = setOf(
        GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN,
        GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT,
    )
    private val FAST_COMMANDS = setOf(GamepadCommand.FAST_SCROLL_UP, GamepadCommand.FAST_SCROLL_DOWN)
    private val ARROWS = setOf("↑", "↓", "←", "→")
}
