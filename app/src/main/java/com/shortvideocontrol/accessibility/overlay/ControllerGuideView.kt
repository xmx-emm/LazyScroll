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
 * 全屏键位引导：胶囊贴在对应按钮旁，不拦截触摸。
 */
class ControllerGuideView(context: Context) : View(context) {

    private val dp = resources.displayMetrics.density
    private val scale = ControlPreferences.getHudScalePercent(context) / 100f
    private val opacity = ControlPreferences.getHudOpacityPercent(context).coerceIn(40, 100) / 100f
    private var callouts: List<ControllerGuide.Callout> = emptyList()
    private val windowLocation = IntArray(2)
    private val badgeRect = RectF()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dp * scale
        color = 0x66FFFFFF
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * dp * scale
        color = 0x99C4B5FD.toInt()
    }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC4B5FD.toInt()
        textSize = 11f * dp * scale
        isFakeBoldText = true
    }
    private val actionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * dp * scale
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9CA3AF.toInt()
        textSize = 10f * dp * scale
        textAlign = Paint.Align.CENTER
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
        val radius = 10f * dp * scale
        val fillAlpha = (210 * opacity).toInt().coerceIn(0, 255)
        fillPaint.color = (fillAlpha shl 24) or 0x121218

        for (callout in callouts) {
            val badge = callout.badge
            canvas.drawLine(
                badge.exactCenterX(),
                badge.exactCenterY(),
                callout.target.exactCenterX(),
                callout.target.exactCenterY(),
                linePaint,
            )
            badgeRect.set(
                badge.left.toFloat(),
                badge.top.toFloat(),
                badge.right.toFloat(),
                badge.bottom.toFloat(),
            )
            canvas.drawRoundRect(badgeRect, radius, radius, fillPaint)
            canvas.drawRoundRect(badgeRect, radius, radius, strokePaint)

            val textY = badge.exactCenterY() - (keyPaint.ascent() + keyPaint.descent()) / 2f
            val horizontalPadding = 10f * dp * scale
            val textGap = 8f * dp * scale
            val maxTextWidth = (badge.width - horizontalPadding * 2f).coerceAtLeast(0f)
            var action = callout.action
            val actionBudget = maxTextWidth * 0.55f
            if (actionPaint.measureText(action) > actionBudget) {
                action = fitText(action, actionPaint, actionBudget)
            }
            var keyBudget = maxTextWidth - actionPaint.measureText(action) - textGap
            if (keyBudget < 0f) {
                action = fitText(callout.action, actionPaint, maxTextWidth * 0.5f)
                keyBudget = maxTextWidth - actionPaint.measureText(action) - textGap
            }
            val keys = fitText(callout.keys, keyPaint, keyBudget.coerceAtLeast(0f))
            val keyX = badge.left + horizontalPadding
            if (keys.isNotEmpty()) canvas.drawText(keys, keyX, textY, keyPaint)
            val actionX = keyX + keyPaint.measureText(keys) + textGap
            if (action.isNotEmpty()) canvas.drawText(action, actionX, textY, actionPaint)
        }

        val hint = context.getString(R.string.legend_dismiss_hint)
        hintPaint.setShadowLayer(3f * dp, 0f, 1f, Color.BLACK)
        canvas.drawText(
            hint,
            width / 2f + windowLocation[0],
            height - 28f * dp * scale + windowLocation[1],
            hintPaint,
        )
        hintPaint.clearShadowLayer()
    }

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
}
