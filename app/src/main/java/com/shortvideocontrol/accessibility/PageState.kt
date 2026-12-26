package com.shortvideocontrol.accessibility

/**
 * 页面子状态 - 用于区分同一布局下的不同交互状态
 * 影响操作路由：如评论面板打开时上下键变为滚动评论而非切换视频
 */
enum class PageState(val displayName: String) {
    NORMAL("正常"),
    COMMENT_PANEL("评论区"),
    SHARE_PANEL("分享面板"),
    SEARCH("搜索"),
    PROFILE("个人主页"),
}
