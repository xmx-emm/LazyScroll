package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.nav.GridNavigator

/**
 * 双列/宫格模式（抖音双列、B站首页、小红书发现、快手发现、作品宫格）
 * 方向键选卡片（高亮），A 打开选中视频
 */
class GridModeHandler : ModeHandler {

    override val modeName: String = "双列选择"

    private val navigator = GridNavigator()

    override fun reset() = navigator.reset()

    /** 进入双列页：如果是从刚才打开的视频返回，选中框回到那张卡片 */
    fun onEntered(page: PageContext, ctx: ControlContext) = navigator.restoreOpened(page.modeKey, ctx)

    fun onTouched(node: AccessibilityNodeInfo?, pageKey: String, ctx: ControlContext) =
        navigator.rememberTouched(node, pageKey, ctx)

    fun forgetOpened() = navigator.forgetOpened()

    fun isScrolling(): Boolean = navigator.isScrolling()

    fun onContentMoved(ctx: ControlContext) = navigator.onContentMoved(ctx)

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        return when (command) {
            GamepadCommand.NAV_UP -> navigator.move(GridNavigator.Direction.UP, ctx)
            GamepadCommand.NAV_DOWN -> navigator.move(GridNavigator.Direction.DOWN, ctx)
            GamepadCommand.NAV_LEFT -> navigator.move(GridNavigator.Direction.LEFT, ctx)
            GamepadCommand.NAV_RIGHT -> navigator.move(GridNavigator.Direction.RIGHT, ctx)
            GamepadCommand.CONFIRM -> navigator.confirmSelected(page.modeKey, ctx)
            GamepadCommand.FAST_SCROLL_DOWN -> navigator.fastScroll(+1, ctx)
            GamepadCommand.FAST_SCROLL_UP -> navigator.fastScroll(-1, ctx)
            GamepadCommand.BACK -> {
                ctx.overlays.clearHighlight()
                navigator.reset()
                navigator.forgetOpened()
                ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
            GamepadCommand.LIKE, GamepadCommand.OPEN_COMMENTS,
            GamepadCommand.COLLECT, GamepadCommand.FOLLOW,
            GamepadCommand.SHARE, GamepadCommand.PLAY_PAUSE, GamepadCommand.COIN -> false
        }
    }
}
