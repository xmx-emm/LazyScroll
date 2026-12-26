package com.shortvideocontrol.input

import android.view.KeyEvent

/**
 * SELECT+START 同时长按 → 暂停/恢复控制的组合键检测。
 *
 * 纯逻辑：时间由调用方注入，便于 JVM 测试。启用组合键后，两个成员键的
 * 已映射指令改为在抬起时派发（[KeyDecision.DISPATCH]），避免长按组合时
 * 先误触发分享/暂停。
 */
class PauseComboTracker(private val holdMs: Long = DEFAULT_HOLD_MS) {

    enum class KeyDecision {
        /** 与组合键无关，走默认按键处理 */
        IGNORE,

        /** 成员键事件已被组合逻辑接管：消费且暂不派发 */
        SWALLOW,

        /** 长按达到阈值：切换暂停状态 */
        TOGGLE,

        /** 成员键短按抬起：现在派发它映射的指令 */
        DISPATCH,
    }

    private var selectHeld = false
    private var startHeld = false
    private var selectInCombo = false
    private var startInCombo = false
    private var bothHeldSince = -1L
    private var fired = false

    /** 双键按住且尚未触发：调用方可在 [holdMs] 后用 [checkHold] 复查（无按键重复事件时兜底） */
    val isArmed: Boolean get() = selectHeld && startHeld && !fired

    fun onKey(keyCode: Int, isDown: Boolean, nowMs: Long): KeyDecision {
        val isSelect = keyCode == KeyEvent.KEYCODE_BUTTON_SELECT
        val isStart = keyCode == KeyEvent.KEYCODE_BUTTON_START
        if (!isSelect && !isStart) return KeyDecision.IGNORE

        if (isDown) {
            if (isSelect) selectHeld = true else startHeld = true
            if (selectHeld && startHeld) {
                selectInCombo = true
                startInCombo = true
                if (bothHeldSince < 0) {
                    bothHeldSince = nowMs
                    fired = false
                }
                if (!fired && nowMs - bothHeldSince >= holdMs) {
                    fired = true
                    return KeyDecision.TOGGLE
                }
            }
            return KeyDecision.SWALLOW
        }

        val wasHeld = if (isSelect) selectHeld else startHeld
        val wasCombo = if (isSelect) selectInCombo else startInCombo
        if (isSelect) {
            selectHeld = false
            selectInCombo = false
        } else {
            startHeld = false
            startInCombo = false
        }
        bothHeldSince = -1L
        // 未跟踪到按下（例如会话重置后才收到抬起）：不代为派发，交回默认处理
        if (!wasHeld) return KeyDecision.IGNORE
        return if (wasCombo) KeyDecision.SWALLOW else KeyDecision.DISPATCH
    }

    /** 延迟复查：双键仍按住且达到时长则触发一次 */
    fun checkHold(nowMs: Long): Boolean {
        if (selectHeld && startHeld && bothHeldSince >= 0 && !fired &&
            nowMs - bothHeldSince >= holdMs
        ) {
            fired = true
            return true
        }
        return false
    }

    fun reset() {
        selectHeld = false
        startHeld = false
        selectInCombo = false
        startInCombo = false
        bothHeldSince = -1L
        fired = false
    }

    companion object {
        const val DEFAULT_HOLD_MS = 600L
    }
}
