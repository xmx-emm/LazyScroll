package com.shortvideocontrol.accessibility.router

import android.graphics.Rect
import android.util.Log
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.accessibility.PageState

/**
 * 指令路由
 * 按页面模式（评论区 > 专属页面 > 布局类型）选择处理器执行；模式变化时重置各处理器的选中状态
 */
class CommandRouter(private val ctx: ControlContext) {

    private val videoMode = VideoModeHandler()
    private val gridMode = GridModeHandler()
    private val commentMode = CommentModeHandler()
    private val shareMode = SharePanelHandler()
    private val feedMode = FeedScrollHandler()
    private val detailMode = DetailModeHandler()

    private var lastModeKey: String? = null

    private val navCommands = setOf(
        GamepadCommand.NAV_UP, GamepadCommand.NAV_DOWN,
        GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT,
    )

    fun route(command: GamepadCommand, page: PageContext): Boolean {
        onPageObserved(page)
        val handler = handlerFor(page)
        val handled = handler.handle(command, page, ctx)
        if (!handled) {
            Log.d(TAG, "模式[${handler.modeName}] 不支持指令 $command")
            // 方向键在部分模式下无动作属正常（如竖屏视频的左右键），不提示
            if (command !in navCommands) {
                ctx.showFeedback("当前页面不支持「${command.displayName}」", isError = true)
            }
        }
        return handled
    }

    fun handlerFor(page: PageContext): ModeHandler = when {
        page.state == PageState.COMMENT_PANEL -> commentMode
        page.state == PageState.SHARE_PANEL -> shareMode
        page.tag == PageDetector.TAG_BILI_DETAIL -> detailMode
        page.layout == PageLayout.VERTICAL_VIDEO -> videoMode
        page.layout == PageLayout.WATERFALL_FEED -> gridMode
        else -> feedMode
    }

    /** 页面模式变化时清理选中状态并提示 HUD */
    fun onPageObserved(page: PageContext) {
        val key = page.modeKey
        if (key != lastModeKey) {
            lastModeKey = key
            commentMode.reset()
            shareMode.reset()
            gridMode.reset()
            ctx.overlays.clearHighlight()
            if (page.isShortVideoApp && page.layout != PageLayout.UNKNOWN) {
                ctx.overlays.showMode("${page.app.displayName} · ${handlerFor(page).modeName}")
            }
        }
    }

    /** 宿主内容可能滚动了：让双列页的选中框跟着卡片走 */
    fun onContentMoved() = gridMode.onContentMoved(ctx)

    fun resetSession() {
        lastModeKey = null
        commentMode.reset()
        shareMode.reset()
        gridMode.reset()
    }

    fun selectionBounds(page: PageContext): Rect? = when {
        page.state == PageState.COMMENT_PANEL -> commentMode.selectionBounds()
        page.state == PageState.SHARE_PANEL -> null
        page.layout == PageLayout.WATERFALL_FEED -> gridMode.selectionBounds()
        else -> null
    }

    companion object {
        private const val TAG = "CommandRouter"
    }
}
