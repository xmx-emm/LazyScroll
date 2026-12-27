package com.shortvideocontrol.util

/**
 * 首次使用 / 主界面「准备工作」共用的纯逻辑：哪些步骤需要显示、哪些必做、下一步该做什么。
 *
 * 只有「无障碍服务」是开启控制的硬前提；手柄、悬浮窗、通知、后台保护都影响体验但不阻塞。
 */
object SetupChecklist {

    enum class Step {
        GAMEPAD,
        ACCESSIBILITY,
        OVERLAY,
        NOTIFICATION,
        BATTERY,
        AUTOSTART,
    }

    data class State(
        val gamepadConnected: Boolean,
        val accessibilityEnabled: Boolean,
        /** null = 本机不需要（Android 14+） */
        val overlayGranted: Boolean?,
        /** null = 本机不需要单独授权（Android 13 以下） */
        val notificationGranted: Boolean?,
        val batteryUnrestricted: Boolean,
        /** 小米/红米「自启动」；null = 其他品牌，或系统不允许读取 */
        val autostartEnabled: Boolean? = null,
    )

    data class Item(val step: Step, val done: Boolean, val required: Boolean)

    data class Summary(
        val items: List<Item>,
        val doneCount: Int,
        val totalCount: Int,
        /** 第一个未完成步骤（必做优先），全部完成时为 null */
        val next: Step?,
    ) {
        val allDone: Boolean get() = next == null

        /** 平时只列未完成的，展开后列出全部 */
        fun visibleItems(expanded: Boolean): List<Item> = if (expanded) items else items.filterNot { it.done }

        val canStartControl: Boolean
            get() = items.first { it.step == Step.ACCESSIBILITY }.done
    }

    fun evaluate(state: State): Summary {
        val items = buildList {
            add(Item(Step.GAMEPAD, state.gamepadConnected, required = false))
            add(Item(Step.ACCESSIBILITY, state.accessibilityEnabled, required = true))
            state.overlayGranted?.let { add(Item(Step.OVERLAY, it, required = false)) }
            state.notificationGranted?.let { add(Item(Step.NOTIFICATION, it, required = false)) }
            add(Item(Step.BATTERY, state.batteryUnrestricted, required = false))
            state.autostartEnabled?.let { add(Item(Step.AUTOSTART, it, required = false)) }
        }
        val next = items.firstOrNull { it.required && !it.done }?.step
            ?: items.firstOrNull { !it.done }?.step
        return Summary(
            items = items,
            doneCount = items.count { it.done },
            totalCount = items.size,
            next = next,
        )
    }
}
