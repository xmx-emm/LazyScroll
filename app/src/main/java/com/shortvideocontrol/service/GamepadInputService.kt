package com.shortvideocontrol.service

import android.accessibilityservice.AccessibilityService
import com.shortvideocontrol.util.GamepadScanner
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import com.shortvideocontrol.CalibrationTrampolineActivity
import com.shortvideocontrol.MainActivity
import com.shortvideocontrol.R
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService
import com.shortvideocontrol.input.AxisCommandResolver
import java.lang.ref.WeakReference

/**
 * 手柄控制会话服务
 * 职责：
 * 1. 主开关状态（isRunning）+ 常驻通知（停止/位置校准入口）
 * 2. Android 14 以下：摇杆兼容模式 —— 无障碍无法观察轴事件，
 *    通过一个 1px 的可聚焦悬浮窗捕获摇杆 MotionEvent 转发给无障碍服务
 *    （按键始终由无障碍 onKeyEvent 全局过滤，与本服务无关）
 */
class GamepadInputService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var compatOverlay: View? = null
    private var relayingBack = false
    private var axisResolver: AxisCommandResolver? = null
    private lateinit var inputManager: InputManager
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = updateCompatOverlay()

        override fun onInputDeviceChanged(deviceId: Int) = updateCompatOverlay()

        override fun onInputDeviceRemoved(deviceId: Int) {
            axisResolver?.onInputDeviceRemoved(deviceId)
            updateCompatOverlay()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        inputManager = getSystemService(INPUT_SERVICE) as InputManager
        inputManager.registerInputDeviceListener(inputDeviceListener, handler)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            // intent == null：进程被杀后 START_STICKY 自动重启，恢复运行状态
            ACTION_START, null -> {
                resetCompatState()
                serviceReference = WeakReference(this)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID, createNotification(),
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, createNotification())
                }
                setRunning(true)
                ShortVideoAccessibilityService.instance?.onControlStarted()
                updateCompatOverlay()
                START_STICKY
            }
            ACTION_STOP -> {
                setRunning(false)
                resetCompatState()
                removeCompatOverlay()
                ShortVideoAccessibilityService.instance?.onControlStopped()
                stopSelfResult(startId)
                START_NOT_STICKY
            }
            else -> {
                setRunning(false)
                resetCompatState()
                removeCompatOverlay()
                ShortVideoAccessibilityService.instance?.onControlStopped()
                stopSelfResult(startId)
                START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        inputManager.unregisterInputDeviceListener(inputDeviceListener)
        val wasRunning = isRunning
        setRunning(false)
        if (serviceReference?.get() === this) {
            serviceReference = null
        }
        // ACTION_STOP already notifies the accessibility service before
        // stopSelf(). This second path covers a system/process teardown so
        // stale highlights, page state, and axis repeat callbacks are not
        // left active until the next foreground event.
        if (wasRunning) {
            ShortVideoAccessibilityService.instance?.onControlStopped()
        }
        resetCompatState()
        removeCompatOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun setRunning(running: Boolean) {
        if (isRunning == running) return
        isRunning = running
        sendBroadcast(
            Intent(ACTION_RUNNING_STATE_CHANGED).apply {
                setPackage(packageName)
                putExtra(EXTRA_IS_RUNNING, running)
            }
        )
        GamepadTileService.requestStateRefresh(this)
    }

    // ---------------- 摇杆兼容模式（Android 14 以下） ----------------

    private fun needsCompatOverlay(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE && Settings.canDrawOverlays(this) &&
            // 没接手柄就不抢焦点，返回手势等系统操作完全不受影响
            GamepadScanner.getConnectedGamepads().isNotEmpty()

    private fun resetCompatState() {
        foregroundIsVideoApp = false
        imeVisible = false
        textInputActive = false
    }

    private fun updateCompatOverlay() {
        // 软键盘弹出时让位：可聚焦的 1px 悬浮窗会抢走焦点，导致无法在评论框打字；
        // 输入法收起后 notifyImeVisible(false) 会再次走到 addCompatOverlay() 加回来
        val blockedBy = when {
            !isRunning -> "控制未开启"
            !foregroundIsVideoApp -> "前台不是受控应用"
            imeVisible -> "输入法可见"
            textInputActive -> "光标在输入框里"
            !needsCompatOverlay() -> "无需兼容、无权限或未接手柄"
            else -> null
        }
        if (blockedBy == null) {
            addCompatOverlay()
        } else {
            if (compatOverlay != null) Log.d(TAG, "摇杆兼容悬浮窗移除：$blockedBy")
            removeCompatOverlay()
        }
    }

    private fun addCompatOverlay() {
        if (compatOverlay != null) return
        val resolver = axisResolver ?: AxisCommandResolver(applicationContext, handler) { command, fromRepeat ->
            ShortVideoAccessibilityService.instance?.dispatchCommand(command, fromRepeat)
        }.also { axisResolver = it }

        val view = View(this).apply {
            isFocusable = true
            isFocusableInTouchMode = false
            setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) relayBack()
                true
            }
            setOnGenericMotionListener { _, event ->
                if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) {
                    if (ShortVideoAccessibilityService.instance?.isPositionEditorActive() == true) {
                        resolver.reset()
                    } else {
                        resolver.onMotionEvent(event)
                    }
                    true
                } else false
            }
        }
        val params = WindowManager.LayoutParams(
            1, 1,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )
        try {
            windowManager?.addView(view, params)
            compatOverlay = view
            handler.postDelayed({ view.requestFocus() }, 250L)
            Log.d(TAG, "摇杆兼容悬浮窗已添加")
        } catch (e: Exception) {
            Log.w(TAG, "添加兼容悬浮窗失败: ${e.message}")
        }
    }

    /**
     * 系统返回（手势、返回键、手柄 B）会发给持有焦点的本悬浮窗。
     * 先让出焦点，把返回重新发给后面的视频 App，再恢复摇杆捕获。
     */
    private fun relayBack() {
        val view = compatOverlay ?: return
        if (relayingBack) return
        val accessibility = ShortVideoAccessibilityService.instance ?: return
        relayingBack = true
        Log.d(TAG, "悬浮窗收到返回，转发给前台应用")
        var sent = false
        val send = Runnable {
            if (sent) return@Runnable
            sent = true
            accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            handler.postDelayed({
                relayingBack = false
                if (compatOverlay === view) {
                    setOverlayFocusable(view, true)
                    view.requestFocus()
                }
            }, BACK_RESTORE_DELAY_MS)
        }
        // 必须等焦点真正离开悬浮窗再发，否则返回又会发回给自己
        val observer = object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if (hasFocus) return
                view.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                handler.postDelayed(send, BACK_RELAY_DELAY_MS)
            }
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(observer)
        handler.postDelayed({
            view.viewTreeObserver.removeOnWindowFocusChangeListener(observer)
            send.run()
        }, BACK_FOCUS_TIMEOUT_MS)
        setOverlayFocusable(view, false)
    }

    private fun setOverlayFocusable(view: View, focusable: Boolean) {
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        params.flags = if (focusable) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            windowManager?.updateViewLayout(view, params)
        } catch (e: Exception) {
            Log.w(TAG, "切换悬浮窗焦点失败: ${e.message}")
        }
    }

    private fun removeCompatOverlay() {
        axisResolver?.reset()
        compatOverlay?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        compatOverlay = null
    }

    // ---------------- 通知 ----------------

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "手柄控制服务", NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, GamepadInputService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val calibrateIntent = PendingIntent.getActivity(
            this, 2,
            Intent(this, CalibrationTrampolineActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // The channel-aware constructor was added in API 26. The app still
        // supports API 24/25, where using it would fail before the service
        // can enter the foreground.
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("手柄控制运行中")
            .setContentText("在抖音/B站/快手/小红书内用手柄操作")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "位置校准", calibrateIntent).build())
            .addAction(Notification.Action.Builder(null, "停止", stopIntent).build())
            .build()
    }

    companion object {
        private const val TAG = "GamepadInput"
        private const val CHANNEL_ID = "gamepad_service"
        private const val NOTIFICATION_ID = 1001
        private const val BACK_RELAY_DELAY_MS = 40L
        private const val BACK_FOCUS_TIMEOUT_MS = 600L
        private const val BACK_RESTORE_DELAY_MS = 350L

        const val ACTION_START = "com.shortvideocontrol.START"
        const val ACTION_STOP = "com.shortvideocontrol.STOP"
        const val ACTION_RUNNING_STATE_CHANGED =
            "com.shortvideocontrol.RUNNING_STATE_CHANGED"
        const val EXTRA_IS_RUNNING = "is_running"

        @Volatile
        var isRunning = false
            private set

        @Volatile
        private var serviceReference: WeakReference<GamepadInputService>? = null

        @Volatile
        private var foregroundIsVideoApp = false

        /** 兼容悬浮窗当前是否持有系统焦点 */
        fun hasOverlayFocus(): Boolean =
            serviceReference?.get()?.compatOverlay?.hasWindowFocus() == true

        /** 由无障碍服务在前台应用变化时调用（驱动兼容悬浮窗的挂载/卸载） */
        fun notifyForegroundApp(isVideoApp: Boolean) {
            if (foregroundIsVideoApp == isVideoApp) return
            foregroundIsVideoApp = isVideoApp
            val service = serviceReference?.get() ?: return
            service.handler.post { service.updateCompatOverlay() }
        }

        /** 输入法窗口是否可见（由无障碍服务观察窗口变化后写入） */
        @Volatile
        private var imeVisible = false

        /** 由无障碍服务在输入法可见性变化时调用：软键盘弹出时让开抢焦点的兼容悬浮窗 */
        fun notifyImeVisible(visible: Boolean) {
            imeVisible = visible
            val service = serviceReference?.get() ?: return
            service.handler.post { service.updateCompatOverlay() }
        }

        /** 光标在视频 App 的输入框里，焦点要留给它 */
        @Volatile
        var textInputActive = false
            private set

        /**
         * 悬浮窗占着焦点时键盘弹不出来，等键盘可见再让位就永远等不到，所以要先让出焦点。
         * 返回 true 表示刚刚让出；只在主线程调用。
         */
        fun yieldForTextInput(): Boolean {
            val service = serviceReference?.get() ?: return false
            // 转发返回时也会短暂让出焦点，输入框因此重新获得光标，不代表用户要打字
            if (textInputActive || service.relayingBack || !service.needsCompatOverlay()) return false
            textInputActive = true
            service.updateCompatOverlay()
            return true
        }

        fun endTextInput() {
            if (!textInputActive) return
            textInputActive = false
            serviceReference?.get()?.updateCompatOverlay()
        }

        /** Cancel any pre-Android-14 held-axis repeat before opening calibration. */
        fun resetAxisInput() {
            val service = serviceReference?.get() ?: return
            service.handler.post {
                if (serviceReference?.get() === service) service.axisResolver?.reset()
            }
        }

        /** Refresh debug bounds through the already-running service without starting it again. */
        fun refreshDebugOverlay() {
            val service = serviceReference?.get() ?: return
            service.handler.post {
                if (isRunning && serviceReference?.get() === service) {
                    ShortVideoAccessibilityService.instance?.refreshDebugOverlay()
                }
            }
        }
    }
}
