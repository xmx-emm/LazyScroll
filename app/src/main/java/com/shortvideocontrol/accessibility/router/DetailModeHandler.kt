package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext

/**
 * 横版视频详情页模式（B站横版播放页：上方播放器 + 下方简介/评论 tab）
 * 上下滚动页面内容；点赞/收藏/分享点击带文本标签的按钮；确认键点播放器切换播放暂停
 */
class DetailModeHandler : ModeHandler {

    override val modeName: String = "视频详情"

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        return when (command) {
            GamepadCommand.NAV_DOWN, GamepadCommand.FAST_SCROLL_DOWN -> scroll(+1, page, ctx)
            GamepadCommand.NAV_UP, GamepadCommand.FAST_SCROLL_UP -> scroll(-1, page, ctx)
            GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE -> tapPlayer(ctx)
            GamepadCommand.BACK ->
                ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            GamepadCommand.LIKE -> clickLabeledButton(ctx, listOf("点赞", "已点赞"), "点赞")
            GamepadCommand.COLLECT -> clickLabeledButton(ctx, listOf("收藏", "已收藏"), "收藏")
            GamepadCommand.SHARE -> clickLabeledButton(ctx, listOf("分享", "转发"), "分享")
            GamepadCommand.COIN -> openCoinDialog(ctx)
            GamepadCommand.OPEN_COMMENTS -> openCommentTab(ctx)
            GamepadCommand.FOLLOW -> clickLabeledButton(ctx, listOf("关注", "+ 关注", "＋关注"), "关注")
            GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT -> false
        }
    }

    /** 播放器位于页面上方，点其中心切换播放/暂停 */
    private fun tapPlayer(ctx: ControlContext): Boolean {
        val x = ctx.screen.left + ctx.screen.width() * 0.5f
        val y = ctx.screen.top + ctx.screen.height() * 0.16f
        return ctx.gestures.tap(x, y)
    }

    private fun scroll(direction: Int, page: PageContext, ctx: ControlContext): Boolean {
        val area = page.scrollArea?.takeIf { it.height() > ctx.screen.height() * 0.3f } ?: ctx.screen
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

    /** B站详情页操作按钮带文本标签（点赞/投币/收藏/分享一排），直接按文本找并点击 */
    private fun clickLabeledButton(
        ctx: ControlContext,
        keywords: List<String>,
        feedbackText: String,
    ): Boolean {
        val root = ctx.gestures.root ?: return false
        val target = NodeUtils.findFirst(root) { snap ->
            !snap.bounds.isEmpty &&
                    snap.bounds.width() < ctx.screen.width() * 0.3f &&
                    keywords.any { kw -> snap.text.trim() == kw || snap.desc.trim() == kw } &&
                    NodeUtils.hasClickableSelfOrAncestor(snap.node)
        } ?: run {
            ctx.showFeedback("未找到「$feedbackText」按钮", isError = true)
            return true
        }
        val ok = NodeUtils.clickNode(target.node)
        ctx.showFeedback(if (ok) feedbackText else "「$feedbackText」按钮点击失败", isError = !ok)
        return true
    }

    private fun openCoinDialog(ctx: ControlContext): Boolean {
        val root = ctx.gestures.root ?: return false
        val coin = NodeUtils.findFirst(root) { it.viewId == "frame_coin" && !it.bounds.isEmpty }
        if (coin == null || !NodeUtils.clickNode(coin.node)) {
            ctx.showFeedback("未找到投币按钮，先切到「简介」", isError = true)
        }
        return true
    }

    /** 切到评论 tab（tab 文本形如 "评论" 或 "评论 1234"） */
    private fun openCommentTab(ctx: ControlContext): Boolean {
        val root = ctx.gestures.root ?: return false
        val upperHalf = android.graphics.Rect(
            ctx.screen.left, ctx.screen.top,
            ctx.screen.right, ctx.screen.top + (ctx.screen.height() * 0.6f).toInt(),
        )
        val target = NodeUtils.findFirst(root) { snap ->
            !snap.bounds.isEmpty &&
                    upperHalf.contains(snap.bounds.centerX(), snap.bounds.centerY()) &&
                    snap.bounds.width() < ctx.screen.width() * 0.4f &&
                    snap.text.trim().matches(COMMENT_TAB_REGEX) &&
                    NodeUtils.hasClickableSelfOrAncestor(snap.node)
        } ?: run {
            ctx.showFeedback("未找到评论 tab", isError = true)
            return true
        }
        val ok = NodeUtils.clickNode(target.node)
        ctx.showFeedback(if (ok) "打开评论" else "评论 tab 点击失败", isError = !ok)
        return true
    }

    private companion object {
        val COMMENT_TAB_REGEX = Regex("^评论\\s*[\\d.,]*[万wW+]*$")
    }
}
