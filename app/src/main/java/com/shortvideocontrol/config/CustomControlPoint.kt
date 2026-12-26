package com.shortvideocontrol.config

import com.shortvideocontrol.accessibility.PageLayout

/**
 * 用户自定义控制点
 * 允许用户在特定 app/页面下绑定自定义手势到手柄按键
 */
data class CustomControlPoint(
    val id: String,
    val name: String,
    val appPackage: String,
    val pageLayout: PageLayout,
    val gestureType: GestureType,
    val xRatio: Float,
    val yRatio: Float,
    val boundKeyCode: Int?,
)

enum class GestureType(val displayName: String) {
    TAP("点击"),
    SWIPE_UP("上滑"),
    SWIPE_DOWN("下滑"),
    SWIPE_LEFT("左滑"),
    SWIPE_RIGHT("右滑"),
    LONG_PRESS("长按"),
}
