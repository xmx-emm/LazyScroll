package com.shortvideocontrol.accessibility

/**
 * 手柄语义指令
 * 按键映射的目标不再是具体动作，而是"意图"；同一指令在不同页面下含义不同：
 *
 * | 指令        | 竖屏视频       | 双列/宫格     | 评论区         |
 * |------------|---------------|--------------|----------------|
 * | NAV_UP     | 上一个视频     | 选中上方卡片   | 选中上一条评论   |
 * | NAV_DOWN   | 下一个视频     | 选中下方卡片   | 选中下一条评论   |
 * | NAV_LEFT   | -             | 选中左侧卡片   | -              |
 * | NAV_RIGHT  | -             | 选中右侧卡片   | -              |
 * | CONFIRM    | 暂停/播放      | 打开选中卡片   | 展开选中评论的回复 |
 * | LIKE       | 点赞          | -            | 点赞选中评论     |
 */
enum class GamepadCommand(val displayName: String, val hint: String) {
    NAV_UP("上", "上个视频 / 选卡片 / 上条评论"),
    NAV_DOWN("下", "下个视频 / 选卡片 / 下条评论"),
    NAV_LEFT("左", "双列页向左选卡片"),
    NAV_RIGHT("右", "双列页向右选卡片"),
    CONFIRM("确认", "暂停播放 / 打开卡片 / 展开回复"),
    BACK("返回", "返回 / 关闭评论区"),
    LIKE("点赞", "点赞视频或选中的评论"),
    OPEN_COMMENTS("评论区", "打开/关闭评论区"),
    COLLECT("收藏", "收藏当前视频"),
    FOLLOW("关注", "关注当前作者"),
    SHARE("分享", "打开分享面板"),
    COIN("投币", "B站：打开投币窗口，选好数量再确认"),
    PLAY_PAUSE("暂停/播放", "点击屏幕中央"),
    FAST_SCROLL_UP("快速上翻", "评论区/列表整屏上滚"),
    FAST_SCROLL_DOWN("快速下翻", "评论区/列表整屏下滚"),
    ;

    /** 按住可自动连发的指令（导航/翻页类） */
    val repeatable: Boolean
        get() = this in setOf(NAV_UP, NAV_DOWN, NAV_LEFT, NAV_RIGHT, FAST_SCROLL_UP, FAST_SCROLL_DOWN)
}
