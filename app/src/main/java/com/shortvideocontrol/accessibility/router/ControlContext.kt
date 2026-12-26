package com.shortvideocontrol.accessibility.router

import android.content.Context
import android.graphics.Rect
import android.os.Handler
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.executor.GestureProvider
import com.shortvideocontrol.accessibility.overlay.OverlayController
import com.shortvideocontrol.config.ActionPositionRepository

/**
 * 指令执行环境（由无障碍服务实现）
 */
interface ControlContext {
    val gestures: GestureProvider
    val overlays: OverlayController
    val handler: Handler
    val appContext: Context
    val positions: ActionPositionRepository

    /** 屏幕区域 */
    val screen: Rect

    /** 当前页面上下文；forceRefresh 时立即重新识别 */
    fun currentPage(forceRefresh: Boolean = false): PageContext?

    /** 丢弃窗口切换后不再可信的页面上下文。 */
    fun invalidatePageCache()

    /** HUD 操作反馈 */
    fun showFeedback(text: String, isError: Boolean = false)

    /** 选中项变化后刷新贴按钮的键位引导 */
    fun refreshGuide()
}
