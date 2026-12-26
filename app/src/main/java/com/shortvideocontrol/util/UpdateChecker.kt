package com.shortvideocontrol.util

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 手动更新检查：拉取发布清单 JSON 并与当前 versionCode 比较。
 * 仅在用户主动点击「检查更新」时访问网络；清单地址通过 BuildConfig 配置。
 *
 * 清单格式（update.json）：
 * `{"versionCode": 4, "versionName": "2.0", "url": "https://...", "notes": "..."}`
 */
object UpdateChecker {

    private const val MAX_MANIFEST_BYTES = 64 * 1024

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val url: String,
        val notes: String,
    )

    sealed class Result {
        data object UpToDate : Result()
        data class Available(val info: UpdateInfo) : Result()
        data object Failed : Result()
    }

    fun check(manifestUrl: String, currentVersionCode: Int, callback: (Result) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        Thread {
            val result = try {
                val info = fetchManifest(manifestUrl)
                when {
                    info == null -> Result.Failed
                    info.versionCode > currentVersionCode -> Result.Available(info)
                    else -> Result.UpToDate
                }
            } catch (_: Exception) {
                Result.Failed
            }
            mainHandler.post { callback(result) }
        }.start()
    }

    private fun fetchManifest(manifestUrl: String): UpdateInfo? {
        val connection = URL(manifestUrl).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.requestMethod = "GET"
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MAX_MANIFEST_BYTES) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray().toString(Charsets.UTF_8)
            }
            parseManifest(body)
        } finally {
            connection.disconnect()
        }
    }

    /** 纯解析：字段缺失或非法返回 null */
    internal fun parseManifest(json: String): UpdateInfo? {
        return try {
            val obj = JSONObject(json)
            val versionCode = obj.optInt("versionCode", -1)
            val versionName = obj.optString("versionName")
            val url = obj.optString("url")
            if (versionCode <= 0 || versionName.isEmpty() || !url.startsWith("https://")) {
                return null
            }
            UpdateInfo(
                versionCode = versionCode,
                versionName = versionName,
                url = url,
                notes = obj.optString("notes"),
            )
        } catch (_: Exception) {
            null
        }
    }
}
