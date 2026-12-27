package com.shortvideocontrol.accessibility.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator

/** 高亮样式：卡片（大圆角）/ 评论（小圆角+淡填充） */
enum class HighlightStyle(val cornerDp: Float, val fillAlpha: Int) {
    CARD(18f, 0x10),
    COMMENT(10f, 0x14),
}

/**
 * 选中项高亮边框
 * 双描边（外深内亮）保证在任意背景上可见；位置切换带平滑动画，空闲数秒后自动淡出。
 * 列表滚动时先隐去、停稳后再出现：节点位置要等宿主应答，快慢不一，逐帧跟随必然抖动
 */
class HighlightOverlayView(context: Context) : View(context) {

    private val accentColor = 0xFF00E1FF.toInt()
    private val outlineColor = 0x99000000.toInt()

    private val dp = resources.displayMetrics.density

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f * dp
        color = outlineColor
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * dp
        color = accentColor
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentColor
    }

    private val currentRect = RectF()
    private var hasTarget = false

    /** 滚动中暂时隐去；停稳后由 [settleAt] 恢复 */
    private var parked = false
    private var style: HighlightStyle = HighlightStyle.CARD

    private var moveAnimator: ValueAnimator? = null
    private var fadeAnimator: ValueAnimator? = null
    private val pulseAnimator = ValueAnimator.ofFloat(0.72f, 1f).apply {
        duration = 900
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { invalidate() }
    }

    private val autoHideRunnable = Runnable { fadeOut() }

    fun setTarget(rect: Rect, newStyle: HighlightStyle) {
        style = newStyle
        removeCallbacks(autoHideRunnable)
        fadeAnimator?.cancel()
        alpha = 1f
        visibility = VISIBLE
        if (!pulseAnimator.isRunning) pulseAnimator.start()

        val target = RectF(rect)
        val inset = 2f * dp
        target.inset(-inset, -inset)

        moveAnimator?.cancel()
        if (!hasTarget || parked || currentRect.isEmpty) {
            currentRect.set(target)
            hasTarget = true
            parked = false
            invalidate()
        } else {
            val from = RectF(currentRect)
            moveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 150
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    currentRect.set(
                        from.left + (target.left - from.left) * f,
                        from.top + (target.top - from.top) * f,
                        from.right + (target.right - from.right) * f,
                        from.bottom + (target.bottom - from.bottom) * f,
                    )
                    invalidate()
                }
                start()
            }
        }
        postDelayed(autoHideRunnable, AUTO_HIDE_MS)
    }

    /** 列表开始滚动：框正显示时才隐去，已自动淡出的不受影响 */
    fun park() {
        if (!hasTarget || parked || visibility != VISIBLE) return
        parked = true
        removeCallbacks(autoHideRunnable)
        moveAnimator?.cancel()
        animateAlpha(0f, PARK_MS)
    }

    /** 滚动停稳：在卡片的新位置重新出现 */
    fun settleAt(rect: Rect) {
        if (!parked) {
            moveTarget(rect)
            return
        }
        parked = false
        placeAt(rect)
        animateAlpha(1f, SETTLE_FADE_MS)
        postDelayed(autoHideRunnable, AUTO_HIDE_MS)
    }

    private fun animateAlpha(to: Float, durationMs: Long) {
        fadeAnimator?.cancel()
        fadeAnimator = ValueAnimator.ofFloat(alpha, to).apply {
            duration = durationMs
            addUpdateListener { anim -> alpha = anim.animatedValue as Float }
            start()
        }
    }

    private fun placeAt(rect: Rect) {
        val inset = 2f * dp
        currentRect.set(rect)
        currentRect.inset(-inset, -inset)
        invalidate()
    }

    /** 小幅位置修正：直接移动，不做动画，也不重置自动隐藏计时 */
    fun moveTarget(rect: Rect) {
        if (!hasTarget || visibility != VISIBLE) return
        moveAnimator?.cancel()
        placeAt(rect)
    }

    fun clearTarget() {
        removeCallbacks(autoHideRunnable)
        fadeAnimator?.cancel()
        hasTarget = false
        parked = false
        moveAnimator?.cancel()
        pulseAnimator.cancel()
        visibility = GONE
    }

    private fun fadeOut() {
        fadeAnimator?.cancel()
        fadeAnimator = ValueAnimator.ofFloat(alpha, 0f).apply {
            duration = 350
            addUpdateListener { anim ->
                alpha = anim.animatedValue as Float
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (alpha <= 0.01f) {
                        visibility = GONE
                        pulseAnimator.cancel()
                    }
                }
            })
            start()
        }
    }

    private val windowLocation = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        if (!hasTarget) return
        // currentRect 为屏幕坐标；窗口未必从屏幕原点开始（状态栏/刘海），按窗口位置平移补偿
        getLocationOnScreen(windowLocation)
        if (windowLocation[0] != 0 || windowLocation[1] != 0) {
            canvas.translate(-windowLocation[0].toFloat(), -windowLocation[1].toFloat())
        }
        val pulse = pulseAnimator.animatedValue as? Float ?: 1f
        val radius = style.cornerDp * dp

        fillPaint.alpha = (style.fillAlpha * pulse).toInt()
        canvas.drawRoundRect(currentRect, radius, radius, fillPaint)

        outlinePaint.alpha = (0x99 * pulse).toInt()
        canvas.drawRoundRect(currentRect, radius, radius, outlinePaint)

        accentPaint.alpha = (0xFF * pulse).toInt()
        canvas.drawRoundRect(currentRect, radius, radius, accentPaint)
    }

    init {
        visibility = GONE
    }

    companion object {
        private const val AUTO_HIDE_MS = 4000L
        private const val PARK_MS = 80L
        private const val SETTLE_FADE_MS = 120L
    }
}
