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
 * 全屏键位引导：图标按钮旁只贴按键，通用操作收在左侧小列表，不拦截触摸。
 */
class ControllerGuideView(context: Context) : View(context) {

    private val dp = resources.displayMetrics.density
    private val scale = ControlPreferences.getHudScalePercent(context) / 100f
    private val opacity = ControlPreferences.getHudOpacityPercent(context).coerceIn(40, 100) / 100f
    private var callouts: List<ControllerGuide.Callout> = emptyList()
    private val windowLocation = IntArray(2)
    private val badgeRect = RectF()
    private val padding = ControllerGuide.BADGE_PADDING_DP * dp * scale

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC4B5FD.toInt()
        textSize = ControllerGuide.TEXT_SIZE_DP * dp * scale
        isFakeBoldText = true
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
        // 右边缘紧贴按钮，按实测文字宽度收紧左侧
        val width = maxOf(keyPaint.measureText(callout.keys) + padding * 2f, badge.height.toFloat())
            .coerceAtMost(badge.width.toFloat())
        val left = if (badge.right <= callout.target.left) badge.right - width else badge.exactCenterX() - width / 2f
        badgeRect.set(left, badge.top.toFloat(), left + width, badge.bottom.toFloat())
        drawPill(canvas)
        val textX = badgeRect.centerX() - keyPaint.measureText(callout.keys) / 2f
        canvas.drawText(callout.keys, textX, baseline(badgeRect), keyPaint)
    }

    private fun drawKeyWithAction(canvas: Canvas, callout: ControllerGuide.Callout) {
        val badge = callout.badge
        val gap = ControllerGuide.KEY_ACTION_GAP_DP * dp * scale
        val keyWidth = keyPaint.measureText(callout.keys)
        val available = width + windowLocation[0] - badge.left - keyWidth - gap - padding * 2f
        val action = fitText(callout.action, actionPaint, available)
        val pillWidth = padding * 2f + keyWidth + gap + actionPaint.measureText(action)
        badgeRect.set(
            badge.left.toFloat(), badge.top.toFloat(),
            badge.left + pillWidth, badge.bottom.toFloat(),
        )
        drawPill(canvas)
        val textY = baseline(badgeRect)
        canvas.drawText(callout.keys, badge.left + padding, textY, keyPaint)
        canvas.drawText(action, badge.left + padding + keyWidth + gap, textY, actionPaint)
    }

    private fun drawDismissHint(canvas: Canvas) {
        // 跟在左侧列表下面；没有列表（如分享面板）时不显示
        val last = callouts.filter { it.showAction && it.target == it.badge }.maxByOrNull { it.badge.bottom } ?: return
        hintPaint.setShadowLayer(3f * dp, 0f, 1f, Color.BLACK)
        canvas.drawText(
            context.getString(R.string.legend_dismiss_hint),
            last.badge.left.toFloat(),
            last.badge.bottom + 14f * dp * scale,
            hintPaint,
        )
        hintPaint.clearShadowLayer()
    }

    private fun drawPill(canvas: Canvas) {
        val radius = badgeRect.height() / 2f
        canvas.drawRoundRect(badgeRect, radius, radius, fillPaint)
    }

    private fun baseline(rect: RectF): Float =
        rect.centerY() - (keyPaint.ascent() + keyPaint.descent()) / 2f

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
