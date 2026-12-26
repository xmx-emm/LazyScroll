package com.shortvideocontrol.util

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService

/**
 * 无障碍开关检测。MIUI 上 [AccessibilityManager.getEnabledAccessibilityServiceList]
 * 经常滞后或因 feedbackType=0 被过滤，所以同时看 Secure 设置和服务是否已绑定。
 */
object AccessibilityServiceStatus {

    const val SERVICE_CLASS = "com.shortvideocontrol.accessibility.ShortVideoAccessibilityService"
    const val ACTION_STATE_CHANGED = "com.shortvideocontrol.A11Y_STATE_CHANGED"
    const val EXTRA_CONNECTED = "connected"

    fun enabledInSecureSetting(
        settingValue: String?,
        packageName: String,
        className: String = SERVICE_CLASS,
    ): Boolean {
        if (settingValue.isNullOrBlank()) return false
        return settingValue.split(':').any { token ->
            matchesFlattenedComponent(token.trim(), packageName, className)
        }
    }

    fun matchesFlattenedComponent(
        flattened: String,
        packageName: String,
        className: String,
    ): Boolean {
        val slash = flattened.indexOf('/')
        if (slash <= 0 || slash == flattened.lastIndex) return false
        val pkg = flattened.substring(0, slash)
        var cls = flattened.substring(slash + 1)
        if (cls.startsWith('.')) cls = pkg + cls
        return pkg == packageName && cls == className
    }

    fun isEnabled(context: Context): Boolean {
        if (ShortVideoAccessibilityService.isRunning()) return true
        val pkg = context.packageName
        val setting = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        )
        if (enabledInSecureSetting(setting, pkg)) return true
        val expected = ComponentName(pkg, SERVICE_CLASS)
        return try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { info ->
                    val service = info.resolveInfo?.serviceInfo ?: return@any false
                    ComponentName(service.packageName, service.name) == expected
                }
        } catch (_: Exception) {
            false
        }
    }

    fun notifyStateChanged(context: Context, connected: Boolean) {
        context.sendBroadcast(
            Intent(ACTION_STATE_CHANGED).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_CONNECTED, connected)
            },
        )
    }
}
