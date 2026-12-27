package com.shortvideocontrol

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.view.Menu
import android.view.MenuItem
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService
import com.shortvideocontrol.databinding.ActivityMainBinding
import com.shortvideocontrol.databinding.ItemSetupStepBinding
import com.shortvideocontrol.service.GamepadInputService
import com.shortvideocontrol.service.GamepadTileService
import com.shortvideocontrol.util.AccessibilityServiceStatus
import com.shortvideocontrol.util.GamepadScanner
import com.shortvideocontrol.util.OnboardingFlow
import com.shortvideocontrol.util.SetupChecklist
import com.shortvideocontrol.util.SetupEnvironment
import com.shortvideocontrol.util.UpdatePrompt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val handler = Handler(Looper.getMainLooper())
    private var serviceStateReceiverRegistered = false
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = updateUI()
        override fun onInputDeviceChanged(deviceId: Int) = updateUI()
        override fun onInputDeviceRemoved(deviceId: Int) = updateUI()
    }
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

    /** 默认只列未完成的准备项，展开后显示全部 */
    private var setupExpanded = false
    private var launchButtonsBuilt = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)

        setupClickListeners()
        updateUI()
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
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputDeviceListener, handler)
        updateUI()
    }

    override fun onStop() {
        stopA11yPoll()
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        am.removeAccessibilityStateChangeListener(a11yStateListener)
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputDeviceListener)
        if (serviceStateReceiverRegistered) {
            unregisterReceiver(serviceStateReceiver)
            serviceStateReceiverRegistered = false
        }
        super.onStop()
    }

    // ---------------- 交互 ----------------

    private fun setupClickListeners() {
        binding.btnQuickStart.setOnClickListener { onPrimaryAction() }
        binding.setupHeader.setOnClickListener {
            setupExpanded = !setupExpanded
            updateUI()
        }
        binding.rowGamepad.setOnClickListener {
            startActivity(Intent(this, GamepadActivity::class.java))
        }
        binding.rowSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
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
        val gamepads = GamepadScanner.getConnectedGamepads()
        binding.tvGamepadSummary.text = if (gamepads.isEmpty()) {
            getString(R.string.no_gamepad)
        } else {
            getString(R.string.setup_gamepad_done, gamepads.joinToString("、") { it.displayName })
        }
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
        binding.tvSetupToggle.setText(if (setupExpanded) R.string.action_collapse else R.string.action_expand)
        // 一项都没完成时，展开和收起内容相同
        binding.tvSetupToggle.isVisible = summary.doneCount > 0
        binding.setupHeader.isClickable = summary.doneCount > 0

        binding.setupList.removeAllViews()
        for (item in summary.visibleItems(setupExpanded)) {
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
        if ((setupExpanded || !summary.allDone) && SetupEnvironment.isXiaomiFamily &&
            summary.items.none { it.step == SetupChecklist.Step.AUTOSTART }
        ) {
            val row = ItemSetupStepBinding.inflate(layoutInflater, binding.setupList, true)
            bindSetupRow(
                row,
                getString(R.string.setup_miui_title),
                getString(R.string.setup_miui_desc),
                done = null,
                actionLabel = R.string.btn_go_settings,
            ) { SetupEnvironment.openAppDetails(this) }
        }
        binding.setupList.isVisible = binding.setupList.isNotEmpty()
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
            SetupChecklist.Step.GAMEPAD -> startActivity(Intent(this, GamepadActivity::class.java))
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
        val installed = SetupEnvironment.targetApps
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
}
