package com.shortvideocontrol.config

import android.content.Context
import androidx.core.content.edit
import com.shortvideocontrol.accessibility.VideoApp

/**
 * 控制相关开关设置
 */
object ControlPreferences {

    private const val PREFS = "control_prefs"
    private const val KEY_SHOW_BOUNDS = "show_control_bounds"
    private const val KEY_HUD_ENABLED = "hud_enabled"
    private const val KEY_LEGEND_ENABLED = "legend_enabled"
    private const val KEY_HIGHLIGHT_ENABLED = "highlight_enabled"
    private const val KEY_JOYCON_SIDEWAYS = "joycon_sideways"
    private const val KEY_HUD_AT_BOTTOM = "hud_at_bottom"
    private const val KEY_HUD_SCALE_PERCENT = "hud_scale_percent"
    private const val KEY_HUD_OPACITY_PERCENT = "hud_opacity_percent"
    private const val KEY_HUD_FEEDBACK_DURATION_MS = "hud_feedback_duration_ms"
    private const val KEY_COMBO_PAUSE_ENABLED = "combo_pause_enabled"
    // 反向存储（记"已禁用"），保证新识别的 App 默认受控
    private const val KEY_APP_CONTROL_DISABLED_PREFIX = "app_control_disabled_"

    const val HUD_SCALE_DEFAULT = 100
    const val HUD_SCALE_MIN = 80
    const val HUD_SCALE_MAX = 140
    const val HUD_OPACITY_DEFAULT = 90
    const val HUD_OPACITY_MIN = 40
    const val HUD_OPACITY_MAX = 100
    const val HUD_DURATION_DEFAULT_MS = 1600L
    const val HUD_DURATION_MIN_MS = 800L
    const val HUD_DURATION_MAX_MS = 4000L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 调试：显示识别到的控件区域 */
    fun isShowBoundsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_BOUNDS, false)

    fun setShowBoundsEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_SHOW_BOUNDS, enabled) }

    /** 顶部状态提示条 */
    fun isHudEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HUD_ENABLED, true)

    fun setHudEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_HUD_ENABLED, enabled) }

    /** 屏幕键位提示（贴在真实按钮旁；Select+Start 长按关闭） */
    fun isLegendEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LEGEND_ENABLED, true)

    fun setLegendEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_LEGEND_ENABLED, enabled) }

    /** 选中项高亮边框 */
    fun isHighlightEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIGHLIGHT_ENABLED, true)

    fun setHighlightEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_HIGHLIGHT_ENABLED, enabled) }

    /** JoyCon 横握模式：开=HAT 原样（横握），关=竖握 90° 补偿。Xbox 两种模式都是原样。 */
    fun isJoyconSidewaysEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_JOYCON_SIDEWAYS, false)

    fun setJoyconSidewaysEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_JOYCON_SIDEWAYS, enabled) }

    // ---------------- HUD 外观 ----------------

    /** HUD 显示在屏幕底部（默认顶部） */
    fun isHudAtBottom(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HUD_AT_BOTTOM, false)

    fun setHudAtBottom(context: Context, atBottom: Boolean) =
        prefs(context).edit { putBoolean(KEY_HUD_AT_BOTTOM, atBottom) }

    /** HUD 缩放百分比（80–140） */
    fun getHudScalePercent(context: Context): Int =
        prefs(context).getInt(KEY_HUD_SCALE_PERCENT, HUD_SCALE_DEFAULT)
            .coerceIn(HUD_SCALE_MIN, HUD_SCALE_MAX)

    fun setHudScalePercent(context: Context, percent: Int) =
        prefs(context).edit {
            putInt(KEY_HUD_SCALE_PERCENT, percent.coerceIn(HUD_SCALE_MIN, HUD_SCALE_MAX))
        }

    /** HUD 背景不透明度百分比（40–100） */
    fun getHudOpacityPercent(context: Context): Int =
        prefs(context).getInt(KEY_HUD_OPACITY_PERCENT, HUD_OPACITY_DEFAULT)
            .coerceIn(HUD_OPACITY_MIN, HUD_OPACITY_MAX)

    fun setHudOpacityPercent(context: Context, percent: Int) =
        prefs(context).edit {
            putInt(KEY_HUD_OPACITY_PERCENT, percent.coerceIn(HUD_OPACITY_MIN, HUD_OPACITY_MAX))
        }

    /** 操作反馈提示的显示时长（毫秒，800–4000）；模式提示在此基础上略长 */
    fun getHudFeedbackDurationMs(context: Context): Long =
        prefs(context).getLong(KEY_HUD_FEEDBACK_DURATION_MS, HUD_DURATION_DEFAULT_MS)
            .coerceIn(HUD_DURATION_MIN_MS, HUD_DURATION_MAX_MS)

    fun setHudFeedbackDurationMs(context: Context, durationMs: Long) =
        prefs(context).edit {
            putLong(
                KEY_HUD_FEEDBACK_DURATION_MS,
                durationMs.coerceIn(HUD_DURATION_MIN_MS, HUD_DURATION_MAX_MS),
            )
        }

    // ---------------- 控制范围 ----------------

    /** SELECT+START 长按暂停/恢复控制 */
    fun isComboPauseEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COMBO_PAUSE_ENABLED, true)

    fun setComboPauseEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_COMBO_PAUSE_ENABLED, enabled) }

    /** 单个受支持 App 是否启用控制（默认启用；关闭后该 App 内手柄按键全部放行） */
    fun isAppControlEnabled(context: Context, app: VideoApp): Boolean =
        app.supportsControl &&
            !prefs(context).getBoolean(KEY_APP_CONTROL_DISABLED_PREFIX + app.name, false)

    fun setAppControlEnabled(context: Context, app: VideoApp, enabled: Boolean) {
        if (!app.supportsControl) return
        prefs(context).edit { putBoolean(KEY_APP_CONTROL_DISABLED_PREFIX + app.name, !enabled) }
    }

    /** 导出用：当前被禁用的 App 名称列表 */
    fun disabledApps(context: Context): List<String> =
        VideoApp.entries.filter { it.supportsControl && !isAppControlEnabled(context, it) }
            .map { it.name }
}
