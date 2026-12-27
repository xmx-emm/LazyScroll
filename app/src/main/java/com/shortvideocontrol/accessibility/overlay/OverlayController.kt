package com.shortvideocontrol.accessibility.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import com.shortvideocontrol.accessibility.DefaultTapPositions
import com.shortvideocontrol.accessibility.PageContext
import com.shortvideocontrol.accessibility.PositionCalibrationPolicy
import com.shortvideocontrol.config.ActionPositionRepository
import com.shortvideocontrol.config.ControlPreferences

/**
 * 无障碍叠加层管理
 * 使用 TYPE_ACCESSIBILITY_OVERLAY（无需悬浮窗权限）承载：
 * 选中高亮边框 / HUD 状态条 / 贴按钮的键位引导 / 位置校准编辑器 / 调试区域显示
 */
class OverlayController(private val service: AccessibilityService) {

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val positionRepo = ActionPositionRepository(service)

    private var highlightView: HighlightOverlayView? = null
    private var hudView: HudView? = null
    private var guideView: ControllerGuideView? = null
    @Volatile
    private var editorView: PositionEditorView? = null
    @Volatile
    private var editorPending = false
    private val editorStateLock = Any()
    private var editorRequestId = 0L
    private var debugView: DebugBoundsView? = null
    private var debugSupplier: (() -> Pair<String, List<DebugBoundsView.LabeledRect>>)? = null

    val isEditorShowing: Boolean get() = editorPending || editorView != null

    // ---------------- 高亮 ----------------

    fun highlight(rect: Rect, style: HighlightStyle) {
        if (!ControlPreferences.isHighlightEnabled(service)) return
        handler.post {
            val view = highlightView ?: HighlightOverlayView(service).also { v ->
                if (addWindow(v, fullScreenParams())) highlightView = v else return@post
            }
            view.setTarget(rect, style)
        }
    }

    /** 列表滚动期间暂时隐去选中框，停稳后用 [settleHighlight] 恢复 */
    fun parkHighlight() {
        handler.post { highlightView?.park() }
    }

    fun settleHighlight(rect: Rect) {
        val target = Rect(rect)
        handler.post { highlightView?.settleAt(target) }
    }

    /** 小幅修正选中框位置；框已自动淡出时不会重新显示 */
    fun moveHighlight(rect: Rect) {
        val target = Rect(rect)
        handler.post { highlightView?.moveTarget(target) }
    }

    fun clearHighlight() {
        handler.post { highlightView?.clearTarget() }
    }

    // ---------------- HUD ----------------

    fun showMode(text: String) {
        if (!ControlPreferences.isHudEnabled(service)) return
        Log.d(TAG, "showMode: $text")
        handler.post { ensureHud()?.showMode(text) }
    }

    fun showFeedback(text: String, isError: Boolean = false) {
        if (!ControlPreferences.isHudEnabled(service)) return
        Log.d(TAG, "showFeedback: $text")
        handler.post { ensureHud()?.showFeedback(text, isError) }
    }

    /** 控制已关闭：之后不再恢复显示之前的页面模式 */
    fun showStopped(text: String) {
        if (!ControlPreferences.isHudEnabled(service)) return
        handler.post { ensureHud()?.showStopped(text) }
    }

    /** 常驻状态提示（暂停等重要状态），即使 HUD 开关关闭也显示，避免用户不知情 */
    fun showPersistent(text: String) {
        Log.d(TAG, "showPersistent: $text")
        handler.post { ensureHud()?.showPersistent(text) }
    }

    private fun ensureHud(): HudView? {
        hudView?.let { return it }
        val view = HudView(service)
        val density = service.resources.displayMetrics.density
        val atBottom = ControlPreferences.isHudAtBottom(service)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (atBottom) {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                // 底部留出进度条/手势导航区域
                y = (110 * density).toInt()
            } else {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (36 * density).toInt()
            }
        }
        return if (addWindow(view, params)) {
            hudView = view
            view
        } else null
    }

    /** HUD 外观设置变化后销毁旧窗口，下次显示按新配置重建 */
    fun resetHud() {
        handler.post {
            hudView?.let { removeWindow(it) }
            hudView = null
            guideView?.let { removeWindow(it) }
            guideView = null
        }
    }

    // ---------------- 屏幕键位提示 ----------------

    fun showGuide(callouts: List<ControllerGuide.Callout>) {
        if (!ControlPreferences.isLegendEnabled(service) || isEditorShowing) {
            hideLegend()
            return
        }
        handler.post {
            if (callouts.isEmpty()) {
                guideView?.let { removeWindow(it) }
                guideView = null
                return@post
            }
            val view = guideView ?: ControllerGuideView(service).also { v ->
                if (addWindow(v, fullScreenParams())) guideView = v else return@post
            }
            view.setCallouts(callouts)
        }
    }

    fun hideLegend() {
        handler.post {
            guideView?.let { removeWindow(it) }
            guideView = null
        }
    }

    // ---------------- 位置校准编辑器 ----------------

    fun showPositionEditor(page: PageContext?, onClosed: (() -> Unit)? = null): Boolean {
        Log.d(TAG, "showPositionEditor: page=${page?.packageName} ${page?.pageLabel}")
        if (isEditorShowing) return false
        if (!PositionCalibrationPolicy.isEligible(page)) {
            val message = if (page == null || !page.isShortVideoApp) {
                "请先打开短视频 App 再校准位置"
            } else {
                "位置校准仅支持普通竖屏视频页"
            }
            showFeedback(message, isError = true)
            return false
        }
        val editorPage = page ?: return false
        val requestId = synchronized(editorStateLock) {
            if (editorPending || editorView != null) {
                null
            } else {
                editorPending = true
                editorRequestId += 1L
                editorRequestId
            }
        } ?: return false
        hideLegend()
        handler.post {
            if (!isCurrentEditorRequest(requestId)) return@post
            try {
                val anchors = DefaultTapPositions.editorLabels.map { (command, label) ->
                    val custom = positionRepo.getPosition(editorPage.packageName, editorPage.layout, command)
                    val def = DefaultTapPositions.get(command)
                    PositionEditorView.Anchor(
                        command = command,
                        xRatio = custom?.xRatio ?: def?.x ?: 0.5f,
                        yRatio = custom?.yRatio ?: def?.y ?: 0.5f,
                        label = label,
                        color = DefaultTapPositions.editorColors[command] ?: 0xFF888888.toInt(),
                        hasSavedPosition = custom != null,
                    )
                }.toMutableList()

                val view = PositionEditorView(service).apply {
                    this.anchors = anchors
                    screenBounds = com.shortvideocontrol.util.ScreenMetrics.realBounds(service)
                    pageLabel = "${editorPage.app.displayName} · ${editorPage.pageLabel}"
                    onSave = { saved ->
                        // 只保存本次拖动过或原本已校准的锚点；未动过的默认锚点继续走节点识别
                        val toPersist = saved.filter { it.moved || it.hasSavedPosition }
                        toPersist.forEach { anchor ->
                            positionRepo.savePosition(
                                editorPage.packageName, editorPage.layout,
                                ActionPositionRepository.ActionPosition(anchor.command, anchor.xRatio, anchor.yRatio),
                            )
                        }
                        hidePositionEditor()
                        if (toPersist.isEmpty()) {
                            showFeedback("未调整任何位置")
                        } else {
                            showFeedback("已保存 ${toPersist.size} 个位置")
                        }
                        onClosed?.invoke()
                    }
                    onReset = {
                        positionRepo.clearAll(editorPage.packageName, editorPage.layout)
                        hidePositionEditor()
                        showFeedback("已恢复默认位置")
                        onClosed?.invoke()
                    }
                    onCancel = {
                        hidePositionEditor()
                        onClosed?.invoke()
                    }
                }
                val params = fullScreenParams(touchable = true)
                if (isCurrentEditorRequest(requestId) && addWindow(view, params)) {
                    editorView = view
                }
            } finally {
                finishEditorRequest(requestId)
            }
        }
        return true
    }

    fun hidePositionEditor() {
        cancelPendingEditor()
        handler.post {
            editorView?.let { removeWindow(it) }
            editorView = null
        }
    }

    private fun isCurrentEditorRequest(requestId: Long): Boolean = synchronized(editorStateLock) {
        editorPending && editorRequestId == requestId
    }

    private fun finishEditorRequest(requestId: Long) {
        synchronized(editorStateLock) {
            if (editorRequestId == requestId) editorPending = false
        }
    }

    private fun cancelPendingEditor() {
        synchronized(editorStateLock) {
            editorPending = false
            editorRequestId += 1L
        }
    }

    // ---------------- 调试区域 ----------------

    private val debugRefreshRunnable = object : Runnable {
        override fun run() {
            val supplier = debugSupplier ?: return
            val view = debugView ?: return
            val (header, items) = supplier()
            view.headerText = header
            view.items = items
            handler.postDelayed(this, 800L)
        }
    }

    fun setDebugBounds(enabled: Boolean, supplier: (() -> Pair<String, List<DebugBoundsView.LabeledRect>>)?) {
        handler.post {
            if (enabled && supplier != null) {
                debugSupplier = supplier
                if (debugView == null) {
                    val view = DebugBoundsView(service)
                    if (addWindow(view, fullScreenParams())) debugView = view
                }
                handler.removeCallbacks(debugRefreshRunnable)
                handler.post(debugRefreshRunnable)
            } else {
                debugSupplier = null
                handler.removeCallbacks(debugRefreshRunnable)
                debugView?.let { removeWindow(it) }
                debugView = null
            }
        }
    }

    // ---------------- 生命周期 ----------------

    fun destroy() {
        cancelPendingEditor()
        handler.post {
            handler.removeCallbacks(debugRefreshRunnable)
            highlightView?.let { removeWindow(it) }
            hudView?.let { removeWindow(it) }
            guideView?.let { removeWindow(it) }
            editorView?.let { removeWindow(it) }
            debugView?.let { removeWindow(it) }
            highlightView = null
            hudView = null
            guideView = null
            editorView = null
            debugView = null
        }
    }

    // ---------------- 窗口工具 ----------------

    private fun fullScreenParams(touchable: Boolean = false): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // 铺满刘海/挖孔区域，保证窗口原点与屏幕原点一致（节点 bounds 为整屏坐标）
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (android.os.Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun addWindow(view: android.view.View, params: WindowManager.LayoutParams): Boolean {
        return try {
            wm.addView(view, params)
            Log.d(TAG, "叠加层已添加: ${view.javaClass.simpleName}")
            true
        } catch (e: Throwable) {
            Log.w(TAG, "添加叠加层失败: $e")
            false
        }
    }

    private fun removeWindow(view: android.view.View) {
        try {
            wm.removeView(view)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "OverlayController"
    }
}
