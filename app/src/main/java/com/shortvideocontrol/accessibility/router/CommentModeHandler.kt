package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.CommentScanner
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector
import com.shortvideocontrol.accessibility.nav.CommentNavigator

/**
 * 评论区模式
 * 上下逐条选中评论（高亮），A 展开子评论，X 点赞选中评论，B/Y 关闭评论区
 */
class CommentModeHandler : ModeHandler {

    override val modeName: String = "评论区"

    private val navigator = CommentNavigator()

    override fun reset() = navigator.reset()

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        return when (command) {
            GamepadCommand.NAV_DOWN -> navigator.move(+1, page, ctx)
            GamepadCommand.NAV_UP -> navigator.move(-1, page, ctx)
            GamepadCommand.FAST_SCROLL_DOWN -> navigator.fastScroll(+1, page, ctx)
            GamepadCommand.FAST_SCROLL_UP -> navigator.fastScroll(-1, page, ctx)
            GamepadCommand.CONFIRM -> navigator.confirmSelected(page, ctx)
            GamepadCommand.LIKE -> navigator.likeSelected(page, ctx)
            GamepadCommand.OPEN_COMMENTS -> backToDetailIntro(page, ctx) || closePanel(page, ctx)
            GamepadCommand.BACK -> closePanel(page, ctx)
            GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT,
            GamepadCommand.PLAY_PAUSE, GamepadCommand.COLLECT,
            GamepadCommand.FOLLOW, GamepadCommand.SHARE, GamepadCommand.COIN -> false
        }
    }

    /** B站横屏详情页的评论是一个标签页，返回会直接退出视频，所以 Y 切回「简介」 */
    private fun backToDetailIntro(page: PageContext, ctx: ControlContext): Boolean {
        if (page.tag != PageDetector.TAG_BILI_DETAIL) return false
        val root = ctx.gestures.root ?: return false
        // 竖屏视频的评论是半屏面板，按返回就能关掉
        if (NodeUtils.findFirst(root) { it.viewId == "story_bottom_tab_layout" } != null) return false
        val intro = NodeUtils.findFirst(root) { it.text == "简介" && !it.bounds.isEmpty } ?: return false
        if (!NodeUtils.clickNode(intro.node)) return false
        ctx.overlays.clearHighlight()
        navigator.reset()
        ctx.invalidatePageCache()
        return true
    }

    private fun closePanel(page: PageContext, ctx: ControlContext): Boolean {
        ctx.overlays.clearHighlight()
        navigator.reset()
        val root = ctx.gestures.root
        val panel = page.commentPanel
        if (root != null && panel != null) {
            val close = CommentScanner.findCloseButton(root, panel.bounds)
            if (close != null && NodeUtils.clickNode(close.node)) {
                ctx.invalidatePageCache()
                ctx.showFeedback("关闭评论区")
                return true
            }
        }
        val ok = ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        // Whether the ROM accepts BACK or not, force the next command to
        // observe the real panel state instead of the pre-close cache.
        ctx.invalidatePageCache()
        ctx.showFeedback(if (ok) "关闭评论区" else "关闭评论区失败", isError = !ok)
        return true
    }
}
