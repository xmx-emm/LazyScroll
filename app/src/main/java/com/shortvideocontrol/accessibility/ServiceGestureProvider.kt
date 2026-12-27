package com.shortvideocontrol.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.executor.GestureProvider

/**
 * 基于无障碍服务 dispatchGesture 的手势实现
 */
class ServiceGestureProvider(
    private val service: AccessibilityService,
    private val contentRoot: () -> AccessibilityNodeInfo?,
    private val allowed: () -> Boolean,
) : GestureProvider {

    private val handler = Handler(Looper.getMainLooper())

    override val root: AccessibilityNodeInfo?
        get() = contentRoot()

    override val screenWidth: Int
        get() = com.shortvideocontrol.util.ScreenMetrics.realBounds(service).width()

    override val screenHeight: Int
        get() = com.shortvideocontrol.util.ScreenMetrics.realBounds(service).height()

    override fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return dispatch(
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
                .build()
        )
    }

    override fun doubleTap(x: Float, y: Float): Boolean {
        val tap1 = Path().apply { moveTo(x, y) }
        val tap2 = Path().apply { moveTo(x, y) }
        return dispatch(
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(tap1, 0, 60))
                .addStroke(GestureDescription.StrokeDescription(tap2, 160, 60))
                .build()
        )
    }

    override fun longPress(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return dispatch(
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 650))
                .build()
        )
    }

    override fun swipe(
        fromX: Float, fromY: Float, toX: Float, toY: Float,
        durationMs: Long,
        onDone: (() -> Unit)?,
    ): Boolean {
        val path = Path().apply {
            moveTo(fromX, fromY)
            lineTo(toX, toY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatch(gesture, onDone)
    }

    override fun performGlobalAction(action: Int): Boolean =
        allowed() && service.performGlobalAction(action)

    override val appContext: Context
        get() = service.applicationContext

    private fun dispatch(gesture: GestureDescription, onDone: (() -> Unit)? = null): Boolean {
        if (!allowed()) return false
        val callback = if (onDone == null) null else object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = onDone()
            override fun onCancelled(gestureDescription: GestureDescription?) = onDone()
        }
        return service.dispatchGesture(gesture, callback, handler)
    }
}
