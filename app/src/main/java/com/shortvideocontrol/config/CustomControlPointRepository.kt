package com.shortvideocontrol.config

import android.content.Context
import androidx.core.content.edit
import com.shortvideocontrol.accessibility.PageLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 用户自定义控制点存储
 */
class CustomControlPointRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(): List<CustomControlPoint> {
        val json = prefs.getString(KEY_POINTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { index ->
                arr.optJSONObject(index)?.let(::parsePoint)
            }
        } catch (_: Exception) { emptyList() }
    }

    fun getForContext(appPackage: String, layout: PageLayout): List<CustomControlPoint> {
        return CustomControlPointSelector.matchingForContext(getAll(), appPackage, layout)
    }

    fun getByKeyCode(keyCode: Int, appPackage: String, layout: PageLayout): CustomControlPoint? {
        return CustomControlPointSelector.selectByKeyCode(
            points = getAll(),
            keyCode = keyCode,
            appPackage = appPackage,
            layout = layout,
        )
    }

    fun save(point: CustomControlPoint) {
        val coordinates = NormalizedCoordinates.fromRatios(point.xRatio, point.yRatio)
            ?: return
        val all = getAll().toMutableList()
        val existing = all.indexOfFirst { it.id == point.id }
        if (existing >= 0) all.removeAt(existing)
        all.add(
            point.copy(
                appPackage = CustomControlPointSelector.normalizeAppPackage(point.appPackage),
                xRatio = coordinates.xRatio,
                yRatio = coordinates.yRatio,
            )
        )
        persist(all)
    }

    fun delete(id: String) {
        val all = getAll().toMutableList()
        all.removeAll { it.id == id }
        persist(all)
    }

    fun generateId(): String = UUID.randomUUID().toString().take(8)

    // ---------------- 配置导入导出 ----------------

    fun exportJsonArray(): JSONArray = encodePoints(getAll())

    /** 用导入的记录整体替换现有列表（调用方已完成解码校验） */
    fun replaceAll(points: List<CustomControlPoint>) = persist(points)

    /** 解码外部 JSON 数组；沿用严格记录级校验，无效记录被丢弃 */
    fun decodePoints(arr: JSONArray): List<CustomControlPoint> =
        (0 until arr.length()).mapNotNull { index ->
            arr.optJSONObject(index)?.let(::parsePoint)
        }

    private fun persist(list: List<CustomControlPoint>) {
        prefs.edit { putString(KEY_POINTS, encodePoints(list).toString()) }
    }

    private fun encodePoints(list: List<CustomControlPoint>): JSONArray {
        val arr = JSONArray()
        for (cp in list) {
            arr.put(JSONObject().apply {
                put("id", cp.id)
                put("name", cp.name)
                put("appPackage", cp.appPackage)
                put("pageLayout", cp.pageLayout.name)
                put("gestureType", cp.gestureType.name)
                put("xRatio", cp.xRatio.toDouble())
                put("yRatio", cp.yRatio.toDouble())
                put("boundKeyCode", cp.boundKeyCode ?: -1)
            })
        }
        return arr
    }

    private fun parsePoint(obj: JSONObject): CustomControlPoint? {
        return try {
            CustomControlPointRecordDecoder.decode(
                id = obj.getString("id"),
                name = obj.getString("name"),
                appPackage = obj.getString("appPackage"),
                pageLayoutName = obj.getString("pageLayout"),
                gestureTypeName = obj.getString("gestureType"),
                xRatio = obj.getDouble("xRatio").toFloat(),
                yRatio = obj.getDouble("yRatio").toFloat(),
                boundKeyCode = obj.optInt("boundKeyCode", -1),
            )
        } catch (_: Exception) { null }
    }

    companion object {
        private const val PREFS_NAME = "custom_control_points"
        private const val KEY_POINTS = "points"
    }
}

/**
 * Strict record-level decoding for persisted custom controls. A malformed
 * record must not broaden itself into a global tap binding.
 */
internal object CustomControlPointRecordDecoder {

    fun decode(
        id: String?,
        name: String?,
        appPackage: String?,
        pageLayoutName: String?,
        gestureTypeName: String?,
        xRatio: Float?,
        yRatio: Float?,
        boundKeyCode: Int?,
    ): CustomControlPoint? {
        val normalizedId = id?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val normalizedName = name?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val configuredPackage = appPackage?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val pageLayout = PageLayout.entries.firstOrNull { it.name == pageLayoutName } ?: return null
        val gestureType = GestureType.entries.firstOrNull { it.name == gestureTypeName } ?: return null
        val coordinates = NormalizedCoordinates.fromRatios(xRatio ?: return null, yRatio ?: return null)
            ?: return null

        return CustomControlPoint(
            id = normalizedId,
            name = normalizedName,
            appPackage = CustomControlPointSelector.normalizeAppPackage(configuredPackage),
            pageLayout = pageLayout,
            gestureType = gestureType,
            xRatio = coordinates.xRatio,
            yRatio = coordinates.yRatio,
            boundKeyCode = boundKeyCode?.takeIf { it >= 0 },
        )
    }
}
