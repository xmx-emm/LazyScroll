package com.shortvideocontrol.accessibility

import java.util.Locale

/** Fail-closed ownership checks between a detected page and the active accessibility root. */
internal object ActiveWindowPolicy {

    fun belongsToActiveWindow(
        page: PageContext,
        rootPackage: String,
        ownPackage: String,
        foregroundPackage: String,
        lastVideoPackage: String,
    ): Boolean {
        val rootHost = normalizePackage(rootPackage)
        val pageHost = normalizePackage(page.packageName)
        if (!page.isShortVideoApp || rootHost.isEmpty() || pageHost.isEmpty()) return false
        if (VideoApp.fromPackage(pageHost) != page.app) return false

        val rootApp = VideoApp.fromPackage(rootHost)
        if (rootHost == normalizePackage(ownPackage)) {
            val overlayHost = normalizePackage(
                foregroundPackage.ifEmpty { lastVideoPackage }
            )
            return overlayHost == pageHost
        }

        val transientWindow = isTransientSystemWindow(rootPackage)
        val unknownShareWindow = rootApp == VideoApp.UNKNOWN &&
                page.state == PageState.SHARE_PANEL
        if (transientWindow || unknownShareWindow) {
            val rememberedHost = normalizePackage(lastVideoPackage)
            return page.state == PageState.SHARE_PANEL && rememberedHost == pageHost
        }

        return rootHost == pageHost
    }

    /** Packages used by Android and OEM transient windows such as resolvers and share sheets. */
    fun isTransientSystemWindow(packageName: String): Boolean {
        val value = normalizePackage(packageName)
        return value == "android" ||
                value == "com.android.systemui" ||
                value == "com.android.intentresolver" ||
                value.startsWith("com.android.intentresolver.") ||
                value == "com.google.android.intentresolver" ||
                value == "com.google.android.permissioncontroller" ||
                value == "com.android.permissioncontroller" ||
                value == "com.android.documentsui" ||
                value == "com.miui.systemui" ||
                value == "com.miui.share" ||
                value == "com.miui.mishare.connectivity" ||
                value.endsWith(".intentresolver") ||
                value.endsWith(".resolver") ||
                value.endsWith(".sharesheet") ||
                value.endsWith(".chooser")
    }

    /**
     * A cached video page must never decide input for a non-video active
     * window. This includes OEM resolver packages that are only identifiable
     * from their accessibility tree.
     */
    fun requiresFreshPageForInput(rootPackage: String, ownPackage: String = ""): Boolean =
        rootPackage.trim().isNotEmpty() && !VideoApp.isControlPackage(rootPackage) &&
                !isOwnWindow(rootPackage, ownPackage)

    /**
     * Android 14 以下的摇杆兼容悬浮窗会持有焦点，此时"活动窗口"是本应用的空窗口。
     * 返回应改为读取的宿主包名；活动窗口不是自己的、或没有记住的视频 App 时返回 null。
     */
    fun hostBehindOwnWindow(rootPackage: String, ownPackage: String, lastVideoPackage: String): String? =
        lastVideoPackage.takeIf {
            isOwnWindow(rootPackage, ownPackage) && VideoApp.isControlPackage(it)
        }

    /**
     * 悬浮控件（MIUI 笔记侧边条、手机管家边栏等）也会发窗口事件，但类名是普通 View，
     * 不代表前台应用变了。系统音量条（MIUI 的 `miui.systemui.plugin`）用的是对话框类名，
     * 靠窗口类型识别：[isApplicationWindow] 为 false 表示发出事件的不是应用窗口，null 表示查不到。
     * 只在视频 App 正处于前台时使用，真正的切换由 Activity 事件或后续的窗口扫描确认。
     */
    fun isFloatingViewOverVideo(
        eventPackage: String,
        eventClassName: String,
        foregroundPackage: String,
        isApplicationWindow: Boolean? = null,
    ): Boolean = VideoApp.isControlPackage(foregroundPackage) && (
        eventClassName.startsWith("android.widget.") || eventClassName.startsWith("android.view.") ||
            normalizePackage(eventPackage) == "miui.systemui.plugin" || isApplicationWindow == false
        )

    fun isTextField(className: String): Boolean = className.endsWith("EditText")

    /** 事件来自正在控制的视频 App 的输入框 */
    fun isTextFieldOfHost(eventPackage: String, eventClassName: String, foregroundPackage: String): Boolean =
        VideoApp.isControlPackage(eventPackage) && eventPackage == foregroundPackage && isTextField(eventClassName)

    private fun isOwnWindow(rootPackage: String, ownPackage: String): Boolean {
        val own = normalizePackage(ownPackage)
        return own.isNotEmpty() && normalizePackage(rootPackage) == own
    }

    private fun normalizePackage(value: String): String = value.trim()
        .substringBefore(':')
        .trim()
        .lowercase(Locale.ROOT)
}
