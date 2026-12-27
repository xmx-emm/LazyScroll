package com.shortvideocontrol.accessibility.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.shortvideocontrol.R
import com.shortvideocontrol.config.ControlPreferences

/**
 * 全屏键位引导：图标右上角只贴按键小标，通用操作收在右侧小列表，不拦截触摸。
 */
class ControllerGuideView(context: Context) : View(context) {

    private val dp = resources.displayMetrics.density
    private val scale = ControlPreferences.getHudScalePercent(context) / 100f
    private val opacity = ControlPreferences.getHudOpacityPercent(context).coerceIn(40, 100) / 100f
    private var callouts: List<ControllerGuide.Callout> = emptyList()
    private val windowLocation = IntArray(2)
    private val badgeRect = RectF()
    private val padding = ControllerGuide.BADGE_PADDING_DP * dp * scale
    private val keyBadgePadding = ControllerGuide.KEY_BADGE_PADDING_DP * dp * scale

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC4B5FD.toInt()
        textSize = ControllerGuide.TEXT_SIZE_DP * dp * scale
        isFakeBoldText = true
    }
    private val keyBadgePaint = Paint(keyPaint).apply {
        textSize = ControllerGuide.KEY_TEXT_SIZE_DP * dp * scale
    }
    private val actionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = ControllerGuide.TEXT_SIZE_DP * dp * scale
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD1D5DB.toInt()
        textSize = 9f * dp * scale
    }

    /** 关闭方法只在刚出现时提示几秒，之后不再占用画面 */
    private var dismissHintVisible = true
    private val hideDismissHint = Runnable {
        dismissHintVisible = false
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(hideDismissHint, DISMISS_HINT_MS)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideDismissHint)
        super.onDetachedFromWindow()
    }

    fun setCallouts(items: List<ControllerGuide.Callout>) {
        if (items == callouts) return
        callouts = items
        visibility = if (items.isEmpty()) GONE else VISIBLE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (callouts.isEmpty()) return
        getLocationOnScreen(windowLocation)
        if (windowLocation[0] != 0 || windowLocation[1] != 0) {
            canvas.translate(-windowLocation[0].toFloat(), -windowLocation[1].toFloat())
        }
        fillPaint.color = ((170 * opacity).toInt().coerceIn(0, 255) shl 24) or 0x121218
        for (callout in callouts) {
            if (callout.showAction) drawKeyWithAction(canvas, callout) else drawKeyOnly(canvas, callout)
        }
        if (dismissHintVisible) drawDismissHint(canvas)
    }

    private fun drawKeyOnly(canvas: Canvas, callout: ControllerGuide.Callout) {
        val badge = callout.badge
        val textWidth = keyBadgePaint.measureText(callout.keys)
        val width = maxOf(textWidth + keyBadgePadding * 2f, badge.height.toFloat())
        val left = badge.exactCenterX() - width / 2f
        badgeRect.set(left, badge.top.toFloat(), left + width, badge.bottom.toFloat())
        drawPill(canvas)
        canvas.drawText(callout.keys, badgeRect.centerX() - textWidth / 2f, baseline(badgeRect, keyBadgePaint), keyBadgePaint)
    }

    private fun drawKeyWithAction(canvas: Canvas, callout: ControllerGuide.Callout) {
        val badge = callout.badge
        val gap = ControllerGuide.KEY_ACTION_GAP_DP * dp * scale
        val keyWidth = keyPaint.measureText(callout.keys)
        val alignRight = isRightPanelRow(callout)
        val room = if (alignRight) badge.right.toFloat() else (width + windowLocation[0] - badge.left).toFloat()
        val available = room - keyWidth - gap - padding * 2f
        val action = fitText(callout.action, actionPaint, available)
        val pillWidth = padding * 2f + keyWidth + gap + actionPaint.measureText(action)
        val left = if (alignRight) badge.right - pillWidth else badge.left.toFloat()
        badgeRect.set(left, badge.top.toFloat(), left + pillWidth, badge.bottom.toFloat())
        drawPill(canvas)
        val textY = baseline(badgeRect, keyPaint)
        canvas.drawText(callout.keys, left + padding, textY, keyPaint)
        canvas.drawText(action, left + padding + keyWidth + gap, textY, actionPaint)
    }

    private fun drawDismissHint(canvas: Canvas) {
        // 放在列表上面，下面是头像和按钮；没有列表（如分享面板）时不显示
        val first = callouts.filter(::isPanelRow).minByOrNull { it.badge.top } ?: return
        val text = context.getString(R.string.legend_dismiss_hint)
        val x = if (isRightPanelRow(first)) first.badge.right - hintPaint.measureText(text) else first.badge.left.toFloat()
        hintPaint.setShadowLayer(3f * dp, 0f, 1f, Color.BLACK)
        canvas.drawText(
            text,
            x,
            first.badge.top - 6f * dp * scale,
            hintPaint,
        )
        hintPaint.clearShadowLayer()
    }

    private fun drawPill(canvas: Canvas) {
        val radius = badgeRect.height() / 2f
        canvas.drawRoundRect(badgeRect, radius, radius, fillPaint)
    }

    private fun isPanelRow(callout: ControllerGuide.Callout): Boolean =
        callout.showAction && callout.target == callout.badge

    private fun isRightPanelRow(callout: ControllerGuide.Callout): Boolean =
        isPanelRow(callout) && callout.badge.centerX > windowLocation[0] + width / 2

    private fun baseline(rect: RectF, paint: Paint): Float =
        rect.centerY() - (paint.ascent() + paint.descent()) / 2f

    private fun fitText(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 0) {
            val candidate = text.substring(0, end) + ellipsis
            if (paint.measureText(candidate) <= maxWidth) return candidate
            end = text.offsetByCodePoints(end, -1)
        }
        return ellipsis.takeIf { paint.measureText(it) <= maxWidth }.orEmpty()
    }

    private companion object {
        const val DISMISS_HINT_MS = 8000L
    }
}
