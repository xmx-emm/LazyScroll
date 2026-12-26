package com.shortvideocontrol.accessibility.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View

/**
 * 调试叠加层：绘制识别到的控件/卡片/评论项区域
 */
class DebugBoundsView(context: Context) : View(context) {

    data class LabeledRect(val rect: Rect, val label: String, val color: Int)

    var items: List<LabeledRect> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var headerText: String = ""
        set(value) {
            field = value
            invalidate()
        }

    private val dp = resources.displayMetrics.density
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11 * dp
        color = Color.WHITE
        setShadowLayer(2 * dp, 0f, 1f, Color.BLACK)
    }

    private val windowLocation = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        // 区域为屏幕坐标，按窗口位置平移补偿（刘海屏上窗口可能不在屏幕原点）
        getLocationOnScreen(windowLocation)
        if (windowLocation[0] != 0 || windowLocation[1] != 0) {
            canvas.translate(-windowLocation[0].toFloat(), -windowLocation[1].toFloat())
        }
        for (item in items) {
            strokePaint.color = item.color
            fillPaint.color = (item.color and 0x00FFFFFF) or 0x22000000
            val r = item.rect
            canvas.drawRoundRect(
                r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(),
                6 * dp, 6 * dp, fillPaint
            )
            canvas.drawRoundRect(
                r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(),
                6 * dp, 6 * dp, strokePaint
            )
            canvas.drawText(item.label, r.left + 4 * dp, r.top + 14 * dp, textPaint)
        }
        if (headerText.isNotEmpty()) {
            fillPaint.color = 0xAA000000.toInt()
            val w = textPaint.measureText(headerText)
            canvas.drawRoundRect(
                12 * dp, 28 * dp, 12 * dp + w + 16 * dp, 52 * dp,
                6 * dp, 6 * dp, fillPaint
            )
            canvas.drawText(headerText, 20 * dp, 44 * dp, textPaint)
        }
    }
}
