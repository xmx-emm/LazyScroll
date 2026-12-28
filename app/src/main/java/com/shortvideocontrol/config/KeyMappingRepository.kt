package com.shortvideocontrol.config

import android.content.Context
import android.view.KeyEvent
import androidx.core.content.edit
import com.shortvideocontrol.accessibility.GamepadCommand
import org.json.JSONObject

/**
 * 手柄键位映射配置（keyCode -> GamepadCommand）
 * 同一指令可绑定多个按键；同一按键只能绑定一个指令
 */
class KeyMappingRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cache: KeyMappingCacheEntry? = null

    fun getMappings(): Map<Int, GamepadCommand> {
        val serialized = readSerializedMappings()
        cache?.mappingsFor(serialized)?.let { return it }
        val loaded = load(serialized)
        cache = KeyMappingCacheEntry(serialized, loaded)
        return loaded
    }

    private fun readSerializedMappings(): String? = try {
        prefs.getString(KEY_MAPPINGS, null)
    } catch (_: ClassCastException) {
        null
    }

    private fun load(jsonStr: String?): Map<Int, GamepadCommand> {
        jsonStr ?: return getDefaultMappings()
        return try {
            val json = JSONObject(jsonStr)
            val map = mutableMapOf<Int, GamepadCommand>()
            json.keys().forEach { key ->
                val keyCode = key.toIntOrNull() ?: return@forEach
                val name = json.optString(key, "")
                GamepadCommand.entries.find { it.name == name }?.let { map[keyCode] = it }
            }
            // 投币是后加的指令：旧配置里没有它，R3 也空着时补上；用户改过之后不再补
            if (map.isNotEmpty() && !prefs.getBoolean(KEY_COIN_SEEDED, false)) withCoinKey(map)
            else map.ifEmpty { getDefaultMappings() }
        } catch (_: Exception) {
            getDefaultMappings()
        }
    }

    fun saveMappings(mappings: Map<Int, GamepadCommand>) {
        val snapshot = mappings.toMap()
        val json = JSONObject()
        snapshot.forEach { (keyCode, command) -> json.put(keyCode.toString(), command.name) }
        val serialized = json.toString()
        prefs.edit {
            putString(KEY_MAPPINGS, serialized)
            putBoolean(KEY_COIN_SEEDED, true)
        }
        cache = KeyMappingCacheEntry(serialized, snapshot)
    }

    fun setMapping(keyCode: Int, command: GamepadCommand) {
        val current = getMappings().toMutableMap()
        current[keyCode] = command
        saveMappings(current)
    }

    fun removeKey(keyCode: Int) {
        val current = getMappings().toMutableMap()
        current.remove(keyCode)
        saveMappings(current)
    }

    fun resetToDefault() = saveMappings(getDefaultMappings())

    /**
     * 默认键位（以 Xbox 布局为基准，兼容 PS / Switch / 第三方手柄的通用键码）
     */
    fun getDefaultMappings(): Map<Int, GamepadCommand> = mapOf(
        KeyEvent.KEYCODE_DPAD_UP to GamepadCommand.NAV_UP,
        KeyEvent.KEYCODE_DPAD_DOWN to GamepadCommand.NAV_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT to GamepadCommand.NAV_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT to GamepadCommand.NAV_RIGHT,

        KeyEvent.KEYCODE_BUTTON_A to GamepadCommand.CONFIRM,
        KeyEvent.KEYCODE_DPAD_CENTER to GamepadCommand.CONFIRM,
        KeyEvent.KEYCODE_BUTTON_B to GamepadCommand.BACK,
        KeyEvent.KEYCODE_BUTTON_X to GamepadCommand.LIKE,
        KeyEvent.KEYCODE_BUTTON_Y to GamepadCommand.OPEN_COMMENTS,

        KeyEvent.KEYCODE_BUTTON_R1 to GamepadCommand.COLLECT,
        KeyEvent.KEYCODE_BUTTON_L1 to GamepadCommand.FOLLOW,
        KeyEvent.KEYCODE_BUTTON_R2 to GamepadCommand.FAST_SCROLL_DOWN,
        KeyEvent.KEYCODE_BUTTON_L2 to GamepadCommand.FAST_SCROLL_UP,

        KeyEvent.KEYCODE_BUTTON_START to GamepadCommand.PLAY_PAUSE,
        KeyEvent.KEYCODE_BUTTON_SELECT to GamepadCommand.SHARE,
        KeyEvent.KEYCODE_BUTTON_THUMBL to GamepadCommand.PLAY_PAUSE,
        KeyEvent.KEYCODE_BUTTON_THUMBR to GamepadCommand.COIN,

        // 部分第三方手柄使用数字键码
        KeyEvent.KEYCODE_BUTTON_1 to GamepadCommand.CONFIRM,
        KeyEvent.KEYCODE_BUTTON_2 to GamepadCommand.BACK,
    )

    companion object {
        private const val PREFS_NAME = "key_mapping"

        // v2: 值由 VideoAction 改为 GamepadCommand，换 key 使旧数据自然失效
        private const val KEY_MAPPINGS = "mappings_v2"
        private const val KEY_COIN_SEEDED = "coin_seeded"

        internal fun withCoinKey(map: Map<Int, GamepadCommand>): Map<Int, GamepadCommand> =
            if (GamepadCommand.COIN in map.values || KeyEvent.KEYCODE_BUTTON_THUMBR in map) map
            else map + (KeyEvent.KEYCODE_BUTTON_THUMBR to GamepadCommand.COIN)
    }
}

internal class KeyMappingCacheEntry(
    private val serialized: String?,
    private val mappings: Map<Int, GamepadCommand>,
) {
    fun mappingsFor(currentSerialized: String?): Map<Int, GamepadCommand>? =
        mappings.takeIf { currentSerialized == serialized }
}
