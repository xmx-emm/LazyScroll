package com.shortvideocontrol.accessibility.overlay

import android.view.KeyEvent
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.PageState
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.config.KeyLabelStyle

/**
 * 游戏式屏幕键位提示：按当前页面模式，把已绑定按键收成短标签。
 * 纯函数，供叠加层与 JVM 测试共用。
 */
object ControllerLegend {

    data class Line(val keys: String, val action: String)

    enum class Mode {
        CONSENT,
        COMMENT,
        SHARE,
        SHARE_PICK,
        COIN,
        DETAIL,
        VIDEO,
        GRID,
        FEED,
    }

    fun modeFor(page: PageContext): Mode? {
        if (!page.isShortVideoApp) return null
        return when {
            page.tag == PageDetector.TAG_CONSENT -> Mode.CONSENT
            page.state == PageState.COMMENT_PANEL -> Mode.COMMENT
            page.state == PageState.SHARE_PANEL -> if (page.app == VideoApp.DOUYIN) Mode.SHARE_PICK else Mode.SHARE
            page.tag == PageDetector.TAG_COIN_DIALOG -> Mode.COIN
            page.tag == PageDetector.TAG_BILI_DETAIL -> Mode.DETAIL
            page.layout == PageLayout.VERTICAL_VIDEO -> Mode.VIDEO
            page.layout == PageLayout.WATERFALL_FEED -> Mode.GRID
            else -> Mode.FEED
        }
    }

    fun lines(mappings: Map<Int, GamepadCommand>, mode: Mode): List<Line> {
        val byCommand = mappings.entries.groupBy({ it.value }, { it.key })
        val out = mutableListOf<Line>()

        fun add(command: GamepadCommand, action: String) {
            val keys = preferredLabels(byCommand[command].orEmpty())
            if (keys.isEmpty()) return
            out += Line(keys.joinToString(" / "), action)
        }

        fun addNav(action: String, includeHorizontal: Boolean) {
            val codes = buildList {
                addAll(byCommand[GamepadCommand.NAV_UP].orEmpty())
                addAll(byCommand[GamepadCommand.NAV_DOWN].orEmpty())
                if (includeHorizontal) {
                    addAll(byCommand[GamepadCommand.NAV_LEFT].orEmpty())
                    addAll(byCommand[GamepadCommand.NAV_RIGHT].orEmpty())
                }
            }
            val labels = preferredLabels(
                codes,
                limit = if (includeHorizontal) 4 else 2,
            ).toMutableList()
            if ("左摇杆" !in labels) labels.add(0, "左摇杆")
            out += Line(labels.joinToString(" / "), action)
        }

        fun addFast(action: String) {
            val codes = buildList {
                addAll(byCommand[GamepadCommand.FAST_SCROLL_UP].orEmpty())
                addAll(byCommand[GamepadCommand.FAST_SCROLL_DOWN].orEmpty())
            }
            val labels = preferredLabels(codes, limit = 3).toMutableList()
            if (labels.isEmpty()) return
            if ("右摇杆" !in labels) labels.add("右摇杆")
            out += Line(labels.joinToString(" / "), action)
        }

        when (mode) {
            Mode.CONSENT -> {
                add(GamepadCommand.CONFIRM, "同意")
                add(GamepadCommand.BACK, "返回")
            }
            Mode.COMMENT -> {
                addNav("选评论", includeHorizontal = false)
                add(GamepadCommand.CONFIRM, "展开回复")
                add(GamepadCommand.LIKE, "点赞评论")
                add(GamepadCommand.BACK, "关闭评论")
                add(GamepadCommand.OPEN_COMMENTS, "关闭评论")
                addFast("整屏快翻")
            }
            Mode.SHARE -> {
                add(GamepadCommand.BACK, "关闭分享")
                add(GamepadCommand.SHARE, "关闭分享")
            }
            Mode.SHARE_PICK -> {
                addNav("选择", includeHorizontal = true)
                add(GamepadCommand.CONFIRM, "确定")
                add(GamepadCommand.BACK, "关闭分享")
            }
            Mode.COIN -> {
                addNav("选数量", includeHorizontal = true)
                add(GamepadCommand.CONFIRM, "投币")
                add(GamepadCommand.BACK, "取消")
            }
            Mode.DETAIL -> {
                addNav("滚动页面", includeHorizontal = false)
                add(GamepadCommand.CONFIRM, "播放/暂停")
                add(GamepadCommand.LIKE, "点赞")
                add(GamepadCommand.COLLECT, "收藏")
                add(GamepadCommand.COIN, "投币")
                add(GamepadCommand.FOLLOW, "关注")
                add(GamepadCommand.SHARE, "分享")
                add(GamepadCommand.OPEN_COMMENTS, "打开评论")
                add(GamepadCommand.BACK, "返回")
            }
            Mode.VIDEO -> {
                addNav("切视频", includeHorizontal = false)
                add(GamepadCommand.CONFIRM, "暂停/播放")
                add(GamepadCommand.PLAY_PAUSE, "暂停/播放")
                add(GamepadCommand.LIKE, "点赞")
                add(GamepadCommand.OPEN_COMMENTS, "评论")
                add(GamepadCommand.FOLLOW, "关注")
                add(GamepadCommand.COLLECT, "收藏")
                add(GamepadCommand.SHARE, "分享")
                add(GamepadCommand.BACK, "返回")
            }
            Mode.GRID -> {
                addNav("选卡片", includeHorizontal = true)
                add(GamepadCommand.CONFIRM, "打开")
                addFast("翻页")
                add(GamepadCommand.BACK, "返回")
            }
            Mode.FEED -> {
                addNav("滚动", includeHorizontal = false)
                add(GamepadCommand.CONFIRM, "点击")
                add(GamepadCommand.BACK, "返回")
            }
        }
        return dedupeActions(out).take(8)
    }

    /**
     * 帮助页同一套完整键位（确认/返回/点赞/评论/关注/收藏/分享），
     * 不随当前页裁剪，方便对照手柄学习。
     */
    fun fullGuide(mappings: Map<Int, GamepadCommand>): List<Line> {
        val byCommand = mappings.entries.groupBy({ it.value }, { it.key })
        val out = mutableListOf<Line>()

        fun add(command: GamepadCommand, action: String) {
            val keys = preferredLabels(byCommand[command].orEmpty())
            if (keys.isEmpty()) return
            out += Line(keys.joinToString(" / "), action)
        }

        val navCodes = buildList {
            addAll(byCommand[GamepadCommand.NAV_UP].orEmpty())
            addAll(byCommand[GamepadCommand.NAV_DOWN].orEmpty())
            addAll(byCommand[GamepadCommand.NAV_LEFT].orEmpty())
            addAll(byCommand[GamepadCommand.NAV_RIGHT].orEmpty())
        }
        val navLabels = preferredLabels(navCodes, limit = 4).toMutableList()
        if ("左摇杆" !in navLabels) navLabels.add(0, "左摇杆")
        out += Line(navLabels.joinToString(" / "), "切视频 / 选卡片 / 翻评论")

        add(GamepadCommand.CONFIRM, "确认")
        add(GamepadCommand.PLAY_PAUSE, "暂停/播放")
        add(GamepadCommand.BACK, "返回")
        add(GamepadCommand.LIKE, "点赞")
        add(GamepadCommand.OPEN_COMMENTS, "评论")
        add(GamepadCommand.FOLLOW, "关注")
        add(GamepadCommand.COLLECT, "收藏")
        add(GamepadCommand.SHARE, "分享")
        add(GamepadCommand.COIN, "投币")

        val fastCodes = buildList {
            addAll(byCommand[GamepadCommand.FAST_SCROLL_UP].orEmpty())
            addAll(byCommand[GamepadCommand.FAST_SCROLL_DOWN].orEmpty())
        }
        val fastLabels = preferredLabels(fastCodes, limit = 3).toMutableList()
        if (fastLabels.isNotEmpty()) {
            if ("右摇杆" !in fastLabels) fastLabels.add("右摇杆")
            out += Line(fastLabels.joinToString(" / "), "快翻")
        } else {
            out += Line("右摇杆", "快翻")
        }
        return dedupeActions(out)
    }

    /** 同一动作只保留第一次出现（例如 B 与 Y 都关闭评论时合并到先出现的那行）。 */
    private fun dedupeActions(lines: List<Line>): List<Line> {
        val merged = mutableListOf<Line>()
        val indexByAction = mutableMapOf<String, Int>()
        for (line in lines) {
            val existing = indexByAction[line.action]
            if (existing == null) {
                indexByAction[line.action] = merged.size
                merged += line
            } else {
                val prev = merged[existing]
                val keys = (prev.keys.split(" / ") + line.keys.split(" / "))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                merged[existing] = Line(keys.joinToString(" / "), line.action)
            }
        }
        return merged
    }

    internal fun compactName(keyCode: Int, style: KeyLabelStyle = KeyLabelStyle.STANDARD): String =
        style.printed(keyCode) ?: standardName(keyCode)

    private fun standardName(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> "↑"
        KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
        KeyEvent.KEYCODE_DPAD_LEFT -> "←"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
        KeyEvent.KEYCODE_DPAD_CENTER -> ""
        KeyEvent.KEYCODE_BUTTON_A -> "A"
        KeyEvent.KEYCODE_BUTTON_B -> "B"
        KeyEvent.KEYCODE_BUTTON_X -> "X"
        KeyEvent.KEYCODE_BUTTON_Y -> "Y"
        KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
        KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
        KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
        KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
        KeyEvent.KEYCODE_BUTTON_SELECT -> "Select"
        KeyEvent.KEYCODE_BUTTON_START -> "Start"
        KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
        KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
        KeyEvent.KEYCODE_BUTTON_MODE -> "Home"
        else -> ""
    }

    private fun rank(keyCode: Int): Int = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
        -> 0
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        -> 1
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START,
        -> 2
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        -> 3
        KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
        -> 4
        KeyEvent.KEYCODE_DPAD_CENTER -> 5
        else -> 9
    }

    internal fun preferredLabels(
        keyCodes: List<Int>,
        limit: Int = 2,
        style: KeyLabelStyle = KeyLabelStyle.STANDARD,
    ): List<String> {
        return keyCodes
            .distinct()
            .sortedBy(::rank)
            .mapNotNull { code -> compactName(code, style).takeIf { it.isNotEmpty() } }
            .distinct()
            .take(limit)
    }
}
