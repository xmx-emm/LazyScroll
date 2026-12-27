package com.shortvideocontrol

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.view.Menu
import android.view.MenuItem
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.config.ConfigTransfer
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.config.GamepadDevice
import com.shortvideocontrol.config.GamepadDeviceRepository
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.input.AxisInputInterpreter
import com.shortvideocontrol.databinding.ActivityMainBinding
import com.shortvideocontrol.databinding.DialogHudSettingsBinding
import com.shortvideocontrol.databinding.ItemSetupStepBinding
import com.shortvideocontrol.service.GamepadInputService
import com.shortvideocontrol.service.GamepadTileService
import com.shortvideocontrol.util.AccessibilityServiceStatus
import com.shortvideocontrol.util.GamepadScanner
import com.shortvideocontrol.util.GamepadUtils
import com.shortvideocontrol.util.OnboardingFlow
import com.shortvideocontrol.util.SetupChecklist
import com.shortvideocontrol.util.SetupEnvironment
import com.shortvideocontrol.util.UpdatePrompt
import java.io.ByteArrayOutputStream
import java.io.InputStream

class MainActivity : AppCompatActivity() {

    private companion object {
        const val MAX_CONFIG_IMPORT_BYTES = 512 * 1024
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var deviceRepository: GamepadDeviceRepository
    private lateinit var keyMappingRepository: KeyMappingRepository
    private val handler = Handler(Looper.getMainLooper())
    private var serviceStateReceiverRegistered = false
    private var a11yPollRemaining = 0
    private val a11yPollRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            updateUI()
            if (a11yPollRemaining > 0 && !AccessibilityServiceStatus.isEnabled(this@MainActivity)) {
                a11yPollRemaining--
                handler.postDelayed(this, 400)
            } else {
                a11yPollRemaining = 0
            }
        }
    }
    private val a11yStateListener = AccessibilityManager.AccessibilityStateChangeListener {
        handler.post { if (!isFinishing && !isDestroyed) updateUI() }
    }
    private val serviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                GamepadInputService.ACTION_RUNNING_STATE_CHANGED,
                AccessibilityServiceStatus.ACTION_STATE_CHANGED,
                -> updateUI()
            }
        }
    }

    private val targetApps = SetupEnvironment.targetApps

    /** null = 跟随完成状态自动展开/收起；用户点过之后记住其选择（仅本次界面生命周期）。 */
    private var setupExpandedOverride: Boolean? = null
    private var launchButtonsBuilt = false

    private val controlledApps = listOf(
        VideoApp.DOUYIN,
        VideoApp.BILIBILI,
        VideoApp.KUAISHOU,
        VideoApp.XIAOHONGSHU,
    )

    private val exportConfigLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri ?: return@registerForActivityResult
            try {
                contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(ConfigTransfer.export(this).toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, R.string.config_exported, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, R.string.config_export_failed, Toast.LENGTH_SHORT).show()
            }
        }

    private val importConfigLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@registerForActivityResult
            val result = try {
                val json = contentResolver.openInputStream(uri)?.use(::readUtf8Limited)
                json?.let { ConfigTransfer.import(this, it) }
            } catch (_: Exception) {
                null
            }
            if (result == null) {
                Toast.makeText(this, R.string.config_import_failed, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(
                    this,
                    getString(
                        R.string.config_imported,
                        result.keyMappings,
                        result.customPoints,
                        result.positionGroups,
                    ),
                    Toast.LENGTH_LONG,
                ).show()
                refreshToggleStates()
                setupAppToggles()
                updateKeymapSummary()
            }
        }

    private val exportDiagnosticsLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            uri ?: return@registerForActivityResult
            try {
                contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(buildDiagnosticsReport().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, R.string.diagnostics_exported, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, R.string.config_export_failed, Toast.LENGTH_SHORT).show()
            }
        }

    /** 环境信息 + 最近一次页面结构 dump（视频页内长按右摇杆采集） */
    private fun buildDiagnosticsReport(): String {
        val sb = StringBuilder()
        sb.append("躺刷 LazyScroll 诊断包\n")
        sb.append("应用版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
        sb.append("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("设备: ${Build.MANUFACTURER} ${Build.MODEL}\n")
        for ((label, pkg) in targetApps) {
            val versionName = try {
                packageManager.getPackageInfo(pkg, 0).versionName
            } catch (_: Exception) {
                null
            }
            sb.append("$label: ${versionName ?: "未安装"}\n")
        }
        sb.append('\n')
        val dumpFile = java.io.File(
            java.io.File(filesDir, "diagnostics"),
            com.shortvideocontrol.accessibility.ShortVideoAccessibilityService.DUMP_FILE_NAME,
        )
        if (dumpFile.exists()) {
            sb.append(dumpFile.readText(Charsets.UTF_8))
        } else {
            sb.append(getString(R.string.diagnostics_no_dump)).append('\n')
        }
        return sb.toString()
    }

    /** Bound user-selected config input so a malformed document cannot exhaust app memory. */
    private fun readUtf8Limited(input: InputStream): String? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_CONFIG_IMPORT_BYTES) return null
            output.write(buffer, 0, count)
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        binding.tvVersion.text = getString(R.string.version_footer, BuildConfig.VERSION_NAME)

        deviceRepository = GamepadDeviceRepository(this)
        keyMappingRepository = KeyMappingRepository(this)
        setupClickListeners()
        refreshToggleStates()
        setupAppToggles()
        updateUI()
        refreshGamepadList()
        handleDebugTestIntent(intent)

        if (savedInstanceState == null && OnboardingFlow.shouldAutoShow(
                onboardingDone = SetupEnvironment.isOnboardingDone(this),
                accessibilityEnabled = isAccessibilityServiceEnabled(),
            )
        ) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.menuAddTile -> {
            addTile()
            true
        }
        R.id.menuHelp -> {
            startActivity(Intent(this, HelpActivity::class.java)); true
        }
        R.id.menuGuide -> {
            startActivity(Intent(this, OnboardingActivity::class.java)); true
        }
        R.id.menuSelfCheck -> {
            runSelfCheck(); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateUI()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugTestIntent(intent)
    }

    /** 调试链路：adb shell am start -n .../.MainActivity --es test_cmd NAV_DOWN [--ei test_delay 4000] */
    private fun handleDebugTestIntent(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        android.util.Log.d("MainActivity", "handleDebugTestIntent: cmd=${intent?.getStringExtra("test_cmd")}")
        val cmdName = intent?.getStringExtra("test_cmd") ?: return
        val delay = intent.getIntExtra("test_delay", 4000).toLong()
        if (cmdName == "EDITOR") {
            handler.postDelayed({
                com.shortvideocontrol.accessibility.ShortVideoAccessibilityService.instance?.showPositionEditor()
            }, delay)
            return
        }
        if (cmdName == "HIGHLIGHT") {
            handler.postDelayed({
                val svc = com.shortvideocontrol.accessibility.ShortVideoAccessibilityService.instance ?: return@postDelayed
                svc.overlays.highlight(
                    android.graphics.Rect(60, 900, 530, 1750),
                    com.shortvideocontrol.accessibility.overlay.HighlightStyle.CARD,
                )
                svc.overlays.showMode("高亮测试")
            }, delay)
            return
        }
        if (cmdName == "DUMP") {
            handler.postDelayed({
                com.shortvideocontrol.accessibility.ShortVideoAccessibilityService.instance?.dumpPageForDebug()
            }, delay)
            return
        }
        val command = GamepadCommand.entries.find { it.name == cmdName } ?: return
        Toast.makeText(this, "将在 ${delay}ms 后执行 $cmdName，请切到目标 App", Toast.LENGTH_SHORT).show()
        handler.postDelayed({
            com.shortvideocontrol.accessibility.ShortVideoAccessibilityService.instance
                ?.dispatchCommand(command, fromRepeat = false)
        }, delay)
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置返回后，安装/卸载目标 App 可能已变化
        launchButtonsBuilt = false
        updateUI()
        refreshGamepadList()
        updateKeymapSummary()
        if (!AccessibilityServiceStatus.isEnabled(this)) startA11yPoll()
        UpdatePrompt.autoCheck(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateUI()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            serviceStateReceiver,
            IntentFilter().apply {
                addAction(GamepadInputService.ACTION_RUNNING_STATE_CHANGED)
                addAction(AccessibilityServiceStatus.ACTION_STATE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        serviceStateReceiverRegistered = true
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        am.addAccessibilityStateChangeListener(a11yStateListener)
        updateUI()
    }

    override fun onStop() {
        stopA11yPoll()
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        am.removeAccessibilityStateChangeListener(a11yStateListener)
        if (serviceStateReceiverRegistered) {
            unregisterReceiver(serviceStateReceiver)
            serviceStateReceiverRegistered = false
        }
        super.onStop()
    }

    // ---------------- 手柄按键实时测试 ----------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val device = event.device
            if (device != null && GamepadUtils.isUsableGamepadKey(
                    keyCode = event.keyCode,
                    deviceId = event.deviceId,
                    isVirtual = device.isVirtual,
                    sources = device.sources,
                )
            ) {
                val keyCode = AxisInputInterpreter.effectiveDpadKeyCode(
                    keyCode = event.keyCode,
                    deviceName = device.name,
                    sidewaysGrip = ControlPreferences.isJoyconSidewaysEnabled(this),
                )
                val name = KeyCodeNames.getName(keyCode)
                val command = keyMappingRepository.getMappings()[keyCode]
                binding.tvKeyTest.text = if (command == null) {
                    getString(R.string.key_test_result, name)
                } else {
                    getString(R.string.key_test_result_command, name, " → ${command.displayName}")
                }
                binding.tvKeyTest.setTextColor(ContextCompat.getColor(this, R.color.primary))
                if (binding.tvNoGamepad.isVisible) {
                    refreshGamepadList()
                    updateUI()
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------- 交互 ----------------

    private fun setupClickListeners() {
        binding.btnQuickStart.setOnClickListener { onPrimaryAction() }
        binding.setupHeader.setOnClickListener {
            val expanded = binding.setupList.isVisible
            setupExpandedOverride = !expanded
            updateUI()
        }
        binding.btnKeyMapping.setOnClickListener {
            startActivity(Intent(this, KeyMappingActivity::class.java))
        }
        binding.btnCustomControl.setOnClickListener {
            startActivity(Intent(this, CustomControlActivity::class.java))
        }
        binding.btnHelp.setOnClickListener {
            startActivity(Intent(this, HelpActivity::class.java))
        }
        binding.btnGuide.setOnClickListener {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        binding.btnHudSettings.setOnClickListener { showHudSettingsDialog() }
        binding.btnExportConfig.setOnClickListener {
            exportConfigLauncher.launch("lazyscroll-config.json")
        }
        binding.btnImportConfig.setOnClickListener {
            importConfigLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        binding.btnExportDiagnostics.setOnClickListener {
            exportDiagnosticsLauncher.launch("lazyscroll-diagnostics.txt")
        }

        binding.switchHighlight.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setHighlightEnabled(this, checked)
        }
        binding.switchHud.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setHudEnabled(this, checked)
        }
        binding.switchLegend.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setLegendEnabled(this, checked)
            ShortVideoAccessibilityService.instance?.refreshControlOverlays()
        }
        binding.switchJoyconSideways.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setJoyconSidewaysEnabled(this, checked)
        }
        binding.switchComboPause.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setComboPauseEnabled(this, checked)
        }
        binding.switchShowBounds.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setShowBoundsEnabled(this, checked)
            GamepadInputService.refreshDebugOverlay()
        }
    }

    /** 开关状态统一回填（初始化与导入配置后复用） */
    private fun refreshToggleStates() {
        binding.switchHighlight.isChecked = ControlPreferences.isHighlightEnabled(this)
        binding.switchHud.isChecked = ControlPreferences.isHudEnabled(this)
        binding.switchLegend.isChecked = ControlPreferences.isLegendEnabled(this)
        binding.switchJoyconSideways.isChecked = ControlPreferences.isJoyconSidewaysEnabled(this)
        binding.switchComboPause.isChecked = ControlPreferences.isComboPauseEnabled(this)
        binding.switchShowBounds.isChecked = ControlPreferences.isShowBoundsEnabled(this)
    }

    /** 受控应用逐个开关；关闭后该 App 内手柄按键全部放行 */
    private fun setupAppToggles() {
        binding.appToggleList.removeAllViews()
        for (app in controlledApps) {
            binding.appToggleList.addView(
                SwitchMaterial(this).apply {
                    text = app.displayName
                    textSize = 14f
                    isChecked = ControlPreferences.isAppControlEnabled(this@MainActivity, app)
                    setOnCheckedChangeListener { _, checked ->
                        ControlPreferences.setAppControlEnabled(this@MainActivity, app, checked)
                    }
                }
            )
        }
    }

    private fun refreshLaunchButtons() {
        if (launchButtonsBuilt) return
        launchButtonsBuilt = true
        binding.appLaunchRow.removeAllViews()
        val installed = SetupEnvironment.installedTargetApps(this)
        binding.tvNoTargetApps.visibility = if (installed.isEmpty()) View.VISIBLE else View.GONE
        AppLaunchButtons.addTo(this, binding.appLaunchRow, installed) { launchIntent ->
            SetupEnvironment.launchTarget(this, launchIntent)
        }
    }

    /** 主按钮三态：未开无障碍 → 去开启；就绪 → 开始控制；运行中 → 停止控制。 */
    private fun onPrimaryAction() {
        when {
            GamepadInputService.isRunning -> SetupEnvironment.stopControl(this)
            !isAccessibilityServiceEnabled() -> {
                SetupEnvironment.openAccessibilitySettings(this)
                startA11yPoll()
            }
            else -> SetupEnvironment.startControl(this)
        }
    }

    /** 把开关加进控制中心：Android 13+ 由系统弹窗添加，其余系统说明手动步骤 */
    private fun addTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            showAddTileGuide()
            return
        }
        GamepadTileService.requestAdd(this) { added ->
            if (isFinishing || isDestroyed) return@requestAdd
            when (added) {
                true -> Toast.makeText(this, R.string.tile_added, Toast.LENGTH_LONG).show()
                false -> Unit
                null -> showAddTileGuide()
            }
        }
    }

    private fun showAddTileGuide() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.btn_add_tile)
            .setMessage(R.string.tile_manual_guide)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ---------------- 状态刷新 ----------------

    private fun updateUI() {
        val summary = SetupEnvironment.summary(this)
        val a11yOn = summary.canStartControl
        val running = GamepadInputService.isRunning

        val indicator = binding.statusIndicator.background?.mutate()
        if (indicator is GradientDrawable) {
            indicator.setColor(
                ContextCompat.getColor(
                    this,
                    when {
                        running -> R.color.status_ok
                        a11yOn -> R.color.status_warn
                        else -> R.color.status_off
                    }
                )
            )
        }

        binding.tvStatusTitle.setText(
            when {
                running -> R.string.status_running
                a11yOn -> R.string.status_ready
                else -> R.string.status_need_setup
            }
        )
        binding.tvStatusDetail.setText(
            when {
                running -> R.string.status_running_detail
                a11yOn -> R.string.status_ready_detail
                else -> R.string.status_need_setup_detail
            }
        )
        binding.btnQuickStart.setText(
            when {
                running -> R.string.btn_stop_control
                a11yOn -> R.string.btn_start_control
                else -> R.string.btn_finish_setup
            }
        )
        refreshLaunchButtons()
        renderSetupChecklist(summary)
    }

    private fun renderSetupChecklist(summary: SetupChecklist.Summary) {
        binding.tvSetupProgress.text = if (summary.allDone) {
            getString(R.string.setup_all_done)
        } else {
            getString(R.string.setup_progress, summary.doneCount, summary.totalCount)
        }
        binding.tvSetupProgress.setTextColor(
            ContextCompat.getColor(this, if (summary.allDone) R.color.status_ok else R.color.status_warn)
        )
        val expanded = setupExpandedOverride ?: !summary.allDone
        binding.setupList.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.tvSetupToggle.setText(if (expanded) R.string.action_collapse else R.string.action_expand)
        if (!expanded) return

        binding.setupList.removeAllViews()
        for (item in summary.items) {
            val row = ItemSetupStepBinding.inflate(layoutInflater, binding.setupList, true)
            val (title, desc, actionLabel) = when (item.step) {
                SetupChecklist.Step.GAMEPAD -> {
                    val names = GamepadScanner.getConnectedGamepads().joinToString("、") { it.displayName }
                    Triple(
                        R.string.setup_gamepad_title,
                        if (item.done) getString(R.string.setup_gamepad_done, names) else getString(R.string.setup_gamepad_desc),
                        R.string.btn_test_keys,
                    )
                }
                SetupChecklist.Step.ACCESSIBILITY ->
                    Triple(R.string.setup_a11y_title, getString(R.string.setup_a11y_desc), R.string.btn_go_enable)
                SetupChecklist.Step.OVERLAY ->
                    Triple(R.string.setup_overlay_title, getString(R.string.setup_overlay_desc), R.string.btn_go_allow)
                SetupChecklist.Step.NOTIFICATION ->
                    Triple(R.string.setup_notification_title, getString(R.string.setup_notification_desc), R.string.btn_go_enable)
                SetupChecklist.Step.BATTERY ->
                    Triple(R.string.setup_battery_title, getString(R.string.setup_battery_desc), R.string.btn_go_allow)
                SetupChecklist.Step.AUTOSTART ->
                    Triple(
                        R.string.setup_miui_title,
                        getString(if (item.done) R.string.setup_miui_done else R.string.setup_miui_desc),
                        R.string.btn_go_settings,
                    )
            }
            val level = getString(
                when {
                    item.required -> R.string.setup_required
                    item.step == SetupChecklist.Step.OVERLAY -> R.string.setup_optional
                    else -> R.string.setup_recommended
                }
            )
            bindSetupRow(row, getString(title), "$level · $desc", item.done, actionLabel) {
                onSetupAction(item.step)
            }
        }
        if (SetupEnvironment.isXiaomiFamily && summary.items.none { it.step == SetupChecklist.Step.AUTOSTART }) {
            val row = ItemSetupStepBinding.inflate(layoutInflater, binding.setupList, true)
            bindSetupRow(
                row,
                getString(R.string.setup_miui_title),
                getString(R.string.setup_miui_desc),
                done = null,
                actionLabel = R.string.btn_go_settings,
            ) { SetupEnvironment.openAppDetails(this) }
        }
    }

    /** done = null 表示无法自动检测的提示项（如读不到自启动状态的小米系统）。 */
    private fun bindSetupRow(
        row: ItemSetupStepBinding,
        title: String,
        desc: String,
        done: Boolean?,
        actionLabel: Int,
        onAction: () -> Unit,
    ) {
        row.tvStepTitle.text = title
        row.tvStepDesc.text = desc
        row.tvStepMark.setText(
            when (done) {
                true -> R.string.done_mark
                false -> R.string.todo_mark
                null -> R.string.info_mark
            }
        )
        (row.tvStepMark.background?.mutate() as? GradientDrawable)?.setColor(
            ContextCompat.getColor(
                this,
                when (done) {
                    true -> R.color.status_ok
                    false -> R.color.status_warn
                    null -> R.color.status_off
                }
            )
        )
        row.btnStepAction.visibility = if (done == true) View.GONE else View.VISIBLE
        row.btnStepAction.setText(actionLabel)
        row.btnStepAction.setOnClickListener { onAction() }
    }

    private fun onSetupAction(step: SetupChecklist.Step) {
        when (step) {
            SetupChecklist.Step.GAMEPAD -> {
                binding.scrollMain.post {
                    // tvKeyTest → 卡片内 LinearLayout → MaterialCardView（滚动内容的直接子项）
                    val card = binding.tvKeyTest.parent.parent as View
                    binding.scrollMain.smoothScrollTo(0, card.top)
                }
            }
            SetupChecklist.Step.ACCESSIBILITY -> {
                SetupEnvironment.openAccessibilitySettings(this)
                startA11yPoll()
            }
            SetupChecklist.Step.OVERLAY -> SetupEnvironment.openOverlaySettings(this)
            SetupChecklist.Step.NOTIFICATION -> SetupEnvironment.requestNotifications(this)
            SetupChecklist.Step.BATTERY -> SetupEnvironment.openBatteryWhitelist(this)
            SetupChecklist.Step.AUTOSTART -> SetupEnvironment.openAppDetails(this)
        }
    }

    private fun updateKeymapSummary() {
        val mappings = keyMappingRepository.getMappings()
        fun keysFor(command: GamepadCommand): String {
            val names = mappings.filterValues { it == command }.keys
                .joinToString("/") { KeyCodeNames.getName(it).substringBefore("/") }
            return names.ifEmpty { "未绑定" }
        }
        val lines = listOf(
            "方向键·左摇杆　切视频 / 选卡片 / 翻评论",
            "${keysFor(GamepadCommand.CONFIRM)}　确认：打开卡片 / 展开回复 / 暂停",
            "${keysFor(GamepadCommand.BACK)}　返回 / 关闭评论区",
            "${keysFor(GamepadCommand.LIKE)}　点赞（视频或选中评论）",
            "${keysFor(GamepadCommand.OPEN_COMMENTS)}　打开/关闭评论区",
            "${keysFor(GamepadCommand.COLLECT)}　收藏　　${keysFor(GamepadCommand.FOLLOW)}　关注",
            "${keysFor(GamepadCommand.SHARE)}　分享　　右摇杆　快速滚动",
        )
        binding.tvKeymapSummary.text = lines.joinToString("\n")
    }

    // ---------------- 系统状态 ----------------

    private fun isAccessibilityServiceEnabled(): Boolean =
        AccessibilityServiceStatus.isEnabled(this)

    private fun startA11yPoll() {
        a11yPollRemaining = 8
        handler.removeCallbacks(a11yPollRunnable)
        handler.postDelayed(a11yPollRunnable, 300)
    }

    private fun stopA11yPoll() {
        a11yPollRemaining = 0
        handler.removeCallbacks(a11yPollRunnable)
    }

    // ---------------- 一键自检 ----------------

    private fun runSelfCheck() {
        val lines = mutableListOf<String>()
        fun add(ok: Boolean, label: String) {
            lines += (if (ok) "✓ " else "✗ ") + label
        }
        add(GamepadScanner.getConnectedGamepads().isNotEmpty(), getString(R.string.check_gamepad_label))
        add(isAccessibilityServiceEnabled(), getString(R.string.check_a11y_label))
        if (SetupEnvironment.needsOverlayStep) {
            add(android.provider.Settings.canDrawOverlays(this), getString(R.string.check_overlay_label))
        } else {
            lines += "— " + getString(R.string.check_overlay_skip)
        }
        add(
            NotificationManagerCompat.from(this).areNotificationsEnabled(),
            getString(R.string.check_notification_label),
        )
        add(SetupEnvironment.isIgnoringBatteryOptimizations(this), getString(R.string.check_battery_label))
        add(GamepadInputService.isRunning, getString(R.string.check_service_label))
        val installed = targetApps
            .filter { (_, pkg) -> packageManager.getLaunchIntentForPackage(pkg) != null }
            .map { (label, _) -> label }
        lines += if (installed.isEmpty()) {
            "✗ " + getString(R.string.check_apps_none)
        } else {
            "✓ " + getString(R.string.check_apps_label, installed.joinToString("、"))
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.self_check_title)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(R.string.action_close, null)
            .show()
    }

    // ---------------- HUD 显示设置 ----------------

    private fun showHudSettingsDialog() {
        val dialogBinding = DialogHudSettingsBinding.inflate(layoutInflater)
        if (ControlPreferences.isHudAtBottom(this)) {
            dialogBinding.radioHudBottom.isChecked = true
        } else {
            dialogBinding.radioHudTop.isChecked = true
        }
        dialogBinding.sliderHudScale.value = ControlPreferences.getHudScalePercent(this).toFloat()
        dialogBinding.sliderHudOpacity.value = ControlPreferences.getHudOpacityPercent(this).toFloat()
        dialogBinding.sliderHudDuration.value = ControlPreferences.getHudFeedbackDurationMs(this).toFloat()

        fun updateLabels() {
            dialogBinding.tvHudScaleLabel.text =
                getString(R.string.hud_scale_label, dialogBinding.sliderHudScale.value.toInt())
            dialogBinding.tvHudOpacityLabel.text =
                getString(R.string.hud_opacity_label, dialogBinding.sliderHudOpacity.value.toInt())
            dialogBinding.tvHudDurationLabel.text =
                getString(R.string.hud_duration_label, dialogBinding.sliderHudDuration.value / 1000f)
        }
        updateLabels()
        dialogBinding.sliderHudScale.addOnChangeListener { _, _, _ -> updateLabels() }
        dialogBinding.sliderHudOpacity.addOnChangeListener { _, _, _ -> updateLabels() }
        dialogBinding.sliderHudDuration.addOnChangeListener { _, _, _ -> updateLabels() }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.hud_settings_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.action_save_short) { _, _ ->
                ControlPreferences.setHudAtBottom(this, dialogBinding.radioHudBottom.isChecked)
                ControlPreferences.setHudScalePercent(this, dialogBinding.sliderHudScale.value.toInt())
                ControlPreferences.setHudOpacityPercent(this, dialogBinding.sliderHudOpacity.value.toInt())
                ControlPreferences.setHudFeedbackDurationMs(this, dialogBinding.sliderHudDuration.value.toLong())
                ShortVideoAccessibilityService.instance?.refreshControlOverlays()
                ShortVideoAccessibilityService.instance?.overlays?.showFeedback(
                    getString(R.string.hud_settings_saved),
                )
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun refreshGamepadList() {
        val gamepads = GamepadScanner.getConnectedGamepads()
        deviceRepository.migrateLegacySelection(gamepads)
        val radioGroup = binding.radioGroupDevices

        radioGroup.setOnCheckedChangeListener(null)
        radioGroup.clearCheck()
        radioGroup.removeAllViews()
        radioGroup.visibility = if (gamepads.isEmpty()) View.GONE else View.VISIBLE
        binding.tvDeviceLabel.visibility = radioGroup.visibility
        binding.tvNoGamepad.visibility = if (gamepads.isEmpty()) View.VISIBLE else View.GONE

        if (gamepads.isEmpty()) return

        val allRadio = RadioButton(this).apply {
            id = GamepadDeviceRepository.RADIO_ID_ALL_DEVICES
            text = getString(R.string.all_devices)
            setPadding(24, 24, 16, 24)
        }
        radioGroup.addView(allRadio)

        val devicesByRadioId = mutableMapOf<Int, GamepadDevice>()
        gamepads.forEach { device ->
            val radioId = View.generateViewId()
            devicesByRadioId[radioId] = device
            radioGroup.addView(RadioButton(this).apply {
                id = radioId
                text = device.displayName
                setPadding(24, 24, 16, 24)
            })
        }

        val selectedId = when {
            deviceRepository.selectsAllDevices -> GamepadDeviceRepository.RADIO_ID_ALL_DEVICES
            else -> devicesByRadioId.entries
                .firstOrNull { (_, device) -> deviceRepository.isSelected(device) }
                ?.key ?: View.NO_ID
        }
        if (selectedId != View.NO_ID) radioGroup.check(selectedId)

        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == GamepadDeviceRepository.RADIO_ID_ALL_DEVICES) {
                deviceRepository.selectAllDevices()
            } else {
                devicesByRadioId[checkedId]?.let(deviceRepository::selectDevice)
            }
        }
    }
}
