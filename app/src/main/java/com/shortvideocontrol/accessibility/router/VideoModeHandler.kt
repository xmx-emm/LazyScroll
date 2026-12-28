package com.shortvideocontrol.accessibility.router

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.accessibility.DefaultTapPositions
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.NodeUtils
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PageDetector
import com.shortvideocontrol.accessibility.RailScanner
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.accessibility.executor.GestureCoordinateMapper

/**
 * 竖屏视频模式
 * 上下切视频；点赞/评论/收藏/关注/分享按「自定义位置 → 节点识别 → 默认坐标」三级策略执行
 */
class VideoModeHandler : ModeHandler {

    override val modeName: String = "竖屏视频"

    override fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        return when (command) {
            GamepadCommand.NAV_DOWN, GamepadCommand.FAST_SCROLL_DOWN -> switchVideo(next = true, ctx)
            GamepadCommand.NAV_UP, GamepadCommand.FAST_SCROLL_UP -> switchVideo(next = false, ctx)
            GamepadCommand.CONFIRM, GamepadCommand.PLAY_PAUSE -> tapCenter(ctx)
            GamepadCommand.BACK -> ctx.gestures.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            GamepadCommand.LIKE -> performLike(page, ctx)
            GamepadCommand.OPEN_COMMENTS -> tapRailButton(GamepadCommand.OPEN_COMMENTS, page, ctx, "打开评论")
            GamepadCommand.COLLECT -> tapRailButton(GamepadCommand.COLLECT, page, ctx, "收藏")
            GamepadCommand.FOLLOW -> tapRailButton(GamepadCommand.FOLLOW, page, ctx, "关注")
            GamepadCommand.SHARE -> tapRailButton(GamepadCommand.SHARE, page, ctx, "分享")
            GamepadCommand.COIN -> openCoinDialog(page, ctx)
            GamepadCommand.NAV_LEFT, GamepadCommand.NAV_RIGHT -> false
        }
    }

    /** 下一个视频 = 手指上滑 */
    private fun switchVideo(next: Boolean, ctx: ControlContext): Boolean {
        val w = ctx.screen.width().toFloat()
        val h = ctx.screen.height().toFloat()
        val x = ctx.screen.left + w * 0.5f
        val fromY: Float
        val toY: Float
        if (next) {
            fromY = ctx.screen.top + h * 0.72f
            toY = ctx.screen.top + h * 0.30f
        } else {
            fromY = ctx.screen.top + h * 0.30f
            toY = ctx.screen.top + h * 0.72f
        }
        return ctx.gestures.swipe(x, fromY, x, toY, durationMs = 180L)
    }

    private fun tapCenter(ctx: ControlContext): Boolean {
        val x = ctx.screen.left + ctx.screen.width() * 0.5f
        val y = ctx.screen.top + ctx.screen.height() * 0.42f
        return ctx.gestures.tap(x, y)
    }

    private fun openCoinDialog(page: PageContext, ctx: ControlContext): Boolean {
        if (page.app != VideoApp.BILIBILI) return false
        val coin = ctx.gestures.root?.let { RailScanner.scan(it, ctx.screen).coin }
        if (coin == null || !NodeUtils.clickNode(coin.node)) ctx.showFeedback("未找到投币按钮", isError = true)
        return true
    }

    private fun performLike(page: PageContext, ctx: ControlContext): Boolean {
        if (page.tag == PageDetector.TAG_LIVE_PREVIEW) {
            // 直播预览上双击会直接进直播间
            ctx.showFeedback("直播预览不能点赞，按 A 进直播间", isError = true)
            return true
        }
        // 1) 自定义位置
        if (tapCustomPosition(GamepadCommand.LIKE, page, ctx)) {
            ctx.showFeedback("点赞")
            return true
        }
        // 2) 右栏点赞按钮
        val root = ctx.gestures.root
        if (root != null) {
            val rail = RailScanner.scan(root, ctx.screen)
            rail.like?.let {
                if (NodeUtils.clickNode(it.node)) {
                    ctx.showFeedback("点赞")
                    return true
                }
            }
        }
        // 3) 双击屏幕中央（各 App 通用的双击点赞）
        val x = ctx.screen.left + ctx.screen.width() * 0.5f
        val y = ctx.screen.top + ctx.screen.height() * 0.42f
        val ok = ctx.gestures.doubleTap(x, y)
        if (ok) ctx.showFeedback("双击点赞")
        return ok
    }

    private fun tapRailButton(
        command: GamepadCommand,
        page: PageContext,
        ctx: ControlContext,
        feedbackText: String,
    ): Boolean {
        // 1) 自定义位置
        if (tapCustomPosition(command, page, ctx)) {
            ctx.showFeedback(feedbackText)
            return true
        }
        // 2) 节点识别
        val root = ctx.gestures.root
        if (root != null) {
            val rail = RailScanner.scan(root, ctx.screen)
            val target = when (command) {
                GamepadCommand.OPEN_COMMENTS -> rail.comment
                GamepadCommand.COLLECT -> rail.collect
                GamepadCommand.FOLLOW -> rail.follow
                GamepadCommand.SHARE -> rail.share
                else -> null
            }
            if (target != null && NodeUtils.clickNode(target.node)) {
                ctx.showFeedback(feedbackText)
                return true
            }
        }
        // 3) 默认坐标兜底（关注按钮位置不固定，不做坐标兜底避免误点）
        // 抖音的按钮都带文字，认不出说明这一条布局不同，按估算位置点会点到别的按钮
        if (command != GamepadCommand.FOLLOW && PageDetector.hasStandardRail(page) && page.app != VideoApp.DOUYIN) {
            val def = DefaultTapPositions.get(command)
            if (def != null) {
                val ok = tapNormalized(def.x, def.y, ctx)
                if (ok) {
                    ctx.showFeedback(feedbackText)
                    return true
                }
            }
        }
        ctx.showFeedback(
            if (command == GamepadCommand.FOLLOW) "没有关注按钮，可能已关注"
            else if (!PageDetector.hasStandardRail(page) || page.app == VideoApp.DOUYIN) "这一条没有「$feedbackText」按钮"
            else "未找到「$feedbackText」按钮，可在通知栏进入位置校准",
            isError = true,
        )
        // The command is supported and consumed; returning false would let
        // CommandRouter overwrite this specific error with "页面不支持".
        return true
    }

    private fun tapCustomPosition(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean {
        if (!PageDetector.hasStandardRail(page)) return false
        val custom = ctx.positions.getPosition(page.packageName, page.layout, command) ?: return false
        return tapNormalized(custom.xRatio, custom.yRatio, ctx)
    }

    private fun tapNormalized(xRatio: Float, yRatio: Float, ctx: ControlContext): Boolean {
        val point = GestureCoordinateMapper.point(
            left = ctx.screen.left,
            top = ctx.screen.top,
            width = ctx.screen.width(),
            height = ctx.screen.height(),
            xRatio = xRatio,
            yRatio = yRatio,
        )
        return ctx.gestures.tap(point.x, point.y)
    }
}
