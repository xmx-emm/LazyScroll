package com.shortvideocontrol.accessibility.router

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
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
    private val coinMode = CoinDialogHandler()

    private var lastModeKey: String? = null
    private var lastModeText: String? = null
    private var inGrid = false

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
        page.tag == PageDetector.TAG_COIN_DIALOG -> coinMode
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
            inGrid = handlerFor(page) === gridMode
            commentMode.reset()
            shareMode.reset()
            coinMode.reset()
            gridMode.reset()
            ctx.overlays.clearHighlight()
            if (page.isShortVideoApp && page.layout != PageLayout.UNKNOWN) {
                // 视频流里普通视频、直播交替出现，模式没变就不反复提示
                val text = "${page.app.displayName} · ${handlerFor(page).modeName}"
                if (text != lastModeText) ctx.overlays.showMode(text)
                lastModeText = text
            }
            if (inGrid) gridMode.onEntered(page, ctx)
        }
    }

    /** 用手指点了宿主里的控件；只有当前是双列页时才需要记住 */
    fun onTouched(node: AccessibilityNodeInfo?) {
        val key = lastModeKey ?: return
        if (inGrid) gridMode.onTouched(node, key, ctx)
    }

    /** 宿主内容可能滚动了：让双列页的选中框跟着卡片走 */
    fun isScrolling(): Boolean = gridMode.isScrolling()

    fun onContentMoved() = gridMode.onContentMoved(ctx)

    fun resetSession() {
        lastModeKey = null
        lastModeText = null
        commentMode.reset()
        shareMode.reset()
        gridMode.reset()
    }

    /** 上次打开的卡片在切换 App 后仍然有效，只在重新开启控制时清除 */
    fun forgetOpened() = gridMode.forgetOpened()

    companion object {
        private const val TAG = "CommandRouter"
    }
}
