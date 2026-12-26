package com.shortvideocontrol.accessibility

/**
 * 页面布局类型
 * 用于区分不同页面下的操作行为
 */
enum class PageLayout(val displayName: String) {
    /** 竖屏全屏视频（单视频全屏播放） */
    VERTICAL_VIDEO("竖屏视频"),
    /** 双排视频瀑布流（推荐/发现页的网格布局） */
    WATERFALL_FEED("双排瀑布流"),
    /** 主页/推荐流（列表或单列流） */
    HOME_FEED("推荐流"),
    /** 未识别 */
    UNKNOWN("未知")
}
