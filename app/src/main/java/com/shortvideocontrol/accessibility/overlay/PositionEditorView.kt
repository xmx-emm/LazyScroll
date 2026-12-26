package com.shortvideocontrol.accessibility.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.shortvideocontrol.accessibility.GamepadCommand

/**
 * 点击位置校准叠加层
 * 在目标 App 页面上直接拖拽各操作锚点，保存后执行指令时优先点击该位置
 */
class PositionEditorView(context: Context) : View(context) {

    data class Anchor(
        val command: GamepadCommand,
        var xRatio: Float,
        var yRatio: Float,
        val label: String,
        val color: Int,
        var moved: Boolean = false,
        /** 打开编辑器时该锚点已有持久化校准值（预填非默认坐标），保存时需保留 */
        val hasSavedPosition: Boolean = false,
    )

    var anchors: MutableList<Anchor> = mutableListOf()
        set(value) {
            field = value
            invalidate()
        }

    var pageLabel: String = ""

    /** 真实屏幕区域；比例坐标一律相对它计算（与手势执行坐标系一致） */
    var screenBounds: android.graphics.Rect = android.graphics.Rect()
    var onSave: ((List<Anchor>) -> Unit)? = null
    var onReset: (() -> Unit)? = null
    var onCancel: (() -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private var draggingIndex = -1
    private val anchorRadius = 26 * dp
    private val touchSlop = 40 * dp
    private val windowLocation = IntArray(2)

    private val screenW: Float
        get() = if (screenBounds.width() > 0) screenBounds.width().toFloat() else width.toFloat()

    private val screenH: Float
        get() = if (screenBounds.height() > 0) screenBounds.height().toFloat() else height.toFloat()

    /** 锚点在本窗口内的显示坐标（屏幕坐标 → 视图坐标） */
    private fun anchorViewX(anchor: Anchor): Float = anchor.xRatio * screenW - windowLocation[0]

    private fun anchorViewY(anchor: Anchor): Float = anchor.yRatio * screenH - windowLocation[1]

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * dp
        color = Color.WHITE
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
        color = Color.WHITE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val saveBtn = RectF()
    private val resetBtn = RectF()
    private val cancelBtn = RectF()

    private enum class EditorButton { SAVE, RESET, CANCEL }
    private var pressedButton: EditorButton? = null

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        getLocationOnScreen(windowLocation)

        canvas.drawColor(0x59000000)

        // 顶部说明
        textPaint.textSize = 17 * dp
        textPaint.setShadowLayer(3 * dp, 0f, 1f, Color.BLACK)
        canvas.drawText("拖动圆点到对应按钮上，然后保存", w / 2, 52 * dp, textPaint)
        if (pageLabel.isNotEmpty()) {
            textPaint.textSize = 12 * dp
            canvas.drawText("当前页面：$pageLabel", w / 2, 72 * dp, textPaint)
        }
        textPaint.clearShadowLayer()

        for ((i, anchor) in anchors.withIndex()) {
            val x = anchorViewX(anchor)
            val y = anchorViewY(anchor)
            val active = i == draggingIndex
            val r = if (active) anchorRadius * 1.25f else anchorRadius

            fillPaint.color = (anchor.color and 0x00FFFFFF) or 0xD9000000.toInt()
            canvas.drawCircle(x, y, r, fillPaint)
            canvas.drawCircle(x, y, r, strokePaint)
            canvas.drawLine(x - r * 0.5f, y, x + r * 0.5f, y, crossPaint)
            canvas.drawLine(x, y - r * 0.5f, x, y + r * 0.5f, crossPaint)

            textPaint.textSize = 12 * dp
            textPaint.setShadowLayer(2 * dp, 0f, 1f, Color.BLACK)
            canvas.drawText(anchor.label, x, y - r - 6 * dp, textPaint)
            textPaint.clearShadowLayer()
        }

        // 底部按钮
        val btnH = 44 * dp
        val btnW = (w - 64 * dp) / 3f
        val btnY = h - 96 * dp
        var left = 24 * dp

        saveBtn.set(left, btnY, left + btnW, btnY + btnH)
        btnPaint.color = 0xFF10B981.toInt()
        canvas.drawRoundRect(saveBtn, 12 * dp, 12 * dp, btnPaint)
        drawBtnText(canvas, saveBtn, "保存")
        left += btnW + 8 * dp

        resetBtn.set(left, btnY, left + btnW, btnY + btnH)
        btnPaint.color = 0xFF6366F1.toInt()
        canvas.drawRoundRect(resetBtn, 12 * dp, 12 * dp, btnPaint)
        drawBtnText(canvas, resetBtn, "恢复默认")
        left += btnW + 8 * dp

        cancelBtn.set(left, btnY, left + btnW, btnY + btnH)
        btnPaint.color = 0xFF4B5563.toInt()
        canvas.drawRoundRect(cancelBtn, 12 * dp, 12 * dp, btnPaint)
        drawBtnText(canvas, cancelBtn, "取消")
    }

    private fun drawBtnText(canvas: Canvas, rect: RectF, text: String) {
        textPaint.textSize = 14 * dp
        val y = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(text, rect.centerX(), y, textPaint)
    }

    private fun buttonAt(x: Float, y: Float): EditorButton? = when {
        saveBtn.contains(x, y) -> EditorButton.SAVE
        resetBtn.contains(x, y) -> EditorButton.RESET
        cancelBtn.contains(x, y) -> EditorButton.CANCEL
        else -> null
    }

    override fun performClick(): Boolean {
        val button = pressedButton ?: return super.performClick()
        pressedButton = null
        super.performClick()
        when (button) {
            EditorButton.SAVE -> onSave?.invoke(anchors.toList())
            EditorButton.RESET -> onReset?.invoke()
            EditorButton.CANCEL -> onCancel?.invoke()
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        getLocationOnScreen(windowLocation)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                buttonAt(event.x, event.y)?.let {
                    pressedButton = it
                    invalidate()
                    return true
                }
                pressedButton = null
                draggingIndex = -1
                var minDist = touchSlop
                for ((i, anchor) in anchors.withIndex()) {
                    val dist = kotlin.math.hypot(
                        (event.x - anchorViewX(anchor)).toDouble(),
                        (event.y - anchorViewY(anchor)).toDouble()
                    ).toFloat()
                    if (dist < minDist) {
                        minDist = dist
                        draggingIndex = i
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingIndex >= 0) {
                    val a = anchors[draggingIndex]
                    // 视图坐标 → 屏幕坐标 → 相对真实屏幕的比例
                    a.xRatio = ((event.x + windowLocation[0]) / screenW).coerceIn(0.02f, 0.98f)
                    a.yRatio = ((event.y + windowLocation[1]) / screenH).coerceIn(0.02f, 0.98f)
                    a.moved = true
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val button = pressedButton
                if (event.actionMasked == MotionEvent.ACTION_UP && button != null) {
                    val inside = buttonAt(event.x, event.y) == button
                    pressedButton = if (inside) button else null
                    if (inside) {
                        performClick()
                        invalidate()
                        return true
                    }
                }
                pressedButton = null
                draggingIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
