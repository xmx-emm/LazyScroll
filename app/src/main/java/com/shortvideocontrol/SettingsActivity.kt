package com.shortvideocontrol

import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService
import com.shortvideocontrol.accessibility.VideoApp
import com.shortvideocontrol.config.ConfigTransfer
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.databinding.ActivitySettingsBinding
import com.shortvideocontrol.databinding.DialogHudSettingsBinding
import com.shortvideocontrol.service.GamepadInputService
import com.shortvideocontrol.util.SetupEnvironment
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 设置：受控应用、屏幕显示、配置备份与诊断 */
class SettingsActivity : AppCompatActivity() {

    private companion object {
        const val MAX_CONFIG_IMPORT_BYTES = 512 * 1024
    }

    private lateinit var binding: ActivitySettingsBinding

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
        for ((label, pkg) in SetupEnvironment.targetApps) {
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
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        setupClickListeners()
        refreshToggleStates()
        setupAppToggles()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupClickListeners() {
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
                    isChecked = ControlPreferences.isAppControlEnabled(this@SettingsActivity, app)
                    setOnCheckedChangeListener { _, checked ->
                        ControlPreferences.setAppControlEnabled(this@SettingsActivity, app, checked)
                    }
                }
            )
        }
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
}
