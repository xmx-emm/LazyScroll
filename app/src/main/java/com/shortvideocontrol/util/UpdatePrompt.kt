package com.shortvideocontrol.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.net.toUri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.shortvideocontrol.BuildConfig
import com.shortvideocontrol.R

/** 更新检查的界面部分：自动检查的开关与频率、新版本弹窗、打开下载页 */
object UpdatePrompt {

    private const val PREFS = "update_prefs"
    private const val KEY_AUTO_CHECK = "auto_check"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private var autoChecking = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAutoCheckEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO_CHECK, true)

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_AUTO_CHECK, enabled) }
    }

    /** 引导完成前不联网，保证用户先看到联网说明；失败时静默，下次打开再试 */
    fun autoCheck(activity: Activity) {
        val lastCheck = prefs(activity).getLong(KEY_LAST_CHECK, 0L)
        if (autoChecking || !SetupEnvironment.isOnboardingDone(activity) ||
            !UpdateChecker.isAutoCheckDue(isAutoCheckEnabled(activity), lastCheck, System.currentTimeMillis())
        ) {
            return
        }
        autoChecking = true
        UpdateChecker.check(BuildConfig.VERSION_CODE) { result ->
            autoChecking = false
            // 界面已退出时不记录时间，避免这次发现的新版本被吞掉
            if (activity.isFinishing || activity.isDestroyed) return@check
            if (result !is UpdateChecker.Result.Failed) markChecked(activity)
            if (result is UpdateChecker.Result.Available) showDialog(activity, result)
        }
    }

    fun manualCheck(activity: Activity, onFinished: () -> Unit) {
        UpdateChecker.check(BuildConfig.VERSION_CODE) { result ->
            if (activity.isFinishing || activity.isDestroyed) return@check
            onFinished()
            if (result !is UpdateChecker.Result.Failed) markChecked(activity)
            when (result) {
                is UpdateChecker.Result.UpToDate -> toast(activity, R.string.update_latest)
                is UpdateChecker.Result.Failed -> toast(activity, R.string.update_check_failed)
                is UpdateChecker.Result.Available -> showDialog(activity, result)
            }
        }
    }

    private fun markChecked(context: Context) {
        prefs(context).edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
    }

    private fun showDialog(activity: Activity, result: UpdateChecker.Result.Available) {
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_available_title, result.info.versionName))
            .setMessage(result.info.notes.ifEmpty { activity.getString(R.string.update_available_default) })
            .setNegativeButton(R.string.update_later, null)
        result.urls[UpdateChecker.Source.GITHUB]?.let { url ->
            builder.setPositiveButton(R.string.update_download_github) { _, _ -> open(activity, url) }
        }
        result.urls[UpdateChecker.Source.GITEE]?.let { url ->
            builder.setNeutralButton(R.string.update_download_gitee) { _, _ -> open(activity, url) }
        }
        builder.show()
    }

    private fun open(activity: Activity, url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: Exception) {
            toast(activity, R.string.update_open_failed)
        }
    }

    private fun toast(context: Context, message: Int) =
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
