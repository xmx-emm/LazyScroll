package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.SharePanelScanner
import com.shortvideocontrol.accessibility.NodeUtils

/**
 * Conservative share-sheet mode. Share targets are intentionally not
 * keyboard-navigated: their order differs between ROMs and installed apps.
 * B/back/share/comment close the sheet; every other command is consumed so it
 * cannot accidentally activate a target or the video underneath it.
 */
class SharePanelHandler : ModeHandler {

    override val modeName: String = "分享面板"

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        return when (command) {
            GamepadCommand.BACK,
            GamepadCommand.SHARE,
            GamepadCommand.OPEN_COMMENTS,
            -> closePanel(ctx)

            else -> {
                ctx.showFeedback("分享面板已打开，按 B 关闭")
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
