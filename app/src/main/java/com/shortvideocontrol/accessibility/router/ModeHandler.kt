package com.shortvideocontrol.accessibility.router

import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.PageContext

/**
 * 页面模式处理器：同一手柄指令在不同页面模式下的具体行为
 */
interface ModeHandler {

    /** 模式显示名（HUD 用） */
    val modeName: String

    /**
     * 执行指令
     * @return 是否已处理（false 表示该模式下无此操作）
     */
    fun handle(command: GamepadCommand, page: PageContext, ctx: ControlContext): Boolean

    /** 页面模式切换离开时重置内部状态（选中锚点等） */
    fun reset() {}
}
