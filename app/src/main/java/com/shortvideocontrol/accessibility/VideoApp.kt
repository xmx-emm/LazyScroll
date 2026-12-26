package com.shortvideocontrol.accessibility

import java.util.Locale

/**
 * 页面识别使用的应用类型。supportsControl 明确区分“能识别”与“允许拦截输入”。
 */
enum class VideoApp(
    val packageKeywords: List<String>,
    val displayName: String,
    /** Whether input may be consumed for this app. Recognition alone is not permission. */
    val supportsControl: Boolean,
) {
    DOUYIN(listOf("douyin", "aweme"), "抖音", true),
    // The mainland Android package is tv.danmaku.bili; the broad token is retained
    // for recognition/diagnostics, while input control still uses the exact allowlist below.
    BILIBILI(listOf("tv.danmaku.bili", "bilibili"), "哔哩哔哩", true),
    KUAISHOU(listOf("smile.gifmaker", "kuaishou"), "快手", true),
    XIAOHONGSHU(listOf("xingin.xhs", "xiaohongshu"), "小红书", true),
    // Kept for package recognition in diagnostics/tests, but never enters the control pipeline.
    WEISHI(listOf("tencent.weishi"), "微视", false),
    YOUTUBE(listOf("google.android.youtube"), "YouTube", false),
    UNKNOWN(emptyList(), "未知", false);

    companion object {
        private val CONTROL_PACKAGES = mapOf(
            DOUYIN to setOf("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite"),
            BILIBILI to setOf("tv.danmaku.bili"),
            KUAISHOU to setOf("com.smile.gifmaker", "com.kuaishou.nebula"),
            XIAOHONGSHU to setOf("com.xingin.xhs"),
        )

        /** Exact package allowlist for input consumption; forks remain recognition-only. */
        fun isControlPackage(packageName: String): Boolean {
            val normalized = packageName.substringBefore(':').trim().lowercase(Locale.ROOT)
            val app = fromPackage(normalized)
            return app.supportsControl && normalized in CONTROL_PACKAGES[app].orEmpty()
        }

        fun fromPackage(packageName: String): VideoApp {
            val pkg = packageName.substringBefore(':').trim().lowercase(Locale.ROOT)
            if (pkg.isEmpty()) return UNKNOWN
            return entries.find { app ->
                app != UNKNOWN && app.packageKeywords.any { keyword ->
                    matchesPackageBoundary(pkg, keyword)
                }
            } ?: UNKNOWN
        }

        /**
         * Match complete package-name segments, including qualified multi-segment hints.
         * This keeps known forks such as `PACKAGE_KEYWORD.variant` working without treating
         * unrelated names like `awemeplayer` or `bilibilihelper` as supported apps.
         */
        private fun matchesPackageBoundary(packageName: String, keyword: String): Boolean =
            packageName == keyword ||
                    packageName.startsWith("$keyword.") ||
                    packageName.endsWith(".$keyword") ||
                    packageName.contains(".$keyword.")
    }
}
