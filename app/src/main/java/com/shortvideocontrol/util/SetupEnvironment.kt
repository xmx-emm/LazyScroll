package com.shortvideocontrol.util

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import com.shortvideocontrol.R
import com.shortvideocontrol.service.GamepadInputService
import java.util.Locale

/** 主界面与新手引导共用的系统状态读取、跳转设置页和启停控制。 */
object SetupEnvironment {

    const val REQUEST_NOTIFICATIONS = 100

    /** 快捷启动与诊断包使用的目标 App（含极速版）。 */
    val targetApps: List<Pair<String, String>> = listOf(
        "抖音" to "com.ss.android.ugc.aweme",
        "抖音极速" to "com.ss.android.ugc.aweme.lite",
        "B站" to "tv.danmaku.bili",
        "快手" to "com.smile.gifmaker",
        "快手极速" to "com.kuaishou.nebula",
        "小红书" to "com.xingin.xhs",
    )

    /** 摇杆兼容模式只在 Android 14 以下需要悬浮窗权限。 */
    val needsOverlayStep: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    val needsNotificationPermission: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val isXiaomiFamily: Boolean
        get() = listOf(Build.MANUFACTURER, Build.BRAND)
            .map { it.trim().lowercase(Locale.ROOT) }
            .any { it.contains("xiaomi") || it.contains("redmi") || it.contains("poco") }

    fun state(context: Context): SetupChecklist.State = SetupChecklist.State(
        gamepadConnected = GamepadScanner.getConnectedGamepads().isNotEmpty(),
        accessibilityEnabled = AccessibilityServiceStatus.isEnabled(context),
        overlayGranted = if (needsOverlayStep) Settings.canDrawOverlays(context) else null,
        notificationGranted = if (needsNotificationPermission) notificationsEnabled(context) else null,
        batteryUnrestricted = isIgnoringBatteryOptimizations(context),
    )

    fun summary(context: Context): SetupChecklist.Summary = SetupChecklist.evaluate(state(context))

    fun notificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun installedTargetApps(context: Context): List<Pair<String, Intent>> =
        targetApps.mapNotNull { (label, pkg) ->
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { label to it }
        }

    // ---------------- 跳转 ----------------

    fun openAccessibilitySettings(context: Context) {
        safeStart(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openOverlaySettings(context: Context) {
        safeStart(
            context,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()),
        )
    }

    fun openAppDetails(context: Context) {
        safeStart(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
        )
    }

    /** 首次弹系统授权框；被拒绝过（不再弹框）时转到本应用通知设置页。 */
    fun requestNotifications(activity: Activity) {
        if (!needsNotificationPermission) return
        val granted = activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && !alreadyAskedNotifications(activity)) {
            markAskedNotifications(activity)
            activity.requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS,
            )
            return
        }
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
        if (!safeStart(activity, intent, toastOnFailure = false)) openAppDetails(activity)
    }

    /** 非 Play 渠道分发，直接请求电池优化豁免对用户最省事。 */
    @SuppressLint("BatteryLife")
    fun openBatteryWhitelist(context: Context) {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            "package:${context.packageName}".toUri(),
        )
        if (safeStart(context, direct, toastOnFailure = false)) return
        if (safeStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), toastOnFailure = false)) return
        Toast.makeText(context, R.string.battery_desc, Toast.LENGTH_LONG).show()
    }

    // ---------------- 控制服务 ----------------

    fun startControl(context: Context) {
        val intent = Intent(context, GamepadInputService::class.java).apply {
            action = GamepadInputService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stopControl(context: Context) {
        context.startService(
            Intent(context, GamepadInputService::class.java).apply {
                action = GamepadInputService.ACTION_STOP
            },
        )
    }

    /** 打开目标 App；无障碍已开时顺手开启控制，用户切过去就能直接用手柄。 */
    fun launchTarget(context: Context, launchIntent: Intent) {
        if (!GamepadInputService.isRunning && AccessibilityServiceStatus.isEnabled(context)) {
            startControl(context)
        }
        safeStart(context, launchIntent)
    }

    private fun safeStart(context: Context, intent: Intent, toastOnFailure: Boolean = true): Boolean =
        try {
            // 系统设置页等外部界面一律开在独立任务里：若对方崩溃（如被精简的
            // 三星无障碍设置），系统只清理它自己的任务，不会连带关掉引导页。
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            if (toastOnFailure) {
                Toast.makeText(context, R.string.open_settings_failed, Toast.LENGTH_SHORT).show()
            }
            false
        }

    private const val UI_PREFS = "ui_prefs"
    private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    private const val KEY_ONBOARDING_DONE = "onboarding_done"

    private fun uiPrefs(context: Context) =
        context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)

    private fun alreadyAskedNotifications(context: Context): Boolean =
        uiPrefs(context).getBoolean(KEY_ASKED_NOTIFICATIONS, false)

    private fun markAskedNotifications(context: Context) {
        uiPrefs(context).edit { putBoolean(KEY_ASKED_NOTIFICATIONS, true) }
    }

    fun isOnboardingDone(context: Context): Boolean =
        uiPrefs(context).getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingDone(context: Context) {
        uiPrefs(context).edit { putBoolean(KEY_ONBOARDING_DONE, true) }
    }
}
