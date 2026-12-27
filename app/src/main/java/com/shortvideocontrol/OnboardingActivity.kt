package com.shortvideocontrol

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.databinding.ActivityOnboardingBinding
import com.shortvideocontrol.databinding.ItemAppLaunchBinding
import com.shortvideocontrol.input.AxisInputInterpreter
import com.shortvideocontrol.util.AccessibilityServiceStatus
import com.shortvideocontrol.util.GamepadScanner
import com.shortvideocontrol.util.GamepadUtils
import com.shortvideocontrol.util.OnboardingFlow
import com.shortvideocontrol.util.OnboardingFlow.Page
import com.shortvideocontrol.util.SetupEnvironment

/**
 * 首次使用引导：逐页说明并实时显示每项设置的状态。
 * 只读取状态、跳转系统设置；不改变任何输入/控制逻辑。
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var keyMappingRepository: KeyMappingRepository
    private val pages = OnboardingFlow.pages(SetupEnvironment.needsOverlayStep)
    private var index = 0
    private val handler = Handler(Looper.getMainLooper())
    private var pollRemaining = 0
    private var receiverRegistered = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            refreshStatus()
            if (pollRemaining-- > 0) handler.postDelayed(this, 500)
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        keyMappingRepository = KeyMappingRepository(this)
        index = savedInstanceState?.getInt(STATE_INDEX, 0)?.coerceIn(0, pages.lastIndex) ?: 0

        binding.btnSkip.setOnClickListener { finishGuide() }
        binding.btnBack.setOnClickListener { go(index - 1) }
        binding.btnNext.setOnClickListener {
            if (index == pages.lastIndex) finishGuide() else go(index + 1)
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (index > 0) go(index - 1) else finishGuide()
            }
        })
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_INDEX, index)
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(AccessibilityServiceStatus.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
    }

    override fun onStop() {
        handler.removeCallbacks(pollRunnable)
        if (receiverRegistered) {
            unregisterReceiver(stateReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        // 从系统设置页返回后状态可能延迟生效（MIUI 尤其明显），短暂轮询
        startPoll()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    private fun startPoll() {
        pollRemaining = 6
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, 400)
    }

    private fun go(target: Int) {
        if (target !in pages.indices) return
        index = target
        render()
    }

    private fun finishGuide() {
        SetupEnvironment.setOnboardingDone(this)
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    // ---------------- 渲染 ----------------

    private fun render() {
        val page = pages[index]
        binding.tvStepCounter.text = getString(R.string.guide_counter, index + 1, pages.size)
        binding.progress.setProgressCompat(((index + 1) * 100) / pages.size, true)
        binding.btnBack.visibility = if (index == 0) View.INVISIBLE else View.VISIBLE
        binding.btnSkip.visibility = if (index == pages.lastIndex) View.INVISIBLE else View.VISIBLE
        binding.btnNext.setText(if (index == pages.lastIndex) R.string.guide_finish else R.string.guide_next)

        listOf(
            binding.tvStatus, binding.tvSecondaryStatus, binding.tvKeyTest,
            binding.btnAction, binding.btnSecondaryAction, binding.btnTertiaryAction,
            binding.tvTip, binding.appLaunchRow,
        ).forEach { it.visibility = View.GONE }

        when (page) {
            Page.WELCOME -> content("🛋️", R.string.guide_welcome_title, R.string.guide_welcome_body)
            Page.GAMEPAD -> {
                content("🎮", R.string.guide_gamepad_title, R.string.guide_gamepad_body)
                binding.tvKeyTest.visibility = View.VISIBLE
                binding.tvKeyTest.setText(R.string.key_test_hint)
                action(binding.btnAction, R.string.guide_open_bluetooth) {
                    startSettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
                tip(getString(R.string.guide_gamepad_tip))
            }
            Page.ACCESSIBILITY -> {
                content("🧩", R.string.guide_a11y_title, R.string.guide_a11y_body)
                action(binding.btnAction, R.string.btn_go_enable) {
                    SetupEnvironment.openAccessibilitySettings(this)
                }
                tip(getString(R.string.guide_a11y_tip))
            }
            Page.OVERLAY -> {
                content("🪟", R.string.guide_overlay_title, R.string.guide_overlay_body)
                action(binding.btnAction, R.string.btn_go_allow) {
                    SetupEnvironment.openOverlaySettings(this)
                }
            }
            Page.BACKGROUND -> {
                content("🔋", R.string.guide_bg_title, R.string.guide_bg_body)
                action(binding.btnAction, R.string.guide_allow_battery) {
                    SetupEnvironment.openBatteryWhitelist(this)
                }
                if (SetupEnvironment.needsNotificationPermission) {
                    action(binding.btnSecondaryAction, R.string.guide_allow_notification) {
                        SetupEnvironment.requestNotifications(this)
                    }
                }
                if (SetupEnvironment.isXiaomiFamily) {
                    action(binding.btnTertiaryAction, R.string.btn_open_app_settings) {
                        SetupEnvironment.openAppDetails(this)
                    }
                    tip(getString(R.string.guide_miui_tip))
                }
            }
            Page.START -> {
                content("🎉", R.string.guide_start_title, R.string.guide_start_body)
                buildLaunchButtons()
            }
        }
        refreshStatus()
    }

    private fun content(emoji: String, title: Int, body: Int) {
        binding.tvEmoji.text = emoji
        binding.tvTitle.setText(title)
        binding.tvBody.setText(body)
    }

    private fun action(button: Button, label: Int, onClick: () -> Unit) {
        button.visibility = View.VISIBLE
        button.setText(label)
        button.setOnClickListener {
            onClick()
            startPoll()
        }
    }

    private fun tip(text: String) {
        binding.tvTip.visibility = View.VISIBLE
        binding.tvTip.text = text
    }

    private fun startSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            SetupEnvironment.openAppDetails(this)
        }
    }

    private fun buildLaunchButtons() {
        val row = binding.appLaunchRow
        row.removeAllViews()
        val apps = SetupEnvironment.installedTargetApps(this)
        if (apps.isEmpty()) {
            tip(getString(R.string.check_apps_none))
            return
        }
        row.visibility = View.VISIBLE
        row.addView(TextView(this).apply {
            setText(R.string.guide_start_open_app)
            textSize = 13f
        })
        AppLaunchButtons.addTo(this, row, apps) { intent ->
            SetupEnvironment.setOnboardingDone(this)
            SetupEnvironment.launchTarget(this, intent)
            finish()
        }
    }

    /** 根据当前页刷新状态胶囊；不重建按钮，避免从设置页返回时闪动。 */
    private fun refreshStatus() {
        if (isFinishing || isDestroyed) return
        val state = SetupEnvironment.state(this)
        when (pages[index]) {
            Page.WELCOME -> Unit
            Page.GAMEPAD -> {
                val names = GamepadScanner.getConnectedGamepads().joinToString("、") { it.displayName }
                status(binding.tvStatus, state.gamepadConnected,
                    if (state.gamepadConnected) getString(R.string.guide_gamepad_ok, names)
                    else getString(R.string.guide_gamepad_todo))
            }
            Page.ACCESSIBILITY -> {
                status(binding.tvStatus, state.accessibilityEnabled,
                    getString(if (state.accessibilityEnabled) R.string.guide_a11y_ok else R.string.guide_a11y_todo))
                binding.btnAction.visibility = if (state.accessibilityEnabled) View.GONE else View.VISIBLE
            }
            Page.OVERLAY -> {
                val ok = state.overlayGranted == true
                status(binding.tvStatus, ok,
                    getString(if (ok) R.string.guide_overlay_ok else R.string.guide_overlay_todo))
                binding.btnAction.visibility = if (ok) View.GONE else View.VISIBLE
            }
            Page.BACKGROUND -> {
                status(binding.tvStatus, state.batteryUnrestricted,
                    getString(if (state.batteryUnrestricted) R.string.guide_battery_ok else R.string.guide_battery_todo))
                binding.btnAction.visibility = if (state.batteryUnrestricted) View.GONE else View.VISIBLE
                state.notificationGranted?.let { ok ->
                    status(binding.tvSecondaryStatus, ok,
                        getString(if (ok) R.string.guide_notification_ok else R.string.guide_notification_todo))
                    binding.btnSecondaryAction.visibility = if (ok) View.GONE else View.VISIBLE
                }
            }
            Page.START -> {
                if (!state.accessibilityEnabled) {
                    binding.tvStatus.visibility = View.VISIBLE
                    binding.tvStatus.text = getString(R.string.guide_start_need_a11y)
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warn))
                } else {
                    binding.tvStatus.visibility = View.GONE
                }
            }
        }
    }

    private fun status(view: TextView, ok: Boolean, label: String) {
        view.visibility = View.VISIBLE
        view.text = getString(if (ok) R.string.guide_status_ok else R.string.guide_status_todo, label)
        view.setTextColor(ContextCompat.getColor(this, if (ok) R.color.status_ok else R.color.status_warn))
    }

    // ---------------- 手柄按键测试（仅手柄页） ----------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (pages[index] == Page.GAMEPAD && event.action == KeyEvent.ACTION_DOWN) {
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
                val command = keyMappingRepository.getMappings()[keyCode]
                val name = KeyCodeNames.getName(keyCode)
                binding.tvKeyTest.text = if (command == null) {
                    getString(R.string.key_test_result, name)
                } else {
                    getString(R.string.key_test_result_command, name, " → ${command.displayName}")
                }
                binding.tvKeyTest.setTextColor(ContextCompat.getColor(this, R.color.primary))
                refreshStatus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val STATE_INDEX = "guide_index"
    }
}

/** 主界面与引导页共用的 App 图标网格：不超过 4 个排一行，更多时每行 3 个。 */
internal object AppLaunchButtons {
    fun addTo(
        context: Context,
        container: LinearLayout,
        apps: List<Pair<String, Intent>>,
        onLaunch: (Intent) -> Unit,
    ) {
        val columns = if (apps.size <= 4) 4 else 3
        apps.chunked(columns).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (slot in 0 until columns) {
                val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                val entry = chunk.getOrNull(slot)
                if (entry == null) {
                    // 占位保持列宽一致，最后一行不满时图标不会被拉开
                    row.addView(View(context), params)
                    continue
                }
                val (label, launchIntent) = entry
                val item = ItemAppLaunchBinding.inflate(LayoutInflater.from(context), row, false)
                item.tvAppName.text = label
                item.ivAppIcon.setImageDrawable(appIcon(context, launchIntent))
                item.root.setOnClickListener { onLaunch(launchIntent) }
                row.addView(item.root, params)
            }
            container.addView(row)
        }
    }

    private fun appIcon(context: Context, launchIntent: Intent): Drawable {
        val packageManager = context.packageManager
        return try {
            packageManager.getApplicationIcon(launchIntent.`package` ?: launchIntent.component!!.packageName)
        } catch (_: Exception) {
            // 列表生成后恰好被卸载等情况，用系统默认图标占位
            packageManager.defaultActivityIcon
        }
    }
}
