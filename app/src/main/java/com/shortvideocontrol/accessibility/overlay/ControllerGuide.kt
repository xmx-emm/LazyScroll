package com.shortvideocontrol.accessibility.overlay

import android.graphics.Rect
import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.KeyLabelStyle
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

    /** [showAction] 为 false 时只画按键小标：贴在图标按钮上，图标本身已说明用途 */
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
        /** 屏幕右侧的小列表：没有对应按钮的通用操作 */
        PANEL,

        /** 贴在对应按钮上，只显示按键；找不到按钮就不显示 */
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
    const val BADGE_HEIGHT_DP = 18
    const val BADGE_PADDING_DP = 6
    const val KEY_ACTION_GAP_DP = 5
    const val BUTTON_GAP_DP = 2
    const val ROW_GAP_DP = 3
    const val EDGE_DP = 8
    private const val PANEL_TOP_RATIO = 0.42f

    /** 图标上的按键小标 */
    const val KEY_TEXT_SIZE_DP = 9
    const val KEY_BADGE_HEIGHT_DP = 15
    const val KEY_BADGE_PADDING_DP = 4
    private const val KEY_EDGE_DP = 2

    /** 图标右上角相对按钮中心的横向偏移；按钮区域通常比图标宽，不能直接用右边界 */
    private const val ICON_CORNER_DP = 9
    private const val KEY_RAISE_DP = 4

    /** 右栏最上面的按钮之上还有作者头像，列表要再往上让开 */
    private const val AVATAR_CLEARANCE_DP = 80
    private const val RAIL_LEFT_RATIO = 0.70f

    /** 标题栏里的分享按钮虽然靠右，但不属于右栏 */
    private const val TITLE_BAR_RATIO = 0.16f

    /** 按钮横排在底部的页面（小红书视频）：列表底边放在作者那一行之上 */
    private const val BOTTOM_BAR_RATIO = 0.90f
    private const val BOTTOM_BAR_LEFT_RATIO = 0.30f
    private const val BOTTOM_BAR_PANEL_RATIO = 0.775f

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
        ControllerLegend.Mode.SHARE_PICK -> listOf(
            ActionSpec(listOf(
                    GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN,
                    GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT,
                ), "选择"),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "确定"),
            ActionSpec(listOf(GamepadCommand.BACK), "关闭", Placement.BUTTON_OR_PANEL),
        )
        ControllerLegend.Mode.COIN -> listOf(
            ActionSpec(listOf(GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT), "选数量"),
            ActionSpec(listOf(GamepadCommand.CONFIRM), "投币"),
            ActionSpec(listOf(GamepadCommand.BACK), "取消"),
        )
        ControllerLegend.Mode.DETAIL -> listOf(
            ActionSpec(listOf(GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN), "滚动"),
            ActionSpec(listOf(GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE), "暂停"),
            ActionSpec(listOf(GamepadCommand.BACK), "返回"),
            ActionSpec(listOf(GamepadCommand.LIKE), "点赞", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.COLLECT), "收藏", Placement.BUTTON),
            ActionSpec(listOf(GamepadCommand.COIN), "投币", Placement.BUTTON),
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
            ActionSpec(listOf(GamepadCommand.COIN), "投币", Placement.BUTTON),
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
        style: KeyLabelStyle = KeyLabelStyle.STANDARD,
    ): List<Callout> {
        if (screen.isEmpty) return emptyList()
        val scale = safeScale(densityScale)
        val byCommand = mappings.entries.groupBy({ it.value }, { it.key })
        val onButtons = mutableListOf<Callout>()
        val panel = mutableListOf<Pair<String, String>>()
        for (spec in actionsFor(mode)) {
            val keys = keysFor(spec.commands, byCommand, style) ?: continue
            val target = spec.commands.firstNotNullOfOrNull { anchors[it]?.takeIf { box -> !box.isEmpty } }
            when {
                spec.placement != Placement.PANEL && target != null -> {
                    val shortKeys = SHORT_KEYS[keys] ?: keys
                    onButtons += Callout(
                        keys = shortKeys,
                        action = spec.action,
                        target = target,
                        badge = placeKeyBadge(target, shortKeys, screen, scale),
                        showAction = false,
                    )
                }
                spec.placement != Placement.BUTTON -> panel += keys to spec.action
            }
        }
        for (extra in extras) {
            if (extra.keys.isBlank() || extra.target.isEmpty) continue
            onButtons += Callout(
                keys = extra.keys,
                action = extra.action,
                target = extra.target,
                badge = placeBadge(
                    extra.target,
                    badgeWidth(extra.keys, extra.action, scale),
                    toPixels(BADGE_HEIGHT_DP, scale),
                    screen,
                    scale,
                ),
            )
        }
        val railTop = if (mode != ControllerLegend.Mode.VIDEO) null else {
            onButtons.filter {
                !it.showAction && isInRail(it.target, screen) &&
                    it.target.centerY > screen.top + screen.height * TITLE_BAR_RATIO
            }.minOfOrNull { it.target.top }
        }
        val panelBottom = when {
            railTop == null -> null
            railTop > screen.top + screen.height * BOTTOM_BAR_PANEL_RATIO ->
                screen.top + (screen.height * BOTTOM_BAR_PANEL_RATIO).toInt()
            else -> railTop - toPixels(AVATAR_CLEARANCE_DP, scale)
        }
        return placePanel(panel, screen, scale, panelBottom) +
            resolveCollisions(onButtons, screen, toPixels(ROW_GAP_DP, scale))
    }

    private fun placePanel(
        rows: List<Pair<String, String>>,
        screen: Box,
        scale: Float,
        panelBottom: Int?,
    ): List<Callout> {
        val edge = toPixels(EDGE_DP, scale)
        val height = toPixels(BADGE_HEIGHT_DP, scale)
        val step = height + toPixels(ROW_GAP_DP, scale)
        val lowest = (screen.bottom - edge - step * rows.size).coerceAtLeast(screen.top + edge)
        val preferred = if (panelBottom != null) {
            panelBottom - step * rows.size
        } else {
            screen.top + (screen.height * PANEL_TOP_RATIO).toInt()
        }
        // 右栏上方放不下（横屏等矮屏幕）时退回左侧，避免盖住按钮
        val onRight = preferred >= screen.top + edge
        val top = (if (onRight) preferred else screen.top + (screen.height * PANEL_TOP_RATIO).toInt())
            .coerceAtMost(lowest)
        return rows.mapIndexed { index, (keys, action) ->
            val width = badgeWidth(keys, action, scale).coerceAtMost((screen.width - edge * 2).coerceAtLeast(1))
            val left = if (onRight) screen.right - edge - width else screen.left + edge
            val rowTop = top + step * index
            val box = Box(left, rowTop, left + width, rowTop + height)
            Callout(keys = keys, action = action, target = box, badge = box)
        }
    }

    /** 右栏和底栏图标：压在图标右上角。其余按钮：贴在按钮上方，不遮住按钮文字。 */
    internal fun placeKeyBadge(target: Box, keys: String, screen: Box, densityScale: Float): Box {
        val height = toPixels(KEY_BADGE_HEIGHT_DP, densityScale)
        val textWidth = keys.sumOf { if (it.code < 0x80) 0.68 else 1.0 } * KEY_TEXT_SIZE_DP
        val width = maxOf(
            ((KEY_BADGE_PADDING_DP * 2 + textWidth) * safeScale(densityScale)).roundToInt(),
            height,
        )
        val inBottomBar = isInBottomBar(target, screen)
        if (!inBottomBar && !isInRail(target, screen)) return placeBadge(target, width, height, screen, densityScale)
        // 底栏按钮是「图标 + 数字」横排，图标在左端
        val iconCenterX = if (inBottomBar && target.width > target.height * 1.2f) {
            target.left + (target.height * 0.36f).toInt()
        } else {
            target.centerX
        }
        val edge = toPixels(KEY_EDGE_DP, densityScale)
        val left = (iconCenterX + toPixels(ICON_CORNER_DP, densityScale))
            .coerceAtMost(screen.right - edge - width)
        val top = (target.top - toPixels(KEY_RAISE_DP, densityScale)).coerceIn(
            screen.top + edge,
            (screen.bottom - edge - height).coerceAtLeast(screen.top + edge),
        )
        return Box(left, top, left + width, top + height)
    }

    internal fun isInBottomBar(target: Box, screen: Box): Boolean =
        target.centerY > screen.top + screen.height * BOTTOM_BAR_RATIO &&
            target.centerX > screen.left + screen.width * BOTTOM_BAR_LEFT_RATIO

    private fun isInRail(target: Box, screen: Box): Boolean =
        target.centerX >= screen.left + (screen.width * RAIL_LEFT_RATIO).toInt()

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
        style: KeyLabelStyle = KeyLabelStyle.STANDARD,
    ): String? {
        // 单只 Joy-Con 的方向只能靠摇杆，写箭头会让人去按印着箭头的键
        if (style.isSingleJoyCon && commands.any { it in NAV_COMMANDS }) return "摇杆"
        val labels = ControllerLegend.preferredLabels(
            commands.flatMap { byCommand[it].orEmpty() },
            limit = Int.MAX_VALUE,
            style = style,
        )
        return when {
            commands.any { it in NAV_COMMANDS } ->
                labels.filter { it in ARROWS }.joinToString("").ifEmpty { "左摇杆" }
            commands.any { it in FAST_COMMANDS } ->
                labels.take(2).joinToString(" ").ifEmpty { null }
            else -> labels.firstOrNull()
        }
    }

    fun extraKeys(boundKeyCode: Int?, style: KeyLabelStyle = KeyLabelStyle.STANDARD): String? {
        val code = boundKeyCode ?: return null
        return ControllerLegend.compactName(code, style).takeIf { it.isNotEmpty() }
            ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    }

    /** 靠右的控制点标在左边，其余贴在上方。 */
    internal fun placeBadge(target: Box, width: Int, height: Int, screen: Box, densityScale: Float): Box {
        val gap = toPixels(BUTTON_GAP_DP, densityScale)
        val edge = toPixels(EDGE_DP, densityScale)
        val left: Int
        var top: Int
        if (isInRail(target, screen)) {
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
    /** 图标很小，长按键名要缩短才不会盖住图标 */
    private val SHORT_KEYS = mapOf("Select" to "SEL", "Start" to "STA", "Share" to "SHR", "Options" to "OPT")
    private val ARROWS = setOf("↑", "↓", "←", "→")
}
