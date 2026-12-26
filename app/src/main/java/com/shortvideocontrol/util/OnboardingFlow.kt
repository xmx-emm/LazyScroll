package com.shortvideocontrol.util

/** 新手引导的页面顺序（纯逻辑，便于单测）。 */
object OnboardingFlow {

    enum class Page { WELCOME, GAMEPAD, ACCESSIBILITY, OVERLAY, BACKGROUND, START }

    /** 悬浮窗页只在 Android 14 以下出现。 */
    fun pages(needsOverlayStep: Boolean): List<Page> =
        Page.entries.filter { it != Page.OVERLAY || needsOverlayStep }

    /**
     * 首次启动是否自动弹出引导：未看过引导，且必做项（无障碍）还没完成。
     * 老用户升级时无障碍通常已开启，不再打扰。
     */
    fun shouldAutoShow(onboardingDone: Boolean, accessibilityEnabled: Boolean): Boolean =
        !onboardingDone && !accessibilityEnabled
}
