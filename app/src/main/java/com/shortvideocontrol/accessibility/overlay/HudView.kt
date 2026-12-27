package com.shortvideocontrol.accessibility.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.shortvideocontrol.config.ControlPreferences

/**
 * HUD 状态条（默认顶部，可在设置中改为底部/大小/透明度/时长）
 * 显示当前识别的页面模式与操作反馈（"已点赞 ✓" 等），数秒后自动淡出
 */
class HudView(context: Context) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val scale = ControlPreferences.getHudScalePercent(context) / 100f
    private val feedbackDurationMs = ControlPreferences.getHudFeedbackDurationMs(context)
    /** 模式提示比操作反馈略长，保持原 2200/1600 的相对关系 */
    private val modeDurationMs = feedbackDurationMs + 600L

    private val dot = TextView(context).apply {
        text = "●"
        textSize = 9f * scale
        setTextColor(0xFF34D399.toInt())
        setPadding(0, 0, (6 * dp * scale).toInt(), 0)
    }

    private val label = TextView(context).apply {
        textSize = 12.5f * scale
        setTextColor(Color.WHITE)
        maxLines = 1
    }

    private val hideRunnable = Runnable {
        if (pendingModeRestore && stickyModeText.isNotEmpty()) {
            pendingModeRestore = false
            show(stickyModeText, accent = false, durationMs = modeDurationMs)
        } else {
            animate().alpha(0f).setDuration(400).start()
        }
    }
    private var stickyModeText: String = ""
    /** 反馈提示淡出后是否恢复显示页面模式文字 */
    private var pendingModeRestore = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val padH = (14 * dp * scale).toInt()
        val padV = (7 * dp * scale).toInt()
        setPadding(padH, padV, padH, padV)
        val bgAlpha = (255 * ControlPreferences.getHudOpacityPercent(context) / 100)
            .coerceIn(0, 255)
        background = GradientDrawable().apply {
            setColor((bgAlpha shl 24) or 0x1B1B20)
            cornerRadius = 22 * dp * scale
        }
        elevation = 8 * dp
        addView(dot)
        addView(label)
        alpha = 0f
    }

    /** 页面模式变化（如「抖音 · 竖屏视频」） */
    fun showMode(text: String) {
        stickyModeText = text
        pendingModeRestore = false
        show(text, accent = false, durationMs = modeDurationMs)
    }

    /** 操作反馈（如「已点赞」「未找到收藏按钮」） */
    fun showFeedback(text: String, isError: Boolean = false) {
        pendingModeRestore = stickyModeText.isNotEmpty()
        show(text, accent = !isError, durationMs = feedbackDurationMs, errorTint = isError)
    }

    fun showStopped(text: String) {
        stickyModeText = ""
        showFeedback(text)
    }

    /** 常驻状态提示（如控制暂停），不自动淡出，直到下一次任意显示覆盖 */
    fun showPersistent(text: String) {
        stickyModeText = ""
        pendingModeRestore = false
        removeCallbacks(hideRunnable)
        label.text = text
        dot.setTextColor(0xFFF59E0B.toInt())
        animate().cancel()
        animate().alpha(1f).setDuration(120).start()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideRunnable)
        super.onDetachedFromWindow()
    }

    private fun show(text: String, accent: Boolean, durationMs: Long, errorTint: Boolean = false) {
        removeCallbacks(hideRunnable)
        label.text = text
        dot.setTextColor(
            when {
                errorTint -> 0xFFF87171.toInt()
                accent -> 0xFF00E1FF.toInt()
                else -> 0xFF34D399.toInt()
            }
        )
        animate().cancel()
        animate().alpha(1f).setDuration(120).start()
        postDelayed(hideRunnable, durationMs)
    }
}
