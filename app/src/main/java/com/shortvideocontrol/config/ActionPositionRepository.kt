package com.shortvideocontrol.config

import android.content.Context
import androidx.core.content.edit
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageLayout
import org.json.JSONObject
import java.util.Locale

/**
 * 自定义点击位置存储
 * 按 app 包名 + 页面布局类型为 key，存储各指令（点赞/评论/收藏…）的屏幕坐标比例。
 * 设置后执行指令时优先使用该坐标，未设置时走节点识别 + 默认坐标兜底。
 */
class ActionPositionRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)

    data class ActionPosition(
        val command: GamepadCommand,
        val xRatio: Float,
        val yRatio: Float,
    )

    /** 可校准位置的指令集合（点击类目标） */
    val calibratableCommands: List<GamepadCommand> = listOf(
        GamepadCommand.LIKE,
        GamepadCommand.OPEN_COMMENTS,
        GamepadCommand.COLLECT,
        GamepadCommand.FOLLOW,
        GamepadCommand.SHARE,
    )

    fun getPosition(appPackage: String, layout: PageLayout, command: GamepadCommand): ActionPosition? {
        val obj = loadPositions(appPackage, layout) ?: return null
        return parsePosition(obj, command)
    }

    private fun parsePosition(obj: JSONObject, command: GamepadCommand): ActionPosition? {
        return try {
            val pos = obj.optJSONObject(command.name) ?: return null
            val coordinates = NormalizedCoordinates.fromRatios(
                pos.getDouble("x").toFloat(),
                pos.getDouble("y").toFloat(),
            ) ?: return null
            ActionPosition(command, coordinates.xRatio, coordinates.yRatio)
        } catch (_: Exception) {
            null
        }
    }

    fun getAllPositions(appPackage: String, layout: PageLayout): List<ActionPosition> {
        val obj = loadPositions(appPackage, layout) ?: return emptyList()
        return obj.keys().asSequence().mapNotNull { name ->
            val command = GamepadCommand.entries.find { it.name == name } ?: return@mapNotNull null
            parsePosition(obj, command)
        }.toList()
    }

    fun savePosition(appPackage: String, layout: PageLayout, position: ActionPosition) {
        val coordinates = NormalizedCoordinates.fromRatios(position.xRatio, position.yRatio)
            ?: return
        val key = storageKey(appPackage, layout)
        val existing = loadPositions(appPackage, layout) ?: JSONObject()
        existing.put(position.command.name, JSONObject().apply {
            put("x", coordinates.xRatio.toDouble())
            put("y", coordinates.yRatio.toDouble())
        })
        prefs.edit { putString(key, existing.toString()) }
    }

    fun clearAll(appPackage: String, layout: PageLayout) {
        // Keep an explicit empty v3 value so cleared v2 data is not imported again.
        prefs.edit { putString(storageKey(appPackage, layout), "{}") }
    }

    // ---------------- 配置导入导出 ----------------

    /** 导出全部已存组（含显式清空标记），key 为 `host|LAYOUT` */
    fun exportRaw(): Map<String, String> =
        prefs.all.entries.mapNotNull { (key, value) ->
            val json = value as? String ?: return@mapNotNull null
            parseObject(json)?.let { key to it.toString() }
        }.toMap()

    /**
     * 导入位置组；逐组/逐条严格校验：key 必须是合法 `host|LAYOUT`，
     * 每条位置的指令名与坐标必须有效，无效条目被丢弃。返回写入的组数。
     */
    fun importRaw(groups: Map<String, String>): Int {
        var imported = 0
        prefs.edit {
            for ((key, json) in groups) {
                val sanitizedKey = sanitizeStorageKey(key) ?: continue
                val source = parseObject(json) ?: continue
                val sanitized = JSONObject()
                source.keys().forEach { name ->
                    val command = GamepadCommand.entries.find { it.name == name }
                        ?: return@forEach
                    val pos = source.optJSONObject(name) ?: return@forEach
                    val coordinates = NormalizedCoordinates.fromRatios(
                        pos.optDouble("x", Double.NaN).toFloat(),
                        pos.optDouble("y", Double.NaN).toFloat(),
                    ) ?: return@forEach
                    sanitized.put(command.name, JSONObject().apply {
                        put("x", coordinates.xRatio.toDouble())
                        put("y", coordinates.yRatio.toDouble())
                    })
                }
                putString(sanitizedKey, sanitized.toString())
                imported++
            }
        }
        return imported
    }

    /** 校验并规范化导入的存储 key（`host|LAYOUT`），非法返回 null */
    private fun sanitizeStorageKey(key: String): String? {
        val parts = key.split('|')
        if (parts.size != 2) return null
        val host = parts[0].trim().lowercase(Locale.ROOT)
        if (host.isEmpty() || host.contains(':')) return null
        val layout = PageLayout.entries.firstOrNull { it.name == parts[1] } ?: return null
        return "$host|${layout.name}"
    }

    private fun loadPositions(appPackage: String, layout: PageLayout): JSONObject? {
        val key = storageKey(appPackage, layout)
        prefs.getString(key, null)?.let(::parseObject)?.let { return it }

        val legacyJson = legacyPrefs.getString(legacyStorageKey(appPackage, layout), null)
            ?: return null
        val migrated = parseObject(legacyJson) ?: return null
        prefs.edit { putString(key, migrated.toString()) }
        return migrated
    }

    private fun parseObject(json: String): JSONObject? = try {
        JSONObject(json)
    } catch (_: Exception) {
        null
    }

    companion object {
        // v3 isolates full host packages; v2 remains a read-only migration source.
        private const val PREFS_NAME = "action_positions_v3"
        private const val LEGACY_PREFS_NAME = "action_positions_v2"

        internal fun storageKey(appPackage: String, layout: PageLayout): String {
            val hostPackage = appPackage.trim()
                .substringBefore(':')
                .trim()
                .lowercase(Locale.ROOT)
            return "$hostPackage|${layout.name}"
        }

        internal fun legacyStorageKey(appPackage: String, layout: PageLayout): String =
            "${appPackage.substringAfterLast(".")}_${layout.name}"
    }
}
