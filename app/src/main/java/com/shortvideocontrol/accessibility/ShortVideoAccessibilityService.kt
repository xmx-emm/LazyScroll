package com.shortvideocontrol.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.shortvideocontrol.R
import com.shortvideocontrol.BuildConfig
import com.shortvideocontrol.accessibility.executor.GestureProvider
import com.shortvideocontrol.accessibility.executor.GestureCoordinateMapper
import com.shortvideocontrol.accessibility.overlay.ControllerGuide
import com.shortvideocontrol.accessibility.overlay.ControllerGuideAnchors
import com.shortvideocontrol.accessibility.overlay.ControllerLegend
import com.shortvideocontrol.accessibility.overlay.DebugBoundsView
import com.shortvideocontrol.accessibility.overlay.OverlayController
import com.shortvideocontrol.accessibility.router.CommandRouter
import com.shortvideocontrol.accessibility.router.ControlContext
import com.shortvideocontrol.config.ActionPositionRepository
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.config.CustomControlPoint
import com.shortvideocontrol.config.CustomControlPointRepository
import com.shortvideocontrol.config.GamepadDeviceRepository
import com.shortvideocontrol.config.GestureType
import com.shortvideocontrol.config.KeyLabelStyle
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.input.AxisCommandResolver
import com.shortvideocontrol.input.GamepadKeys
import com.shortvideocontrol.input.PauseComboTracker
import com.shortvideocontrol.service.GamepadInputService
import com.shortvideocontrol.util.AccessibilityServiceStatus

/**
 * 无障碍服务 - 手柄控制核心
 *
 * 输入链路：
 * 1. 手柄按键：onKeyEvent 全局过滤（需 flagRequestFilterKeyEvents），仅在支持的短视频 App
 *    前台且控制开启时拦截并消费，其余场景放行（不影响玩游戏等）
 * 2. 摇杆/HAT 轴：Android 14+ 通过 onMotionEvent 观察 SOURCE_JOYSTICK；
 *    低版本由 GamepadInputService 的兼容悬浮窗捕获后转发
 *
 * 执行链路：按键 → GamepadCommand → PageDetector 识别页面 → CommandRouter 分模式执行
 */
class ShortVideoAccessibilityService : AccessibilityService(), ControlContext {

    override val handler = Handler(Looper.getMainLooper())

    private val keyMappings by lazy { KeyMappingRepository(this) }
    private val deviceRepo by lazy { GamepadDeviceRepository(this) }
    private val customPoints by lazy { CustomControlPointRepository(this) }
    override val positions by lazy { ActionPositionRepository(this) }
    override val overlays by lazy { OverlayController(this) }

    private val gestureProvider by lazy { ServiceGestureProvider(this, ::contentRoot, ::gesturesAllowed) }
    override val gestures: GestureProvider get() = gestureProvider

    /**
     * 指令在这条线程上执行：查找和点击控件都要等宿主 App 应答，直播等繁忙页面可能要几秒，
     * 放在主线程会让持有焦点的兼容悬浮窗被判定"没有响应"。[router] 只能在这条线程上访问。
     */
    private val commandThread by lazy { HandlerThread("commands").apply { start() } }
    private val commandHandler by lazy { Handler(commandThread.looper) }
    private val commandsQueued = AtomicInteger()
    private val contentMovePosted = AtomicBoolean()

    private val commandContext: ControlContext = object : ControlContext by this@ShortVideoAccessibilityService {
        override val handler: Handler get() = commandHandler

        override fun currentPage(forceRefresh: Boolean): PageContext? {
            if (!forceRefresh) return cachedPage
            val input = scanInput()
            val result = scan(input)
            this@ShortVideoAccessibilityService.handler.post {
                if (input.epoch == scanEpoch) applyScan(result)
            }
            return (result as? ScanResult.Page)?.page ?: cachedPage
        }

        override fun invalidatePageCache() {
            val service = this@ShortVideoAccessibilityService
            service.handler.post { service.invalidatePageCache() }
        }
    }

    private val router by lazy { CommandRouter(commandContext) }

    private fun onRouter(action: CommandRouter.() -> Unit) {
        commandHandler.post { router.action() }
    }

    /** 查找控件期间用户可能已经离开视频 App，不能把手势发给别的应用 */
    private fun gesturesAllowed(): Boolean =
        controlActive() && VideoApp.isControlPackage(foregroundPkg.ifEmpty { lastVideoPkg })
    private val axisResolver by lazy {
        AxisCommandResolver(applicationContext, handler) { command, fromRepeat ->
            dispatchCommand(command, fromRepeat)
        }
    }
    private val inputManager by lazy {
        getSystemService(Context.INPUT_SERVICE) as InputManager
    }
    private var inputDeviceListenerRegistered = false

    /** 屏幕提示用哪种按键文字；null 表示手柄有变化，要重新判断 */
    @Volatile
    private var labelStyle: KeyLabelStyle? = null
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            labelStyle = null
        }

        override fun onInputDeviceChanged(deviceId: Int) = Unit

        override fun onInputDeviceRemoved(deviceId: Int) {
            axisResolver.onInputDeviceRemoved(deviceId)
            labelStyle = null
        }
    }

    override val appContext: Context get() = applicationContext

    override val screen: Rect
        get() = com.shortvideocontrol.util.ScreenMetrics.realBounds(this)

    // ---------------- 页面上下文缓存 ----------------

    @Volatile
    private var cachedPage: PageContext? = null

    @Volatile
    private var cachedAt = 0L

    @Volatile
    private var foregroundPkg: String = ""

    /** Keep the video host while Android's resolver owns the active window. */
    @Volatile
    private var lastVideoPkg: String = ""

    private var refreshRequestedAt = 0L
    private val pageRefreshRunnable = Runnable {
        refreshRequestedAt = 0L
        requestScan()
    }

    /**
     * 整页扫描要逐个节点等宿主 App 应答，复杂页面常需 1 秒以上。放在后台线程，
     * 按键始终用最近一次的结果立即执行；[scanEpoch] 变化说明前台已换，旧结果作废。
     */
    private val scanThread by lazy { HandlerThread("page-scan").apply { start() } }
    private val scanHandler by lazy { Handler(scanThread.looper) }
    private var scanInFlight = false
    private var scanAgain = false
    @Volatile
    private var scanEpoch = 0L
        set(value) {
            field = value
            epochChangedAt = android.os.SystemClock.uptimeMillis()
        }
    private var epochChangedAt = 0L
    private var lastScanFinishedAt = 0L

    /** [cachedPage] 对应的 [scanEpoch]；落后说明宿主已换界面，缓存还是上一页的 */
    private var cachedEpoch = 0L

    /** 换界面后第一次扫描完成前按下的键，扫描完成后在新页面上依次执行 */
    private class PendingCommand(val command: GamepadCommand, val epoch: Long, val at: Long)

    private val pendingCommands = ArrayDeque<PendingCommand>()

    /** 前台是受控 App，但当前界面还没识别完 */
    private fun isPageUnready(): Boolean =
        if (cachedPage == null) VideoApp.isControlPackage(foregroundPkg)
        // 宿主太忙迟迟识别不完时按旧页面执行，总比一直没反应好
        else cachedEpoch != scanEpoch &&
            android.os.SystemClock.uptimeMillis() - epochChangedAt < MAX_UNREADY_WAIT_MS

    private fun runPendingCommands() {
        if (pendingCommands.isEmpty()) return
        val now = android.os.SystemClock.uptimeMillis()
        val ready = pendingCommands.filter { it.epoch == scanEpoch && now - it.at <= PENDING_COMMAND_MAX_MS }
        pendingCommands.clear()
        ready.forEach { dispatchCommand(it.command, fromRepeat = false) }
    }

    /** 最近一次页面扫描耗时；慢设备（旧机型+复杂树）上用于自适应降频 */
    @Volatile
    private var lastDetectCostMs = 0L

    /** 内容一直在变但识别结果没变的连续次数（直播、弹幕），用来逐步降低扫描频率 */
    private var unchangedScans = 0
    private var lastGuide: List<ControllerGuide.Callout>? = null
    private var lastCommandDoneAt = 0L

    /** 扫描越慢缓存寿命越长，避免宿主主线程被扫描占满 */
    private fun adaptiveCacheMs(): Long =
        (lastDetectCostMs * 4).coerceIn(PAGE_CACHE_MS, MAX_PAGE_CACHE_MS)

    /** 主线程只取现有结果，过期时请求后台扫描，从不在这里等宿主应答 */
    override fun currentPage(forceRefresh: Boolean): PageContext? {
        val cached = cachedPage
        if (forceRefresh || cached == null ||
            System.currentTimeMillis() - cachedAt > adaptiveCacheMs()
        ) requestScan()
        return cached
    }

    /** 判断按键归属用的页面：受控 App 的界面还没识别完时先占住按键，识别后再执行 */
    private fun pageForInput(): PageContext? = currentPage(forceRefresh = false)
        ?: foregroundPkg.takeIf { VideoApp.isControlPackage(it) }
            ?.let { PageContext(VideoApp.fromPackage(it), PageLayout.UNKNOWN, it, "识别中") }

    private class ScanInput(
        val epoch: Long,
        val foregroundPkg: String,
        val lastVideoPkg: String,
        val guideWanted: Boolean,
    )

    private sealed class ScanResult {
        /** 没拿到可用信息，保留现有页面 */
        data object Keep : ScanResult()

        /** 悬浮窗后面已经不是视频 App */
        data object HostGone : ScanResult()

        /** 暂时查不到最上层是谁：App 切换界面的瞬间窗口会短暂缺席，不能当成离开 */
        data object HostUnknown : ScanResult()

        class Page(
            val page: PageContext,
            /** 活动窗口就是受控 App 时为其包名 */
            val controlledPkg: String?,
            /** null = 不显示键位提示 */
            val guide: List<ControllerGuide.Callout>?,
            val hasInputField: Boolean = false,
        ) : ScanResult()
    }

    private fun scanInput() = ScanInput(
        epoch = scanEpoch,
        foregroundPkg = foregroundPkg,
        lastVideoPkg = lastVideoPkg,
        guideWanted = controlActive() && !controlPaused && !overlays.isEditorShowing &&
            ControlPreferences.isLegendEnabled(this),
    )

    private fun requestScan() {
        if (!controlActive()) return
        if (scanInFlight) {
            scanAgain = true
            return
        }
        scanInFlight = true
        val input = scanInput()
        scanHandler.post {
            val result = try {
                scan(input)
            } catch (e: Exception) {
                Log.w(TAG, "后台扫描异常: ${e.message}")
                ScanResult.Keep
            }
            handler.post { onScanFinished(input, result) }
        }
    }

    private fun onScanFinished(input: ScanInput, result: ScanResult) {
        scanInFlight = false
        lastScanFinishedAt = android.os.SystemClock.uptimeMillis()
        val stale = input.epoch != scanEpoch
        if (!stale && instance === this) {
            applyScan(result)
            runPendingCommands()
        }
        if (stale || scanAgain) {
            scanAgain = false
            schedulePageRefresh(if (stale) 0L else minScanGapMs())
        }
    }

    /** 两次扫描之间至少空出一次扫描的时间，避免持续占用宿主 App 的主线程造成掉帧 */
    private fun minScanGapMs(): Long = lastDetectCostMs.coerceIn(120L, 1000L)

    /**
     * 只因画面内容变化而重扫时的间隔。扫描占用宿主主线程，直播画面本来就吃力，
     * 结果一直不变就越扫越少；按键、换窗口会恢复正常频率。
     */
    private fun contentScanGapMs(): Long =
        if (android.os.SystemClock.uptimeMillis() - lastCommandDoneAt < ACTIVE_SCAN_MS) minScanGapMs()
        else ((lastDetectCostMs * 3).coerceIn(600L, 5000L) * (1 + unchangedScans.coerceAtMost(3)))
            .coerceAtMost(MAX_CONTENT_SCAN_GAP_MS)

    /** 只读取界面、不改任何状态，可在后台线程执行 */
    private fun scan(input: ScanInput): ScanResult = NodeUtils.withTreeCache { scanWindow(input) }

    private fun scanWindow(input: ScanInput): ScanResult {
        val started = android.os.SystemClock.uptimeMillis()
        val active = rootInActiveWindow ?: return ScanResult.Keep
        var root = active
        var rootPkg = root.packageName?.toString().orEmpty()
        // On pre-14 devices the joystick compatibility overlay holds focus for
        // the whole session, so it is the active accessibility window. Always
        // scan the video host behind it; keeping the cached page here would
        // freeze detection on whatever page was open when the overlay attached.
        ActiveWindowPolicy.hostBehindOwnWindow(rootPkg, packageName, input.lastVideoPkg)?.let { host ->
            val top = topApplicationRoot() ?: return ScanResult.HostUnknown
            if (top.packageName?.toString() != host) return ScanResult.HostGone
            root = top
            rootPkg = host
        }
        NodeUtils.preload(root)
        val rootApp = VideoApp.fromPackage(rootPkg)
        // Some ROMs expose their resolver under a vendor-specific package
        // that is not stable across releases. A strong share-sheet tree is a
        // safe fallback while a known video host is still remembered.
        val contentSharePanel = if (rootApp == VideoApp.UNKNOWN && input.lastVideoPkg.isNotEmpty()) {
            detectSharePanelSafely(root)
        } else {
            false
        }
        val systemWindow = isTransientSystemWindow(rootPkg) || contentSharePanel
        val controlledPkg = rootPkg.takeIf { VideoApp.isControlPackage(it) }
        if (controlledPkg != null) hostWindowId = root.windowId
        val pkg = when {
            controlledPkg != null -> controlledPkg
            systemWindow -> input.lastVideoPkg.ifEmpty {
                input.foregroundPkg.takeIf { VideoApp.isControlPackage(it) }.orEmpty()
            }
            else -> rootPkg.ifEmpty { input.foregroundPkg }
        }

        // Keep normal system dialogs from inheriting the old video mode. A
        // resolver share sheet is handled below using the saved host package.
        val sharePanel = if (systemWindow && pkg.isNotEmpty()) {
            contentSharePanel || detectSharePanelSafely(root)
        } else {
            false
        }
        if (systemWindow && (pkg.isEmpty() || !sharePanel)) {
            return ScanResult.Page(
                PageContext(VideoApp.UNKNOWN, PageLayout.UNKNOWN, rootPkg, "系统窗口"), null, null,
            )
        }
        if (pkg.isEmpty()) return ScanResult.Keep
        return try {
            val page = PageDetector.detect(root, pkg, screen).let { detected ->
                // 列表页滚动要用到的区域在这里一并算好，按键时不再读取界面
                if (detected.state != PageState.NORMAL || detected.layout == PageLayout.VERTICAL_VIDEO ||
                    detected.layout == PageLayout.WATERFALL_FEED
                ) detected
                else detected.copy(scrollArea = NodeUtils.findLargestScrollable(root)?.bounds?.let(::Rect))
            }
            val guide = if (input.guideWanted && page.isShortVideoApp) buildGuide(page, root) else null
            ScanResult.Page(page, controlledPkg, guide, controlledPkg != null && hasInputField(root))
        } catch (e: Exception) {
            Log.w(TAG, "页面识别异常: ${e.message}")
            ScanResult.Keep
        } finally {
            lastDetectCostMs = android.os.SystemClock.uptimeMillis() - started
            if (lastDetectCostMs > 300L) {
                Log.d(TAG, "页面扫描耗时 ${lastDetectCostMs}ms，${NodeUtils.cacheStats()}（${Thread.currentThread().name}）")
            }
        }
    }

    private fun applyScan(result: ScanResult): PageContext? {
        cachedEpoch = scanEpoch
        when (result) {
            ScanResult.Keep -> return cachedPage
            ScanResult.HostGone -> {
                // 视频 App 的窗口已经不在了：立即让出焦点并停止消费按键
                overlays.hideLegend()
                leaveVideoHost()
                return null
            }
            ScanResult.HostUnknown -> {
                if (++hostMisses >= MAX_HOST_MISSES) return applyScan(ScanResult.HostGone)
                schedulePageRefresh(HOST_RETRY_MS)
                return cachedPage
            }
            is ScanResult.Page -> {
                hostMisses = 0
                val page = result.page
                result.controlledPkg?.let {
                    foregroundPkg = it
                    lastVideoPkg = it
                    syncTextInput(result.hasInputField)
                    // 启动过程中夹杂的其他窗口事件会误判"已离开"，且之后不一定再有
                    // 窗口事件来纠正，所以以实际扫描到的前台窗口为准
                    GamepadInputService.notifyForegroundApp(
                        controlActive() && ControlPreferences.isAppControlEnabled(this, page.app)
                    )
                }
                val unchanged = cachedPage?.modeKey == page.modeKey && lastGuide == result.guide
                unchangedScans = if (unchanged) unchangedScans + 1 else 0
                // 刚换界面、内容还没加载出来时认不准：不等宿主的内容事件，过一会儿主动再看
                if (page.isShortVideoApp && page.state == PageState.NORMAL && page.tag.isEmpty() &&
                    (page.layout == PageLayout.UNKNOWN || page.layout == PageLayout.HOME_FEED) &&
                    android.os.SystemClock.uptimeMillis() - epochChangedAt < SETTLING_MS
                ) schedulePageRefresh(SETTLING_RESCAN_MS)
                lastGuide = result.guide
                cachedPage = page
                cachedAt = System.currentTimeMillis()
                val controlled = controlActive() && !controlPaused && page.isShortVideoApp &&
                    ControlPreferences.isAppControlEnabled(this, page.app)
                if (controlled) onRouter { onPageObserved(page) }
                // showGuide 会再次检查提示开关，扫描期间被关掉也不会重新出现
                if (controlled && result.guide != null) overlays.showGuide(result.guide) else overlays.hideLegend()
                return page
            }
        }
    }

    private fun buildGuide(page: PageContext, root: AccessibilityNodeInfo): List<ControllerGuide.Callout>? {
        val mode = ControllerLegend.modeFor(page) ?: return null
        val style = currentLabelStyle()
        val guideScale = resources.displayMetrics.density *
            ControlPreferences.getHudScalePercent(this) / 100f
        val calibrated = positions.getAllPositions(page.packageName, page.layout)
            .associate { it.command to (it.xRatio to it.yRatio) }
        val collected = ControllerGuideAnchors.collect(
            mode = mode,
            page = page,
            screen = screen,
            root = root,
            calibrated = calibrated,
            customPoints = customPoints.getForContext(page.packageName, page.layout),
            densityScale = guideScale,
            style = style,
        )
        val callouts = ControllerGuide.place(
            mode = mode,
            mappings = keyMappings.getMappings(),
            screen = ControllerGuide.box(screen),
            anchors = collected.anchors,
            extras = collected.extras,
            densityScale = guideScale,
            style = style,
        )
        if (page.tag != PageDetector.TAG_LIVE_PREVIEW) return callouts
        return callouts.map { if (it.action == "暂停") it.copy(action = "进直播") else it }
    }

    /**
     * 活动窗口的包名。兼容悬浮窗持有焦点时活动窗口必然是本应用，直接返回，
     * 不去查询节点：每个按键和摇杆事件都会走到这里，查询要等宿主 App 应答。
     */
    private fun activeRootPackage(): String =
        if (GamepadInputService.hasOverlayFocus()) packageName
        else if (isHostWindowActive()) lastVideoPkg
        else rootInActiveWindow?.packageName?.toString().orEmpty()

    /** 只看窗口列表，不读取节点；窗口还没登记或已消失时返回 null */
    private fun isApplicationWindow(windowId: Int): Boolean? = try {
        windows.firstOrNull { it.id == windowId }?.let { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
    } catch (_: Exception) {
        null
    }

    /** 仅当 [hostPackage] 是最上层的应用窗口时返回它；切到桌面或其他应用后立即失效 */
    private fun topHostRoot(hostPackage: String): AccessibilityNodeInfo? =
        topApplicationRoot()?.takeIf { it.packageName?.toString() == hostPackage }

    private fun topApplicationRoot(): AccessibilityNodeInfo? = try {
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !isSliver(it) }
            .maxByOrNull { it.layer }
            ?.root
    } catch (_: Exception) {
        null
    }

    /** 抖音用 2 像素宽的窗口监听键盘高度，盖在页面上面但没有内容 */
    private fun isSliver(window: AccessibilityWindowInfo): Boolean {
        val bounds = Rect().also(window::getBoundsInScreen)
        return bounds.width() <= SLIVER_PX || bounds.height() <= SLIVER_PX
    }

    /** 活动窗口就是上次扫描过的视频 App 窗口；只比对编号，不等宿主应答 */
    private fun isHostWindowActive(): Boolean = lastVideoPkg.isNotEmpty() && hostWindowId >= 0 && try {
        windows.firstOrNull { it.isActive }?.id == hostWindowId
    } catch (_: Exception) {
        false
    }

    /** 最近一次扫描到的视频 App 窗口编号 */
    @Volatile
    private var hostWindowId = -1

    /** 只比对窗口编号，不等宿主应答；查不到最上层窗口时按没有换处理，由扫描继续确认 */
    private fun isHostWindowCovered(): Boolean {
        val top = try {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !isSliver(it) }.maxByOrNull { it.layer }
        } catch (_: Exception) {
            null
        }
        return top != null && hostWindowId >= 0 && top.id != hostWindowId
    }

    /** 连续多少次查不到最上层窗口 */
    private var hostMisses = 0

    private fun leaveVideoHost() {
        Log.d(TAG, "找不到 $lastVideoPkg 的窗口，按已离开处理")
        hostMisses = 0
        scanEpoch++
        foregroundPkg = ""
        lastVideoPkg = ""
        cachedPage = null
        cachedAt = 0L
        overlays.clearHighlight()
        GamepadInputService.notifyForegroundApp(false)
    }

    /** 当前应读取的内容窗口：焦点在本应用的兼容悬浮窗上时，取它后面的视频 App */
    private fun contentRoot(): AccessibilityNodeInfo? {
        val active = rootInActiveWindow ?: return null
        val host = ActiveWindowPolicy.hostBehindOwnWindow(
            active.packageName?.toString().orEmpty(), packageName, lastVideoPkg,
        ) ?: return active
        return topHostRoot(host)
    }

    /**
     * 内容变化事件会连续到来（滚动、自动播放）。每次都重新计时会让扫描一直排不上，
     * 因此从第一次请求起最多等 [MAX_REFRESH_WAIT_MS]。
     */
    private fun schedulePageRefreshBounded(delayMs: Long, gapMs: Long) {
        val now = android.os.SystemClock.uptimeMillis()
        if (refreshRequestedAt == 0L) refreshRequestedAt = now
        val remaining = refreshRequestedAt + maxOf(MAX_REFRESH_WAIT_MS, delayMs) - now
        val gap = lastScanFinishedAt + gapMs - now
        handler.removeCallbacks(pageRefreshRunnable)
        handler.postDelayed(pageRefreshRunnable, maxOf(minOf(delayMs, remaining), gap, 0L))
    }

    private fun schedulePageRefresh(delayMs: Long) {
        handler.removeCallbacks(pageRefreshRunnable)
        handler.postDelayed(pageRefreshRunnable, delayMs)
    }

    override fun invalidatePageCache() {
        scanEpoch++
        cachedPage = null
        cachedAt = 0L
        schedulePageRefresh(200L)
    }

    override fun showFeedback(text: String, isError: Boolean) {
        overlays.showFeedback(text, isError)
    }

    // ---------------- 生命周期 ----------------

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        registerInputDeviceListener()
        try {
            val info = serviceInfo
            if (info != null) {
                // 显式声明按键过滤（XML 中已配置，这里兜底），并在 14+ 观察摇杆轴事件
                info.flags = info.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                if (Build.VERSION.SDK_INT >= 34) {
                    info.motionEventSources = InputDevice.SOURCE_JOYSTICK
                }
                serviceInfo = info
                Log.i(TAG, "serviceInfo flags=0x${info.flags.toString(16)} caps=0x${info.capabilities.toString(16)}")
            } else {
                Log.w(TAG, "serviceInfo 为空")
            }
        } catch (e: Exception) {
            Log.w(TAG, "配置 serviceInfo 失败: ${e.message}")
        }
        if (GamepadInputService.isRunning) {
            onControlStarted()
        } else {
            refreshDebugOverlay()
        }
        Log.i(TAG, "无障碍服务已连接 (SDK ${Build.VERSION.SDK_INT})")
        AccessibilityServiceStatus.notifyStateChanged(this, connected = true)
    }

    override fun onDestroy() {
        unregisterInputDeviceListener()
        scanThread.quitSafely()
        commandThread.quitSafely()
        if (GamepadInputService.isRunning) {
            stopService(Intent(this, GamepadInputService::class.java))
        }
        resetInputSession()
        instance = null
        foregroundPkg = ""
        lastVideoPkg = ""
        overlays.destroy()
        handler.removeCallbacksAndMessages(null)
        AccessibilityServiceStatus.notifyStateChanged(this, connected = false)
        super.onDestroy()
    }

    override fun onInterrupt() {
        resetInputSession()
    }

    // ---------------- 无障碍事件 ----------------

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // 控制没开时不读取任何界面；开启时 onControlStarted 会从头识别一次
        if (!controlActive()) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                checkImeVisibility()
                val pkg = event.packageName?.toString() ?: return
                if (pkg.isEmpty()) return
                if (pkg == packageName && isOwnActivityClass(event.className?.toString().orEmpty())) {
                    // Returning to our own settings screen must release the
                    // video-session state, otherwise the pre-14 compat
                    // overlay can keep stealing focus outside a video app.
                    resetInputSession()
                    scanEpoch++
                    foregroundPkg = ""
                    lastVideoPkg = ""
                    cachedPage = null
                    cachedAt = 0L
                    GamepadInputService.notifyForegroundApp(false)
                    overlays.hidePositionEditor()
                    overlays.clearHighlight()
                    overlays.hideLegend()
                    schedulePageRefresh(100L)
                    return
                }
                if (pkg == packageName) {
                    // The pre-14 joystick compatibility overlay belongs to
                    // this package too. Its window event must not erase the
                    // video host that caused the overlay to be attached.
                    schedulePageRefresh(100L)
                    return
                }
                if (!VideoApp.isControlPackage(pkg) && ActiveWindowPolicy.isFloatingViewOverVideo(
                        eventPackage = pkg,
                        eventClassName = event.className?.toString().orEmpty(),
                        foregroundPackage = foregroundPkg,
                        isApplicationWindow = isApplicationWindow(event.windowId),
                    )
                ) {
                    schedulePageRefresh(150L)
                    return
                }
                if (awaitWindowType(event, pkg)) return
                if (pkg != foregroundPkg) {
                    // The editor is tied to the host page captured when it
                    // opened; never carry it over a resolver, lock screen, or
                    // another application.
                    overlays.hidePositionEditor()
                }
                if (VideoApp.fromPackage(pkg) == VideoApp.UNKNOWN && isSharePanelWindow(pkg)) {
                    // Keep the video host while a resolver/system sheet is
                    // animating in; refreshPage will classify its contents.
                    schedulePageRefresh(80L)
                    return
                }
                if (pkg != foregroundPkg) {
                    onForegroundAppChanged(pkg, event.className)
                } else if (event.className?.endsWith("Activity") == true) {
                    // 同一 App 内换了界面（例如从首页打开视频）：正在进行的扫描和缓存都是上一页的
                    scanEpoch++
                }
                schedulePageRefresh(80L)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                checkImeVisibility()
                if (controlActive()) schedulePageRefreshBounded(100L, minScanGapMs())
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (!controlActive()) return
                val pkg = event.packageName?.toString() ?: return
                if (isTransientSystemWindow(pkg)) {
                    schedulePageRefresh(120L)
                } else if (pkg == foregroundPkg && VideoApp.isControlPackage(pkg)) {
                    // 有的列表（B站首页）滚动时只发内容变化、不发滚动事件
                    notifyContentMoved()
                    // 慢设备退避：内容持续变化（视频动画）时不要让扫描占满主线程
                    if (router.isScrolling()) {
                        // 滚动时把宿主主线程让给列表和选中框，停下后再扫描
                        schedulePageRefresh(300L)
                    } else {
                        schedulePageRefreshBounded(300L, contentScanGapMs())
                    }
                }
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (controlActive() && event.packageName?.toString() == foregroundPkg) {
                    // 事件对象在回调后会被回收；取来源控件要等宿主应答，放到指令线程
                    @Suppress("DEPRECATION")
                    val copy = AccessibilityEvent.obtain(event)
                    onRouter { onTouched(copy.source) }
                    onTextFieldActive(event)
                }
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> onTextFieldActive(event)
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (controlActive() && event.packageName?.toString() == foregroundPkg) {
                    notifyContentMoved()
                }
            }
            else -> Unit
        }
    }

    /**
     * 输入框获得光标或被点中：Android 14 以下的摇杆悬浮窗占着焦点，键盘弹不出来。
     * 先让出焦点，等视频 App 拿到焦点后替用户再点一次输入框。
     */
    private fun onTextFieldActive(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (!ActiveWindowPolicy.isTextFieldOfHost(pkg, event.className?.toString().orEmpty(), foregroundPkg)) return
        if (lastImeVisible || !GamepadInputService.yieldForTextInput()) return
        Log.d(TAG, "输入框激活，让出焦点给 $pkg")
        // 光标和键盘就位前的扫描可能还看不到输入框，这段时间内不收回
        textInputHoldUntil = android.os.SystemClock.uptimeMillis() + TEXT_INPUT_HOLD_MS
        handler.postDelayed({ if (GamepadInputService.textInputActive) schedulePageRefresh(0L) }, TEXT_INPUT_HOLD_MS)
        @Suppress("DEPRECATION")
        val copy = AccessibilityEvent.obtain(event)
        commandHandler.postDelayed({
            if (lastImeVisible || !gesturesAllowed()) return@postDelayed
            val field = copy.source ?: return@postDelayed
            if (field.refresh() && field.isFocused) field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }, TEXT_FIELD_CLICK_DELAY_MS)
    }

    /** 只在主线程读写 */
    private var textInputHoldUntil = 0L

    /**
     * 页面上有等待输入的输入框时一直让出焦点，不能等键盘收起就收回：
     * 搜索页每次拿回焦点都会弹出键盘，按返回只会弹出键盘，退不出去。
     */
    private fun syncTextInput(hasInputField: Boolean) {
        if (Build.VERSION.SDK_INT >= 34 || lastImeVisible) return
        if (hasInputField) {
            GamepadInputService.yieldForTextInput()
        } else if (android.os.SystemClock.uptimeMillis() >= textInputHoldUntil) {
            GamepadInputService.endTextInput()
        }
    }

    /**
     * 键盘收起后仍在等待输入的空输入框。搜索页的在顶部，不一定有光标；其他位置的（评论、弹幕）有光标才算。
     * 已经填了字的不算：抖音搜索结果页的输入框一直留着光标，那里要用摇杆翻。
     */
    private fun hasInputField(root: AccessibilityNodeInfo): Boolean = NodeUtils.findFirst(root) { snap ->
        ActiveWindowPolicy.isTextField(snap.className) && snap.node.isVisibleToUser &&
            isEmptyField(snap) &&
            (snap.node.isFocused || snap.bounds.bottom <= screen.height() * SEARCH_FIELD_MAX_BOTTOM)
    } != null

    /** 空输入框读到的文字是灰色提示 */
    private fun isEmptyField(snap: NodeUtils.NodeSnapshot): Boolean = snap.text.isEmpty() ||
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && snap.node.isShowingHintText

    /** 内容事件非常密集，已有一个在排队时不再重复投递 */
    private fun notifyContentMoved() {
        if (contentMovePosted.compareAndSet(false, true)) {
            commandHandler.post {
                contentMovePosted.set(false)
                router.onContentMoved()
            }
        }
    }

    /** 刚弹出的窗口还没进窗口列表时，已等待过的窗口 id */
    private var awaitedWindowId = -1

    /**
     * 窗口事件有时早于窗口列表更新，分不清是换了 App 还是弹了个浮层（如小米的音效窗口）。
     * 视频 App 在前台时先等一下再判断；返回 true 表示本次事件稍后处理。
     */
    private fun awaitWindowType(event: AccessibilityEvent, pkg: String): Boolean {
        val windowId = event.windowId
        if (windowId < 0 || VideoApp.isControlPackage(pkg) || !VideoApp.isControlPackage(foregroundPkg)) return false
        if (isApplicationWindow(windowId) != null) return false
        val epoch = scanEpoch
        val className = event.className?.toString()
        if (awaitedWindowId == windowId) return true
        awaitedWindowId = windowId
        handler.postDelayed({
            if (awaitedWindowId == windowId) awaitedWindowId = -1
            if (controlActive() && epoch == scanEpoch && pkg != foregroundPkg) {
                // 仍然查不到时看最上层窗口还是不是视频 App：是则只是一闪而过的浮层
                val switched = isApplicationWindow(windowId) ?: isHostWindowCovered()
                if (switched) onForegroundAppChanged(pkg, className)
                schedulePageRefresh(100L)
            }
        }, WINDOW_TYPE_WAIT_MS)
        return true
    }

    private fun onForegroundAppChanged(pkg: String, className: CharSequence?) {
        Log.d(TAG, "窗口切换：$foregroundPkg → $pkg ($className)")
        // A held stick or delayed long-press belongs to the old
        // foreground session and must not cross an app boundary.
        resetInputSession()
        foregroundPkg = pkg
        scanEpoch++
        // Invalidate the short-lived page cache immediately. A
        // key event can arrive before the delayed refresh below;
        // retaining the previous video page would otherwise
        // consume the first button press in a game or launcher.
        cachedPage = null
        cachedAt = 0L
        val app = VideoApp.fromPackage(pkg)
        val isVideoApp = VideoApp.isControlPackage(pkg)
        lastVideoPkg = if (isVideoApp) pkg else ""
        // 已在设置中关闭控制的 App 不附加兼容悬浮窗
        GamepadInputService.notifyForegroundApp(
            isVideoApp && ControlPreferences.isAppControlEnabled(this, app)
        )
        if (!isVideoApp) overlays.clearHighlight()
    }

    // ---------------- 输入法窗口监测（兼容悬浮窗让位，仅 Android 14 以下需要） ----------------

    private var lastImeVisible = false

    /**
     * 软键盘弹出时，<14 的 1px 可聚焦兼容悬浮窗会持有焦点导致无法在评论框打字。
     * 这里监测输入法窗口可见性变化，通知 GamepadInputService 暂时移除/恢复悬浮窗。
     */
    private fun checkImeVisibility(forceNotify: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 34) return
        val imeVisible = try {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } catch (e: Exception) {
            Log.w(TAG, "获取窗口列表失败: ${e.message}")
            return
        }
        if (forceNotify || imeVisible != lastImeVisible) {
            lastImeVisible = imeVisible
            Log.d(TAG, "输入法窗口可见性变化: $imeVisible")
            GamepadInputService.notifyImeVisible(imeVisible)
            textInputHoldUntil = 0L
        }
    }

    // ---------------- 手柄按键拦截 ----------------

    private val customConsumedKeys = mutableSetOf<Int>()
    private val dumpRunnable = Runnable { dumpPageForDebug() }
    private val lastCommandAt = mutableMapOf<GamepadCommand, Long>()

    /** SELECT+START 长按暂停：暂停期间按键/轴全部放行，仅继续观察恢复组合 */
    @Volatile
    private var controlPaused = false
    private val pauseCombo = PauseComboTracker()
    private val comboCheckRunnable = Runnable {
        if (pauseCombo.checkHold(android.os.SystemClock.uptimeMillis())) onComboToggle()
    }

    private fun resetInputSession() {
        handler.removeCallbacks(dumpRunnable)
        handler.removeCallbacks(comboCheckRunnable)
        customConsumedKeys.clear()
        lastCommandAt.clear()
        axisResolver.reset()
        pauseCombo.reset()
        unchangedScans = 0
        onRouter { resetSession() }
    }

    private fun onComboToggle() {
        if (ControlPreferences.isLegendEnabled(this) && !controlPaused) {
            ControlPreferences.setLegendEnabled(this, false)
            overlays.hideLegend()
            overlays.showFeedback(getString(R.string.legend_dismissed))
            return
        }
        if (ControlPreferences.isComboPauseEnabled(this)) {
            togglePaused()
        }
    }

    private fun togglePaused() {
        controlPaused = !controlPaused
        // 清空持有的轴/连发/延迟任务；保留组合键按住状态，抬起事件仍被吞掉
        handler.removeCallbacks(dumpRunnable)
        customConsumedKeys.clear()
        lastCommandAt.clear()
        axisResolver.reset()
        GamepadInputService.resetAxisInput()
        if (controlPaused) {
            // 常驻显示，避免用户不知道自己处于暂停态而以为控制失灵
            overlays.hideLegend()
            overlays.showPersistent("控制已暂停 · SELECT+START 长按恢复")
        } else {
            overlays.showMode("控制已恢复")
            invalidatePageCache()
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // 主开关关闭 → 完全放行
        if (!controlActive()) return false

        // 仅处理手柄类按键（方向键/游戏按钮），键盘打字等一律放行且不记日志
        // 键码已按手柄的上报方式和握法换算（见 PadLayout）
        val device = event.device ?: return false
        val sources = device.sources
        val effectiveKeyCode = GamepadKeys.effectiveKeyCode(this, event) ?: return false
        Log.d(TAG, "[KeyRaw] ${KeyEvent.keyCodeToString(event.keyCode)} scan=${event.scanCode} action=${event.action} src=${event.source} dev=${event.deviceId}")

        Log.d(TAG, "[Key] ${KeyEvent.keyCodeToString(effectiveKeyCode)} action=${event.action} repeat=${event.repeatCount} 前台=$foregroundPkg")

        // 设备过滤（用户可指定只响应某一只手柄）
        if (!deviceRepo.acceptsInputFrom(
                eventDeviceId = event.deviceId,
                eventIsVirtual = device.isVirtual,
                eventSources = sources,
                eventDescriptor = device.descriptor,
            )
        ) {
            return false
        }

        // 位置校准模式：B 键退出，其余按键忽略
        if (overlays.isEditorShowing) {
            if (event.action == KeyEvent.ACTION_DOWN && effectiveKeyCode == KeyEvent.KEYCODE_BUTTON_B) {
                overlays.hidePositionEditor()
            }
            return true
        }

        // 前台不是支持的短视频 App → 放行（不影响游戏等其他应用）
        val rootPkg = activeRootPackage()
        val page = pageForInput()
        if (page == null || !page.isShortVideoApp || !pageBelongsToActiveWindow(page, rootPkg)) return false
        // 每 App 独立开关：关闭的 App 内手柄按键全部放行
        if (!ControlPreferences.isAppControlEnabled(this, page.app)) return false
        val pkg = page.packageName.ifEmpty { foregroundPkg }
        if (event.action == KeyEvent.ACTION_DOWN) followLabelStyle(GamepadKeys.labelStyle(this, device))

        // 组合键：引导开着时即使用户关了暂停组合，也要能 Select+Start 关掉提示。
        // 引导优先于暂停：同一组长按先关提示，下次才暂停/恢复。
        val watchCombo = ControlPreferences.isLegendEnabled(this) ||
            ControlPreferences.isComboPauseEnabled(this)
        if (watchCombo) {
            val decision = pauseCombo.onKey(
                keyCode = effectiveKeyCode,
                isDown = event.action == KeyEvent.ACTION_DOWN,
                nowMs = event.eventTime,
            )
            if (decision != PauseComboTracker.KeyDecision.IGNORE) {
                handler.removeCallbacks(comboCheckRunnable)
                if (pauseCombo.isArmed) {
                    handler.postDelayed(comboCheckRunnable, PauseComboTracker.DEFAULT_HOLD_MS + 50L)
                }
                when (decision) {
                    PauseComboTracker.KeyDecision.TOGGLE -> {
                        onComboToggle()
                        return true
                    }
                    PauseComboTracker.KeyDecision.DISPATCH -> {
                        if (!controlPaused) dispatchKeyAction(effectiveKeyCode, pkg, isRepeat = false)
                        return !controlPaused
                    }
                    else -> return !controlPaused
                }
            }
        } else {
            pauseCombo.reset()
        }
        if (controlPaused) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                // 长按右摇杆 800ms：dump 当前页面节点树（调试）
                if (effectiveKeyCode == KeyEvent.KEYCODE_BUTTON_THUMBR && event.repeatCount == 0) {
                    handler.postDelayed(dumpRunnable, 800L)
                }
                // 右摇杆长按是采集页面结构，短按的指令等抬起时再执行
                if (effectiveKeyCode != KeyEvent.KEYCODE_BUTTON_THUMBR) handleKeyDown(effectiveKeyCode, event, pkg)
            }
            KeyEvent.ACTION_UP -> {
                customConsumedKeys.remove(effectiveKeyCode)
                if (effectiveKeyCode == KeyEvent.KEYCODE_BUTTON_THUMBR) {
                    handler.removeCallbacks(dumpRunnable)
                    if (event.eventTime - event.downTime < 800L) dispatchKeyAction(effectiveKeyCode, pkg, isRepeat = false)
                }
            }
        }
        // 已进入控制范围的手柄按键一律消费，避免 App 原生响应（如 B 站的方向键焦点）
        return true
    }

    /** 提示跟着正在用的手柄走：换了一只印字不同的手柄就重画 */
    private fun followLabelStyle(style: KeyLabelStyle) {
        if (currentLabelStyle() == style) return
        labelStyle = style
        requestScan()
    }

    private fun currentLabelStyle(): KeyLabelStyle =
        labelStyle ?: GamepadKeys.connectedLabelStyle(this).also { labelStyle = it }

    override fun keyLabel(command: GamepadCommand): String = ControllerGuide.keysFor(
        listOf(command),
        keyMappings.getMappings().entries.groupBy({ it.value }, { it.key }),
        currentLabelStyle(),
    ) ?: command.displayName

    private fun handleKeyDown(keyCode: Int, event: KeyEvent, pkg: String) {
        val isRepeat = event.repeatCount > 0
        // 重复事件不再次执行自定义手势，但仍必须被绑定消费，
        // 避免长按后落入默认导航映射。
        if (isRepeat && keyCode in customConsumedKeys) return
        dispatchKeyAction(keyCode, pkg, isRepeat)
    }

    /** 按键 → 自定义控制点优先，其次默认键位映射（按下与组合键延迟抬起共用） */
    private fun dispatchKeyAction(keyCode: Int, pkg: String, isRepeat: Boolean) {
        val page = currentPage()
        if (page != null) {
            val custom = customPoints.getByKeyCode(keyCode, pkg, page.layout)
            // A share sheet owns the window. Do not let a user-defined
            // coordinate binding activate a target or the video behind it.
            if (custom != null && page.state != PageState.SHARE_PANEL) {
                if (!isRepeat) {
                    customConsumedKeys.add(keyCode)
                    executeCustomPoint(custom)
                }
                return
            }
        }

        val command = keyMappings.getMappings()[keyCode] ?: return
        if (isRepeat && !command.repeatable) return
        dispatchCommand(command, isRepeat)
    }

    /** 指令统一入口（按键 / 摇杆 / 兼容模式转发共用） */
    fun dispatchCommand(command: GamepadCommand, fromRepeat: Boolean) {
        if (!controlActive()) {
            Log.d(TAG, "[Cmd] $command 被忽略：控制未开启")
            return
        }
        if (controlPaused) {
            Log.d(TAG, "[Cmd] $command 被忽略：控制已暂停")
            return
        }
        if (overlays.isEditorShowing) {
            axisResolver.reset()
            Log.d(TAG, "[Cmd] $command 被忽略：位置校准中")
            return
        }
        // 返回在任何页面都一样，不用等
        if (command == GamepadCommand.BACK && cachedPage == null && isPageUnready()) {
            gestures.performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        if (command != GamepadCommand.BACK && isPageUnready()) {
            if (!fromRepeat) {
                Log.d(TAG, "[Cmd] $command 等待新页面识别")
                if (pendingCommands.size >= MAX_PENDING_COMMANDS) pendingCommands.removeFirst()
                pendingCommands.addLast(
                    PendingCommand(command, scanEpoch, android.os.SystemClock.uptimeMillis())
                )
            }
            requestScan()
            return
        }
        val rootPkg = activeRootPackage()
        val page = pageForInput()
        if (page == null || !pageBelongsToActiveWindow(page, rootPkg)) {
            Log.d(TAG, "[Cmd] $command 被忽略：无法获取页面")
            return
        }
        if (page.isShortVideoApp && !ControlPreferences.isAppControlEnabled(this, page.app)) {
            Log.d(TAG, "[Cmd] $command 被忽略：${page.app.displayName} 已关闭控制")
            return
        }

        val now = System.currentTimeMillis()
        val interval = throttleFor(command, page, fromRepeat)
        val throttleKey = throttleKeyFor(command, page)
        val last = lastCommandAt[throttleKey] ?: 0L
        if (now - last < interval) return
        lastCommandAt[throttleKey] = now

        // 宿主正忙、前面的指令还没做完：连发直接丢弃，按键最多排两个，避免松手后还在动
        val limit = if (fromRepeat) 0 else MAX_QUEUED_COMMANDS
        if (command != GamepadCommand.BACK && commandsQueued.get() > limit) {
            Log.d(TAG, "[Cmd] $command 被忽略：前面的指令还在执行")
            return
        }
        Log.d(TAG, "[Cmd] $command @ ${page.app.displayName}/${page.fullLabel}")
        unchangedScans = 0
        val epoch = scanEpoch
        commandsQueued.incrementAndGet()
        commandHandler.post {
            var handled = false
            try {
                // 排队期间换了界面，这个按键是给上一页的
                if (epoch == scanEpoch) handled = executeCommand(command, page)
            } finally {
                commandsQueued.decrementAndGet()
            }
            if (handled) handler.post { refreshAfter(command, epoch) }
        }
    }

    /** 指令会改变界面内容，执行后主动核对，不必等宿主的内容事件 */
    private fun refreshAfter(command: GamepadCommand, epoch: Long) {
        lastCommandDoneAt = android.os.SystemClock.uptimeMillis()
        if (command != GamepadCommand.OPEN_COMMENTS && command != GamepadCommand.SHARE &&
            command != GamepadCommand.COIN
        ) {
            schedulePageRefreshBounded(if (command.repeatable) 600L else 350L, minScanGapMs())
            return
        }
        // 面板弹出后同样的按键含义完全不同：等它展开再识别，识别完之前按下的键先排队
        handler.postDelayed({
            if (controlActive() && epoch == scanEpoch) {
                scanEpoch++
                schedulePageRefresh(0L)
            }
        }, PANEL_OPEN_MS)
    }

    private fun executeCommand(command: GamepadCommand, page: PageContext): Boolean = try {
        router.route(command, page)
    } catch (e: Exception) {
        Log.e(TAG, "指令执行异常 $command", e)
        false
    }

    private fun throttleFor(command: GamepadCommand, page: PageContext, fromRepeat: Boolean): Long {
        val verticalVideo = page.state == PageState.NORMAL &&
            page.layout == PageLayout.VERTICAL_VIDEO
        return when {
            // 视频切换需要等翻页动画
            verticalVideo && (command == GamepadCommand.NAV_UP || command == GamepadCommand.NAV_DOWN ||
                    command == GamepadCommand.FAST_SCROLL_UP || command == GamepadCommand.FAST_SCROLL_DOWN) -> 450L

            command.repeatable -> if (fromRepeat) 200L else 140L
            else -> 320L
        }
    }

    /** Equivalent vertical-video gestures share one animation throttle per direction. */
    private fun throttleKeyFor(command: GamepadCommand, page: PageContext): GamepadCommand {
        if (page.state != PageState.NORMAL || page.layout != PageLayout.VERTICAL_VIDEO) {
            return command
        }
        return when (command) {
            GamepadCommand.FAST_SCROLL_UP -> GamepadCommand.NAV_UP
            GamepadCommand.FAST_SCROLL_DOWN -> GamepadCommand.NAV_DOWN
            else -> command
        }
    }

    // ---------------- 摇杆（Android 14+ 直接观察） ----------------

    override fun onMotionEvent(event: MotionEvent) {
        if (!controlActive()) return
        if (controlPaused) {
            axisResolver.reset()
            return
        }
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return
        if (overlays.isEditorShowing) {
            axisResolver.reset()
            return
        }
        val rootPkg = activeRootPackage()
        val page = pageForInput()
        if (page == null || !pageBelongsToActiveWindow(page, rootPkg)) {
            axisResolver.reset()
            return
        }
        if (isTransientSystemWindow(rootPkg) &&
            page.state != PageState.SHARE_PANEL
        ) {
            axisResolver.reset()
            return
        }
        val app = VideoApp.fromPackage(foregroundPkg)
        if (!VideoApp.isControlPackage(foregroundPkg) ||
            !ControlPreferences.isAppControlEnabled(this, app)
        ) {
            axisResolver.reset()
            return
        }
        axisResolver.onMotionEvent(event)
    }

    /** 兼容模式（<14 悬浮窗捕获）转发入口 */
    fun onExternalJoystickEvent(event: MotionEvent) {
        if (!controlActive()) return
        if (controlPaused) {
            axisResolver.reset()
            return
        }
        if (overlays.isEditorShowing) {
            axisResolver.reset()
            return
        }
        val rootPkg = activeRootPackage()
        val page = pageForInput()
        if (page == null || !pageBelongsToActiveWindow(page, rootPkg)) {
            axisResolver.reset()
            return
        }
        if (isTransientSystemWindow(rootPkg) &&
            page.state != PageState.SHARE_PANEL
        ) {
            axisResolver.reset()
            return
        }
        if (page.isShortVideoApp && !ControlPreferences.isAppControlEnabled(this, page.app)) {
            axisResolver.reset()
            return
        }
        axisResolver.onMotionEvent(event)
    }

    /**
     * The cached page is intentionally short-lived, but it can still outlive
     * a window transition by a few milliseconds. Never route input from that
     * stale context into a different foreground application.
     */
    private fun pageBelongsToActiveWindow(page: PageContext, rootPkg: String): Boolean {
        return ActiveWindowPolicy.belongsToActiveWindow(
            page = page,
            rootPackage = rootPkg,
            ownPackage = packageName,
            foregroundPackage = foregroundPkg,
            lastVideoPackage = lastVideoPkg,
        )
    }

    // ---------------- 自定义控制点 ----------------

    private fun executeCustomPoint(cp: CustomControlPoint) {
        val s = screen
        val start = GestureCoordinateMapper.point(
            left = s.left,
            top = s.top,
            width = s.width(),
            height = s.height(),
            xRatio = cp.xRatio,
            yRatio = cp.yRatio,
        )
        val w = s.width().toFloat()
        val h = s.height().toFloat()
        fun swipeBy(deltaX: Float, deltaY: Float): Boolean {
            val segment = GestureCoordinateMapper.swipeFrom(
                start = start,
                deltaX = deltaX,
                deltaY = deltaY,
                left = s.left,
                top = s.top,
                width = s.width(),
                height = s.height(),
            )
            return gestureProvider.swipe(
                segment.start.x,
                segment.start.y,
                segment.end.x,
                segment.end.y,
                250L,
            )
        }
        val ok = when (cp.gestureType) {
            GestureType.TAP -> gestureProvider.tap(start.x, start.y)
            GestureType.LONG_PRESS -> gestureProvider.longPress(start.x, start.y)
            GestureType.SWIPE_UP -> swipeBy(0f, -h * 0.3f)
            GestureType.SWIPE_DOWN -> swipeBy(0f, h * 0.3f)
            GestureType.SWIPE_LEFT -> swipeBy(-w * 0.3f, 0f)
            GestureType.SWIPE_RIGHT -> swipeBy(w * 0.3f, 0f)
        }
        if (ok) overlays.showFeedback(cp.name)
    }

    // ---------------- 控制会话 ----------------

    private fun controlActive(): Boolean = GamepadInputService.isRunning

    fun onControlStarted() {
        controlPaused = false
        onRouter { forgetOpened() }
        resetInputSession()
        // Re-evaluate the active window for each control session. This avoids
        // carrying a video host across a disabled period while a resolver or
        // another app remains visible.
        scanEpoch++
        foregroundPkg = ""
        lastVideoPkg = ""
        cachedPage = null
        cachedAt = 0L
        checkImeVisibility(forceNotify = true)
        overlays.showMode("手柄控制已开启")
        // 识别可能要几秒，不能在主线程等；扫描完成后由 applyScan 挂上摇杆悬浮窗
        requestScan()
        refreshDebugOverlay()
    }

    fun onControlStopped() {
        resetInputSession()
        overlays.hidePositionEditor()
        overlays.clearHighlight()
        overlays.hideLegend()
        overlays.showStopped("手柄控制已关闭")
        overlays.setDebugBounds(false, null)
        // Do not let a resolver opened by a previous session inherit the old
        // video host when the control switch is enabled again.
        scanEpoch++
        foregroundPkg = ""
        lastVideoPkg = ""
        cachedPage = null
        cachedAt = 0L
    }

    fun showPositionEditor() {
        if (!controlActive()) return
        val input = scanInput()
        scanHandler.post {
            val result = scan(input)
            handler.post {
                if (!controlActive()) return@post
                val page = if (input.epoch == scanEpoch) applyScan(result) else cachedPage
                if (overlays.showPositionEditor(page)) {
                    axisResolver.reset()
                    GamepadInputService.resetAxisInput()
                }
            }
        }
    }

    fun isPositionEditorActive(): Boolean = overlays.isEditorShowing

    // ---------------- 调试 ----------------

    fun refreshDebugOverlay() {
        val enabled = ControlPreferences.isShowBoundsEnabled(this) && controlActive()
        overlays.setDebugBounds(enabled, if (enabled) ::debugSnapshot else null)
    }

    /** HUD / 键位提示开关变化后按新配置重建叠加层 */
    fun refreshControlOverlays() {
        overlays.resetHud()
        if (!controlActive() || controlPaused) {
            overlays.hideLegend()
            return
        }
        requestScan()
        refreshDebugOverlay()
    }

    @Volatile
    private var debugItems: Pair<String, List<DebugBoundsView.LabeledRect>> = "" to emptyList()
    private val debugScanPosted = AtomicBoolean()

    /** 返回上一次的结果，同时在后台准备下一次 */
    private fun debugSnapshot(): Pair<String, List<DebugBoundsView.LabeledRect>> {
        val page = currentPage() ?: return "" to emptyList()
        if (debugScanPosted.compareAndSet(false, true)) {
            scanHandler.post {
                debugScanPosted.set(false)
                debugItems = try {
                    NodeUtils.withTreeCache { collectDebugItems(page) }
                } catch (_: Exception) {
                    "" to emptyList()
                }
            }
        }
        return debugItems
    }

    private fun collectDebugItems(page: PageContext): Pair<String, List<DebugBoundsView.LabeledRect>> {
        val root = contentRoot() ?: return page.fullLabel to emptyList()
        val items = mutableListOf<DebugBoundsView.LabeledRect>()

        val rail = RailScanner.scan(root, screen)
        rail.like?.let { items.add(DebugBoundsView.LabeledRect(it.bounds, "点赞", 0xFFFF5252.toInt())) }
        rail.comment?.let { items.add(DebugBoundsView.LabeledRect(it.bounds, "评论", 0xFF448AFF.toInt())) }
        rail.collect?.let { items.add(DebugBoundsView.LabeledRect(it.bounds, "收藏", 0xFFFFD740.toInt())) }
        rail.share?.let { items.add(DebugBoundsView.LabeledRect(it.bounds, "分享", 0xFF69F0AE.toInt())) }
        rail.follow?.let { items.add(DebugBoundsView.LabeledRect(it.bounds, "关注", 0xFFFF9E40.toInt())) }

        if (page.state == PageState.COMMENT_PANEL && page.commentPanel != null) {
            CommentScanner.listItems(root, page.commentPanel).forEach {
                items.add(DebugBoundsView.LabeledRect(it.bounds, "评论项", 0xFFB388FF.toInt()))
            }
        } else if (page.layout == PageLayout.WATERFALL_FEED) {
            GridScanner.scan(root, screen).cells.forEach {
                items.add(DebugBoundsView.LabeledRect(it.bounds, "卡片", 0xFF80DEEA.toInt()))
            }
        }
        return "${page.app.displayName} | ${page.fullLabel}" to items
    }

    /**
     * Debug：将当前页面的可访问性树 dump 到 Logcat
     * Logcat 过滤 "PageDump" 查看；长按右摇杆触发
     */
    fun dumpPageForDebug() {
        if (!controlActive()) return
        // 复杂页面要读好几秒，放在主线程会弹出"没有响应"
        val input = scanInput()
        scanHandler.post {
            val saved = try {
                dumpPage(input)
            } catch (e: Exception) {
                Log.w(TAG, "[PageDump] 采集失败: ${e.message}")
                false
            }
            if (saved) handler.post { overlays.showFeedback("页面结构已保存，可在设置页导出诊断包") }
        }
    }

    private fun dumpPage(input: ScanInput): Boolean {
        val root = contentRoot() ?: run {
            Log.w(TAG, "[PageDump] rootInActiveWindow 为空")
            return false
        }
        val pkg = root.packageName?.toString().orEmpty()
        val page = (scan(input) as? ScanResult.Page)?.page
        if (page == null || !pageBelongsToActiveWindow(page, pkg)) {
            Log.d(TAG, "[PageDump] 已取消：当前窗口不属于活动视频会话")
            return false
        }
        val sink = StringBuilder()
        sink.append("[PageDump] ========== ${page.app.displayName} | ${page.fullLabel} | $pkg ==========\n")
        // 识别所用的屏幕尺寸：横竖屏切换后若与根节点尺寸不一致，比例阈值会整体失效
        sink.append("[PageDump] screen=${screen.toShortString()}\n")
        dumpNodeRecursive(root, 0, sink)
        sink.append("[PageDump] ========== dump 结束 ==========\n")
        sink.lineSequence().forEach { if (it.isNotEmpty()) Log.i(TAG, it) }
        // 同步保存到诊断文件，供设置页「导出诊断包」分享给开发者
        saveDiagnosticsDump(sink.toString())
        return true
    }

    private fun dumpNodeRecursive(node: AccessibilityNodeInfo, depth: Int, sink: StringBuilder) {
        if (sink.length > DUMP_MAX_CHARS) return
        val indent = "  ".repeat(depth)
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString()?.take(60) ?: ""
        val desc = node.contentDescription?.toString()?.take(60) ?: ""
        val className = node.className?.toString()?.substringAfterLast('.') ?: ""
        val viewId = node.viewIdResourceName ?: ""
        val flags = buildString {
            if (node.isClickable) append("C")
            if (node.isScrollable) append("S")
            if (node.isFocusable) append("F")
            if (node.isSelected) append("s")
        }
        val info = buildString {
            append("$indent[$className] $rect")
            // Release diagnostics must not copy arbitrary account/content text out of the
            // target app. Debug builds retain labels for local scanner development.
            if (BuildConfig.DEBUG) {
                if (text.isNotEmpty()) append(" text=\"$text\"")
                if (desc.isNotEmpty()) append(" desc=\"$desc\"")
            } else if (text.isNotEmpty() || desc.isNotEmpty()) {
                append(" text=[redacted]")
            }
            if (viewId.isNotEmpty()) append(" id=${viewId.substringAfterLast('/')}")
            if (flags.isNotEmpty()) append(" [$flags]")
        }
        sink.append("[PageDump] ").append(info).append('\n')
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { dumpNodeRecursive(it, depth + 1, sink) }
        }
    }

    private fun saveDiagnosticsDump(content: String) {
        try {
            val dir = java.io.File(filesDir, "diagnostics")
            if (!dir.exists()) dir.mkdirs()
            java.io.File(dir, DUMP_FILE_NAME).writeText(
                "采集时间: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())}\n$content",
                Charsets.UTF_8,
            )
        } catch (e: Exception) {
            Log.w(TAG, "诊断文件写入失败: ${e.message}")
        }
    }

    /** Packages used by Android/MIUI transient windows such as the resolver. */
    private fun isTransientSystemWindow(pkg: String): Boolean =
        ActiveWindowPolicy.isTransientSystemWindow(pkg)

    private fun isSharePanelWindow(pkg: String): Boolean {
        if (isTransientSystemWindow(pkg)) return true
        if (lastVideoPkg.isEmpty()) return false
        return rootInActiveWindow?.let { detectSharePanelSafely(it) } == true
    }

    private fun detectSharePanelSafely(root: AccessibilityNodeInfo): Boolean = try {
        PageDetector.detectSharePanel(root, screen)
    } catch (e: Exception) {
        Log.w(TAG, "分享面板扫描失败: ${e.message}")
        false
    }

    private fun registerInputDeviceListener() {
        if (inputDeviceListenerRegistered) return
        inputManager.registerInputDeviceListener(inputDeviceListener, handler)
        inputDeviceListenerRegistered = true
    }

    private fun unregisterInputDeviceListener() {
        if (!inputDeviceListenerRegistered) return
        inputManager.unregisterInputDeviceListener(inputDeviceListener)
        inputDeviceListenerRegistered = false
    }

    companion object {
        private const val TAG = "ShortVideoA11y"
        private const val MAX_REFRESH_WAIT_MS = 600L
        private const val WINDOW_TYPE_WAIT_MS = 120L
        private const val SLIVER_PX = 4
        /** 悬浮窗移除后，视频 App 拿回窗口焦点需要的时间 */
        private const val TEXT_FIELD_CLICK_DELAY_MS = 350L
        private const val TEXT_INPUT_HOLD_MS = 2_500L
        /** 搜索框下沿不超过屏幕高度的这个比例 */
        private const val SEARCH_FIELD_MAX_BOTTOM = 0.2f
        private const val MAX_HOST_MISSES = 6
        private const val HOST_RETRY_MS = 150L
        private const val PENDING_COMMAND_MAX_MS = 5000L
        private const val MAX_PENDING_COMMANDS = 3
        private const val MAX_QUEUED_COMMANDS = 1
        private const val PANEL_OPEN_MS = 450L
        private const val MAX_UNREADY_WAIT_MS = 2000L

        /** 按键后这段时间内保持较快的识别频率 */
        private const val ACTIVE_SCAN_MS = 3000L
        private const val SETTLING_MS = 2500L
        private const val SETTLING_RESCAN_MS = 250L
        private const val MAX_CONTENT_SCAN_GAP_MS = 8000L
        private const val PAGE_CACHE_MS = 350L
        private const val MAX_PAGE_CACHE_MS = 6000L
        private const val DUMP_MAX_CHARS = 1_000_000
        const val DUMP_FILE_NAME = "page_dump_latest.txt"
        private val OWN_ACTIVITY_CLASSES = setOf(
            "com.shortvideocontrol.MainActivity",
            "com.shortvideocontrol.OnboardingActivity",
            "com.shortvideocontrol.GamepadActivity",
            "com.shortvideocontrol.SettingsActivity",
            "com.shortvideocontrol.KeyMappingActivity",
            "com.shortvideocontrol.CustomControlActivity",
            "com.shortvideocontrol.HelpActivity",
            "com.shortvideocontrol.CalibrationTrampolineActivity",
        )

        internal fun isOwnActivityClass(className: String): Boolean =
            className in OWN_ACTIVITY_CLASSES

        @Volatile
        var instance: ShortVideoAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
