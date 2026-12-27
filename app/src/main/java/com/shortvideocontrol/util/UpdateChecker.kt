package com.shortvideocontrol.util

import android.os.Handler
import android.os.Looper
import com.shortvideocontrol.BuildConfig
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * 更新检查：同时拉取 GitHub 与 Gitee 的发布清单，与当前 versionCode 比较。
 * 只下载清单 JSON，不上传任何数据；APK 由用户在浏览器里自行下载安装。
 *
 * 清单格式（Release 附件 latest.json）：
 * `{"versionCode": 5, "versionName": "2.0.1", "url": "https://...", "notes": "..."}`
 */
object UpdateChecker {

    private const val MAX_MANIFEST_BYTES = 64 * 1024
    const val AUTO_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

    /** 下载地址必须落在各自仓库的 Release 下，清单被篡改也不会跳去别处 */
    enum class Source(val manifestUrl: String, val downloadPrefix: String) {
        GITHUB(BuildConfig.UPDATE_GITHUB_MANIFEST, "https://github.com/xmx-emm/LazyScroll/releases/"),
        GITEE(BuildConfig.UPDATE_GITEE_MANIFEST, "https://gitee.com/mengxin_code/LazyScroll/releases/"),
    }

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val url: String,
        val notes: String,
    )

    sealed class Result {
        data object UpToDate : Result()

        /** [urls] 只含已提供该版本的来源：镜像还没同步好时不会给出失效的下载按钮 */
        data class Available(val info: UpdateInfo, val urls: Map<Source, String>) : Result()
        data object Failed : Result()
    }

    fun check(currentVersionCode: Int, callback: (Result) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        val executor = Executors.newFixedThreadPool(Source.entries.size)
        val pending = Source.entries.map { source ->
            source to executor.submit(Callable { fetchManifest(source) })
        }
        executor.shutdown()
        Thread {
            val manifests = pending.mapNotNull { (source, future) ->
                val info = try {
                    future.get()
                } catch (_: Exception) {
                    null
                }
                info?.let { source to it }
            }.toMap()
            val result = resolve(manifests, currentVersionCode)
            mainHandler.post { callback(result) }
        }.start()
    }

    /** 取各来源中最新的版本；全部失败才算失败 */
    internal fun resolve(manifests: Map<Source, UpdateInfo>, currentVersionCode: Int): Result {
        val newest = manifests.values.maxByOrNull { it.versionCode } ?: return Result.Failed
        if (newest.versionCode <= currentVersionCode) return Result.UpToDate
        return Result.Available(
            newest,
            manifests.filterValues { it.versionCode == newest.versionCode }.mapValues { it.value.url },
        )
    }

    /** 距上次成功检查满一天才自动检查；系统时间被往回调过时也允许检查 */
    internal fun isAutoCheckDue(enabled: Boolean, lastCheckMs: Long, nowMs: Long): Boolean =
        enabled && (nowMs < lastCheckMs || nowMs - lastCheckMs >= AUTO_CHECK_INTERVAL_MS)

    private fun fetchManifest(source: Source): UpdateInfo? {
        val connection = URL(source.manifestUrl).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.requestMethod = "GET"
            connection.useCaches = false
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
            parseManifest(body, source.downloadPrefix)
        } finally {
            connection.disconnect()
        }
    }

    /** 纯解析：字段缺失、非法或下载地址不在 [downloadPrefix] 下返回 null */
    internal fun parseManifest(json: String, downloadPrefix: String): UpdateInfo? {
        return try {
            val obj = JSONObject(json)
            val versionCode = obj.optInt("versionCode", -1)
            val versionName = obj.optString("versionName")
            val url = obj.optString("url")
            if (versionCode <= 0 || versionName.isEmpty() || !url.startsWith(downloadPrefix)) {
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
