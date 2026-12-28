package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.SharePanelScanner
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.accessibility.nav.ShareNavigator

/**
 * Conservative share-sheet mode. System and other apps' share targets are
 * intentionally not keyboard-navigated: their order differs between ROMs and
 * installed apps. Douyin's own panel has a stable layout, see [ShareNavigator].
 * B/back/share/comment close the sheet; every other command is consumed so it
 * cannot accidentally activate a target or the video underneath it.
 */
class SharePanelHandler : ModeHandler {

    override val modeName: String = "分享面板"

    private val navigator = ShareNavigator()

    override fun reset() = navigator.reset()

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        if (page.app == VideoApp.DOUYIN) {
            when (command) {
                GamepadCommand.NAV_LEFT -> return navigator.move(-1, 0, ctx)
                GamepadCommand.NAV_RIGHT -> return navigator.move(1, 0, ctx)
                GamepadCommand.NAV_UP -> return navigator.move(0, -1, ctx)
                GamepadCommand.NAV_DOWN -> return navigator.move(0, 1, ctx)
                GamepadCommand.CONFIRM -> return navigator.confirm(ctx)
                else -> Unit
            }
        }
        return when (command) {
            GamepadCommand.BACK,
            GamepadCommand.SHARE,
            GamepadCommand.OPEN_COMMENTS,
            -> closePanel(ctx)

            else -> {
                ctx.showFeedback("分享面板已打开，按 ${ctx.keyLabel(GamepadCommand.BACK)} 关闭")
                true
            }
        }
    }

    private fun closePanel(ctx: ControlContext): Boolean {
        val root = ctx.gestures.root
        val panel = root?.let { SharePanelScanner.detect(it, ctx.screen) }
        val clicked = if (root != null && panel != null) {
            val close = panel.close ?: SharePanelScanner.findCloseButton(root, panel.bounds)
            close != null && isExplicitCloseLabel(close) && NodeUtils.clickNode(close.node)
        } else {
            false
        }
        if (clicked) {
            ctx.invalidatePageCache()
            ctx.showFeedback("关闭分享面板")
            return true
        }

        val ok = ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        ctx.invalidatePageCache()
        ctx.showFeedback("关闭分享面板", isError = !ok)
        // Consume the command even when a ROM declines the back action; this
        // prevents the underlying video from receiving the same button.
        return true
    }

    private fun isExplicitCloseLabel(snapshot: NodeUtils.NodeSnapshot): Boolean {
        val label = snapshot.text.ifEmpty { snapshot.desc }
            .trim()
            .replace(Regex("\\s+"), "")
            .lowercase()
        return SharePanelScanner.isDismissLabel(label)
    }
}
