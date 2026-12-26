package com.shortvideocontrol.accessibility.executor

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 手势与全局操作执行提供者
 * 由无障碍服务实现；上层（模式处理器/自定义控制点）不直接依赖 AccessibilityService
 */
interface GestureProvider {

    /** 单点轻点 */
    fun tap(x: Float, y: Float): Boolean

    /** 双击（点赞用） */
    fun doubleTap(x: Float, y: Float): Boolean

    /** 长按 */
    fun longPress(x: Float, y: Float): Boolean

    /**
     * 滑动
     * @param durationMs 越短惯性越大；切视频用短滑，列表滚动用长滑减少惯性
     * @param onDone 手势完成（或被打断）后的回调，用于滚动后重新选中等链式操作
     */
    fun swipe(
        fromX: Float, fromY: Float, toX: Float, toY: Float,
        durationMs: Long = 300L,
        onDone: (() -> Unit)? = null,
    ): Boolean

    fun performGlobalAction(action: Int): Boolean

    val root: AccessibilityNodeInfo?

    val screenWidth: Int

    val screenHeight: Int

    val appContext: Context
}
