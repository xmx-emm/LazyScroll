package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.CoinDialogScanner
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.overlay.HighlightStyle

/**
 * B站投币窗口。投币不能撤回，所以必须先用左右键明确选好数量，A 才会真正投出。
 */
class CoinDialogHandler : ModeHandler {

    override val modeName: String = "投币"

    private var chosen = 0

    override fun reset() {
        chosen = 0
    }

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        when (command) {
            GamepadCommand.NAV_LEFT -> choose(1, ctx)
            GamepadCommand.NAV_RIGHT -> choose(2, ctx)
            GamepadCommand.CONFIRM -> pay(ctx)
            GamepadCommand.BACK, GamepadCommand.COIN -> {
                ctx.overlays.clearHighlight()
                ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                ctx.invalidatePageCache()
            }
            else -> ctx.showFeedback("左右键选数量，${ctx.keyLabel(GamepadCommand.CONFIRM)} 投币，${ctx.keyLabel(GamepadCommand.BACK)} 取消")
        }
        return true
    }

    private fun choose(count: Int, ctx: ControlContext) {
        val dialog = ctx.gestures.root?.let(CoinDialogScanner::detect) ?: return
        val option = if (count == 1) dialog.one else dialog.two
        if (option == null) {
            ctx.showFeedback("这个视频只能投 1 枚", isError = true)
            return
        }
        if (!NodeUtils.clickNode(option.node)) {
            ctx.showFeedback("没选上，请直接点屏幕", isError = true)
            return
        }
        chosen = count
        ctx.overlays.highlight(option.bounds, HighlightStyle.COMMENT)
        ctx.showFeedback("$count 枚，按 ${ctx.keyLabel(GamepadCommand.CONFIRM)} 投出")
    }

    private fun pay(ctx: ControlContext) {
        if (chosen == 0) {
            ctx.showFeedback("先用左右键选 1 枚或 2 枚")
            return
        }
        val dialog = ctx.gestures.root?.let(CoinDialogScanner::detect) ?: return
        ctx.overlays.clearHighlight()
        val ok = NodeUtils.clickNode(dialog.pay.node)
        ctx.showFeedback(if (ok) "投出 $chosen 枚" else "没投出去，请直接点屏幕", isError = !ok)
        chosen = 0
        ctx.invalidatePageCache()
    }
}
