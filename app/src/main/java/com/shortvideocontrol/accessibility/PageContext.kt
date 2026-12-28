package com.shortvideocontrol.accessibility

import android.graphics.Rect
import java.util.Locale

/**
 * 页面上下文 - 应用类型 + 布局类型 + 交互状态的完整识别结果
 * @param pageLabel 页面显示名称（如「竖屏视频」「主页·推荐」），用于 HUD 展示
 * @param state 页面子状态，影响指令路由（评论区打开时上下键变为选评论）
 * @param commentPanel 评论面板信息（state == COMMENT_PANEL 时非空）
 * @param tag App 专属页面标记（如 B站横版详情页 "bili_detail"），用于路由专属模式
 * @param actionBounds 当前页主操作按钮区域（如引导弹窗的「同意」）
 * @param scrollArea 列表/详情页中最大的可滚动区域，识别时算好供滚动手势使用
 */
data class PageContext(
    val app: VideoApp,
    val layout: PageLayout,
    val packageName: String,
    val pageLabel: String = layout.displayName,
    val state: PageState = PageState.NORMAL,
    val commentPanel: CommentScanner.PanelInfo? = null,
    val tag: String = "",
    val actionBounds: Rect? = null,
    val scrollArea: Rect? = null,
) {
    /** Only the explicitly supported target apps may consume gamepad input. */
    val isShortVideoApp: Boolean get() = VideoApp.isControlPackage(packageName)

    val fullLabel: String
        get() = if (state == PageState.NORMAL) pageLabel
        else "$pageLabel · ${state.displayName}"

    /** 用于判断"页面是否变化"的粗粒度指纹（变化时重置选中状态） */
    val modeKey: String
        get() {
            val hostPackage = packageName.trim()
                .substringBefore(':')
                .trim()
                .lowercase(Locale.ROOT)
            // 面板盖住时，底下的页面常常识别不稳（被遮住、暂停），不能因此清掉面板里的选中项
            if (state != PageState.NORMAL && tag != PageDetector.TAG_COIN_DIALOG) {
                return "$hostPackage/${app.name}/${state.name}"
            }
            return "$hostPackage/${app.name}/${layout.name}/${state.name}/$tag"
        }
}
