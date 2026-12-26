package com.shortvideocontrol.config

import android.content.Context
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.VideoApp
import org.json.JSONObject

/**
 * 全量配置备份/恢复（键位映射、自定义控制点、校准位置、控制偏好）。
 *
 * 导入是失败关闭的：整体格式/版本不符时不做任何修改；
 * 各节内部沿用记录级严格校验，无效记录被丢弃而不是放宽。
 */
object ConfigTransfer {

    const val FORMAT = "shortvideocontrol-config"
    const val VERSION = 1

    data class ImportResult(
        val keyMappings: Int,
        val customPoints: Int,
        val positionGroups: Int,
    )

    fun export(context: Context): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("exportedAtMs", System.currentTimeMillis())

        val mappings = JSONObject()
        KeyMappingRepository(context).getMappings().forEach { (keyCode, command) ->
            mappings.put(keyCode.toString(), command.name)
        }
        root.put("keyMappings", mappings)

        root.put("customControlPoints", CustomControlPointRepository(context).exportJsonArray())

        val positions = JSONObject()
        ActionPositionRepository(context).exportRaw().forEach { (key, json) ->
            positions.put(key, JSONObject(json))
        }
        root.put("actionPositions", positions)

        root.put("preferences", JSONObject().apply {
            put("hudEnabled", ControlPreferences.isHudEnabled(context))
            put("legendEnabled", ControlPreferences.isLegendEnabled(context))
            put("highlightEnabled", ControlPreferences.isHighlightEnabled(context))
            put("joyconSideways", ControlPreferences.isJoyconSidewaysEnabled(context))
            put("hudAtBottom", ControlPreferences.isHudAtBottom(context))
            put("hudScalePercent", ControlPreferences.getHudScalePercent(context))
            put("hudOpacityPercent", ControlPreferences.getHudOpacityPercent(context))
            put("hudFeedbackDurationMs", ControlPreferences.getHudFeedbackDurationMs(context))
            put("comboPauseEnabled", ControlPreferences.isComboPauseEnabled(context))
            put("disabledApps", org.json.JSONArray(ControlPreferences.disabledApps(context)))
        })
        return root.toString(2)
    }

    /** 返回 null 表示文件整体无效，未做任何修改 */
    fun import(context: Context, json: String): ImportResult? {
        val root = parseEnvelope(json) ?: return null

        // 先完整解析校验，再统一持久化，避免半途失败留下部分状态
        val mappings = root.optJSONObject("keyMappings")?.let(::parseKeyMappings)
        val pointRepo = CustomControlPointRepository(context)
        val points = root.optJSONArray("customControlPoints")?.let(pointRepo::decodePoints)
        val positionGroups = root.optJSONObject("actionPositions")?.let(::collectPositionGroups)
        val prefsObj = root.optJSONObject("preferences")

        var mappingCount = 0
        if (!mappings.isNullOrEmpty()) {
            KeyMappingRepository(context).saveMappings(mappings)
            mappingCount = mappings.size
        }
        var pointCount = 0
        if (points != null) {
            pointRepo.replaceAll(points)
            pointCount = points.size
        }
        var groupCount = 0
        if (positionGroups != null) {
            groupCount = ActionPositionRepository(context).importRaw(positionGroups)
        }
        prefsObj?.let { applyPreferences(context, it) }
        return ImportResult(mappingCount, pointCount, groupCount)
    }

    // ---------------- 纯校验/解析（可 JVM 测试） ----------------

    internal fun parseEnvelope(json: String): JSONObject? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        if (root.optString("format") != FORMAT) return null
        if (root.optInt("version", -1) != VERSION) return null
        return root
    }

    /** 无效键码或未知指令名的条目被丢弃 */
    internal fun parseKeyMappings(obj: JSONObject): Map<Int, GamepadCommand> {
        val result = mutableMapOf<Int, GamepadCommand>()
        obj.keys().forEach { key ->
            val keyCode = key.toIntOrNull()?.takeIf { it > 0 } ?: return@forEach
            val command = GamepadCommand.entries.find { it.name == obj.optString(key) }
                ?: return@forEach
            result[keyCode] = command
        }
        return result
    }

    private fun collectPositionGroups(obj: JSONObject): Map<String, String> {
        val groups = mutableMapOf<String, String>()
        obj.keys().forEach { key ->
            val group = obj.optJSONObject(key) ?: return@forEach
            groups[key] = group.toString()
        }
        return groups
    }

    private fun applyPreferences(context: Context, obj: JSONObject) {
        if (obj.has("hudEnabled")) {
            ControlPreferences.setHudEnabled(context, obj.optBoolean("hudEnabled", true))
        }
        if (obj.has("legendEnabled")) {
            ControlPreferences.setLegendEnabled(context, obj.optBoolean("legendEnabled", true))
        }
        if (obj.has("highlightEnabled")) {
            ControlPreferences.setHighlightEnabled(context, obj.optBoolean("highlightEnabled", true))
        }
        if (obj.has("joyconSideways")) {
            ControlPreferences.setJoyconSidewaysEnabled(context, obj.optBoolean("joyconSideways", false))
        }
        if (obj.has("hudAtBottom")) {
            ControlPreferences.setHudAtBottom(context, obj.optBoolean("hudAtBottom", false))
        }
        if (obj.has("hudScalePercent")) {
            ControlPreferences.setHudScalePercent(
                context,
                obj.optInt("hudScalePercent", ControlPreferences.HUD_SCALE_DEFAULT),
            )
        }
        if (obj.has("hudOpacityPercent")) {
            ControlPreferences.setHudOpacityPercent(
                context,
                obj.optInt("hudOpacityPercent", ControlPreferences.HUD_OPACITY_DEFAULT),
            )
        }
        if (obj.has("hudFeedbackDurationMs")) {
            ControlPreferences.setHudFeedbackDurationMs(
                context,
                obj.optLong("hudFeedbackDurationMs", ControlPreferences.HUD_DURATION_DEFAULT_MS),
            )
        }
        if (obj.has("comboPauseEnabled")) {
            ControlPreferences.setComboPauseEnabled(
                context,
                obj.optBoolean("comboPauseEnabled", true),
            )
        }
        obj.optJSONArray("disabledApps")?.let { arr ->
            val disabled = (0 until arr.length()).mapNotNull { arr.optString(it) }.toSet()
            VideoApp.entries.filter { it.supportsControl }.forEach { app ->
                ControlPreferences.setAppControlEnabled(context, app, app.name !in disabled)
            }
        }
    }
}
