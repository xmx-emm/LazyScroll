package com.shortvideocontrol.accessibility

/**
 * 各指令在竖屏视频页的默认点击坐标比例（节点识别失败时的兜底）
 * 用户可在「位置校准」中按 App 覆盖
 */
object DefaultTapPositions {

    data class Ratio(val x: Float, val y: Float)

    private val defaults = mapOf(
        GamepadCommand.LIKE to Ratio(0.93f, 0.40f),
        GamepadCommand.OPEN_COMMENTS to Ratio(0.93f, 0.49f),
        GamepadCommand.COLLECT to Ratio(0.93f, 0.58f),
        GamepadCommand.SHARE to Ratio(0.93f, 0.67f),
        GamepadCommand.FOLLOW to Ratio(0.93f, 0.31f),
    )

    fun get(command: GamepadCommand): Ratio? = defaults[command]

    val editorLabels = mapOf(
        GamepadCommand.LIKE to "点赞",
        GamepadCommand.OPEN_COMMENTS to "评论",
        GamepadCommand.COLLECT to "收藏",
        GamepadCommand.SHARE to "分享",
        GamepadCommand.FOLLOW to "关注",
    )

    val editorColors = mapOf(
        GamepadCommand.LIKE to 0xFFFF5252.toInt(),
        GamepadCommand.OPEN_COMMENTS to 0xFF448AFF.toInt(),
        GamepadCommand.COLLECT to 0xFFFFD740.toInt(),
        GamepadCommand.SHARE to 0xFF69F0AE.toInt(),
        GamepadCommand.FOLLOW to 0xFFFF9E40.toInt(),
    )
}
