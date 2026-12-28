package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.bilibili.BilibiliPageDetector
import com.shortvideocontrol.accessibility.douyin.DouyinPageDetector
import com.shortvideocontrol.accessibility.kuaishou.KuaishouPageDetector
import com.shortvideocontrol.accessibility.xiaohongshu.XiaohongshuPageDetector

/**
 * 页面识别器
 * 识别当前页面所属应用、布局类型（竖屏视频/双列/列表）、交互状态（评论区等）
 * 流程：引导弹窗 → 评论面板检测（通用）→ 各 App 专属检测 → 通用特征检测兜底
 */
object PageDetector {

    /** B站横版视频详情页（含评论 tab），路由到 DetailModeHandler */
    const val TAG_BILI_DETAIL = "bili_detail"

    /** 抖音视频流里的直播预览：整屏一条，没有右侧按钮栏，点一下会进直播间 */
    const val TAG_LIVE_PREVIEW = "live_preview"

    /** B站投币窗口 */
    const val TAG_COIN_DIALOG = "coin_dialog"

    /** 右侧按钮不全或位置不同的视频（如抖音限时日常）：只能点识别到的按钮 */
    const val TAG_PARTIAL_RAIL = "partial_rail"

    /** 右侧按钮的默认坐标和用户校准的坐标在这类页面上都不适用 */
    fun hasStandardRail(page: PageContext): Boolean =
        page.tag != TAG_LIVE_PREVIEW && page.tag != TAG_PARTIAL_RAIL

    /**
     * 认不出按钮时能否按常见右栏位置估算。抖音各类视频布局不一，小红书的按钮在屏幕底部，
     * 估算位置会点到别的内容。
     */
    fun hasDefaultPositions(page: PageContext): Boolean =
        hasStandardRail(page) && page.app != VideoApp.DOUYIN && page.app != VideoApp.XIAOHONGSHU

    /** 首次启动隐私同意弹窗，A 点击「同意」关闭后才进入视频页 */
    const val TAG_CONSENT = ConsentDialogScanner.TAG

    fun detect(root: AccessibilityNodeInfo, packageName: String, screen: Rect): PageContext {
        val app = VideoApp.fromPackage(packageName)
        if (!VideoApp.isControlPackage(packageName)) {
            return PageContext(app, PageLayout.UNKNOWN, packageName)
        }

        val consentBounds = ConsentDialogScanner.detect(root, screen)
        if (consentBounds != null) {
            return PageContext(
                app,
                PageLayout.HOME_FEED,
                packageName,
                "引导弹窗",
                tag = TAG_CONSENT,
                actionBounds = consentBounds,
            )
        }

        if (app == VideoApp.BILIBILI && CoinDialogScanner.detect(root) != null) {
            return PageContext(app, PageLayout.UNKNOWN, packageName, "投币", tag = TAG_COIN_DIALOG)
        }

        // 分享面板可能由系统窗口承载；识别到后优先锁定分享模式，
        // 避免其目标文案被通用评论扫描器误判。
        val sharePanelOpen = detectSharePanel(root, screen)
        // 评论面板打开时布局仍是底层页面，但指令路由进评论模式。
        val panel = if (sharePanelOpen) null else CommentScanner.detectPanel(root, screen)

        val base = when (app) {
            VideoApp.DOUYIN -> {
                val r = DouyinPageDetector.detect(root, screen)
                val tag = when (r.pageLabel) {
                    DouyinPageDetector.LIVE_PREVIEW_LABEL -> TAG_LIVE_PREVIEW
                    DouyinPageDetector.PARTIAL_RAIL_LABEL -> TAG_PARTIAL_RAIL
                    else -> ""
                }
                PageContext(app, r.layout, packageName, r.pageLabel, tag = tag)
            }
            VideoApp.BILIBILI -> {
                val r = BilibiliPageDetector.detect(root)
                if (r.layout == PageLayout.UNKNOWN) {
                    genericDetect(app, root, packageName, screen)
                } else {
                    val tag = when (r.pageType) {
                        BilibiliPageDetector.BilibiliPageType.HORIZONTAL_VIDEO,
                        BilibiliPageDetector.BilibiliPageType.HORIZONTAL_COMMENT,
                        -> TAG_BILI_DETAIL
                        else -> ""
                    }
                    PageContext(app, r.layout, packageName, r.pageLabel, tag = tag)
                }
            }
            VideoApp.KUAISHOU -> {
                val r = KuaishouPageDetector.detect(root, screen)
                if (r.layout == PageLayout.UNKNOWN) genericDetect(app, root, packageName, screen)
                else PageContext(app, r.layout, packageName, r.pageLabel)
            }
            VideoApp.XIAOHONGSHU -> {
                val r = XiaohongshuPageDetector.detect(root, screen)
                if (r.layout == PageLayout.UNKNOWN) genericDetect(app, root, packageName, screen)
                else PageContext(app, r.layout, packageName, r.pageLabel)
            }
            else -> genericDetect(app, root, packageName, screen)
        }

        return when {
            panel != null -> base.copy(state = PageState.COMMENT_PANEL, commentPanel = panel)
            sharePanelOpen -> base.copy(state = PageState.SHARE_PANEL)
            else -> base
        }
    }

    /** Public for the accessibility service when a share sheet owns the window. */
    fun detectSharePanel(root: AccessibilityNodeInfo, screen: Rect): Boolean =
        SharePanelScanner.detect(root, screen) != null

    /**
     * 通用布局检测：右栏按钮 → 竖屏视频；网格卡片 → 瀑布流；否则按可滚动内容归为列表页
     */
    private fun genericDetect(
        app: VideoApp,
        root: AccessibilityNodeInfo,
        packageName: String,
        screen: Rect,
    ): PageContext {
        val rail = RailScanner.scan(root, screen)
        if (rail.looksLikeVerticalVideo) {
            return PageContext(app, PageLayout.VERTICAL_VIDEO, packageName, "竖屏视频")
        }
        val grid = GridScanner.scan(root, screen)
        if (grid.isGrid) {
            return PageContext(app, PageLayout.WATERFALL_FEED, packageName, "双列瀑布流")
        }
        val scrollable = NodeUtils.findLargestScrollable(root)
        if (scrollable != null && scrollable.bounds.height() > screen.height() * 0.4f) {
            return PageContext(app, PageLayout.HOME_FEED, packageName, "列表页")
        }
        return PageContext(app, PageLayout.UNKNOWN, packageName, "${app.displayName}·未知")
    }
}
