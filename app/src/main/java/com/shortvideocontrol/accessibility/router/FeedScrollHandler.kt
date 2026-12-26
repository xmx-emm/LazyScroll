package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector

/**
 * 列表/未知页面兜底模式
 * 上下滚动页面，A 点击屏幕中部，B 返回；保证在任何页面手柄都不至于失灵
 */
class FeedScrollHandler : ModeHandler {

    override val modeName: String = "列表浏览"

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        return when (command) {
            GamepadCommand.NAV_DOWN, GamepadCommand.FAST_SCROLL_DOWN -> scroll(+1, ctx)
            GamepadCommand.NAV_UP, GamepadCommand.FAST_SCROLL_UP -> scroll(-1, ctx)
            GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE -> {
                val target = page.actionBounds?.takeIf { page.tag == PageDetector.TAG_CONSENT }
                val x = if (target != null) target.exactCenterX() else ctx.screen.left + ctx.screen.width() * 0.5f
                val y = if (target != null) target.exactCenterY() else ctx.screen.top + ctx.screen.height() * 0.42f
                ctx.gestures.tap(x, y)
            }
            GamepadCommand.BACK ->
                ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            else -> false
        }
    }

    private fun scroll(direction: Int, ctx: ControlContext): Boolean {
        val root = ctx.gestures.root
        val scrollable = root?.let { NodeUtils.findLargestScrollable(it) }
        val area = scrollable?.bounds?.takeIf { it.height() > ctx.screen.height() * 0.3f } ?: ctx.screen
        val x = area.centerX().toFloat()
        val inset = area.height() * 0.15f
        val travel = area.height() * 0.45f
        val fromY: Float
        val toY: Float
        if (direction > 0) {
            fromY = area.bottom - inset
            toY = (fromY - travel).coerceAtLeast(area.top + inset)
        } else {
            fromY = area.top + inset
            toY = (fromY + travel).coerceAtMost(area.bottom - inset)
        }
        return ctx.gestures.swipe(x, fromY, x, toY, durationMs = 380L)
    }
}
