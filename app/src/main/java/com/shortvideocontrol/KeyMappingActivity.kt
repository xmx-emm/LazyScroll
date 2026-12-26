package com.shortvideocontrol

import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.CustomControlPointRepository
import com.shortvideocontrol.config.GamepadBrand
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.databinding.ActivityKeyMappingBinding
import com.shortvideocontrol.util.GamepadScanner
import com.shortvideocontrol.util.GamepadUtils

/**
 * 键位自定义设置
 * 点击某项后按下手柄按键即可绑定；直接按手柄按键可查看当前对应的功能（高亮显示）
 */
class KeyMappingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityKeyMappingBinding
    private lateinit var repository: KeyMappingRepository
    private lateinit var customPointRepository: CustomControlPointRepository
    private var assigningCommand: GamepadCommand? = null
    private var adapter: KeyMappingAdapter? = null

    /** 被自定义控制点绑定的按键 → 控制点名称（在列表中提示覆盖） */
    private var customOverrides: Map<Int, List<String>> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityKeyMappingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.key_mapping)

        repository = KeyMappingRepository(this)
        customPointRepository = CustomControlPointRepository(this)
        adapter = KeyMappingAdapter(
            repository = repository,
            onItemClick = { command -> startAssigning(command) },
            customOverrides = { customOverrides },
        )

        binding.recyclerMappings.layoutManager = LinearLayoutManager(this)
        binding.recyclerMappings.adapter = adapter

        binding.btnResetDefault.setOnClickListener {
            repository.resetToDefault()
            adapter?.refresh()
            Toast.makeText(this, getString(R.string.reset_default_done), Toast.LENGTH_SHORT).show()
        }
        binding.btnPresets.setOnClickListener { showPresetDialog() }
    }

    /** 预设方案：Xbox/PS/通用为标准布局，Switch 交换 A/B、X/Y；按当前连接手柄预选 */
    private fun showPresetDialog() {
        val labels = arrayOf(
            getString(R.string.preset_xbox),
            getString(R.string.preset_ps),
            getString(R.string.preset_switch),
            getString(R.string.preset_generic),
        )
        val detected = GamepadScanner.getConnectedGamepads().firstOrNull()?.brand
        var selected = when (detected) {
            GamepadBrand.NINTENDO -> 2
            GamepadBrand.PLAYSTATION -> 1
            GamepadBrand.XBOX -> 0
            null -> 0
            else -> 3
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.presets_title)
            .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
            .setPositiveButton(R.string.action_apply) { _, _ ->
                val defaults = repository.getDefaultMappings()
                repository.saveMappings(
                    if (selected == 2) GamepadBrand.applySwitchLayout(defaults) else defaults
                )
                adapter?.refresh()
                Toast.makeText(
                    this,
                    getString(R.string.preset_applied, labels[selected]),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun refreshCustomOverrides() {
        customOverrides = customPointRepository.getAll()
            .mapNotNull { point -> point.boundKeyCode?.let { it to point.name } }
            .groupBy({ it.first }, { it.second })
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun startAssigning(command: GamepadCommand) {
        assigningCommand = command
        adapter?.setAssigningCommand(command)
        window.decorView.requestFocus()
        Toast.makeText(this, getString(R.string.tap_to_assign), Toast.LENGTH_SHORT).show()
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event?.action == KeyEvent.ACTION_DOWN) {
            if (assigningCommand != null) {
                if (handleKeyAssign(event.keyCode, event)) return true
            } else if (highlightMappedCommand(event.keyCode, event)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun highlightMappedCommand(keyCode: Int, event: KeyEvent): Boolean {
        val device = event.device ?: return false
        if (!GamepadUtils.isUsableGamepadKey(
                keyCode = keyCode,
                deviceId = event.deviceId,
                isVirtual = device.isVirtual,
                sources = device.sources,
            )
        ) return false
        val command = repository.getMappings()[keyCode] ?: return false
        adapter?.setHighlightedCommand(command)
        return true
    }

    override fun onResume() {
        super.onResume()
        refreshCustomOverrides()
        adapter?.refresh()
        window.decorView.requestFocus()
    }

    private fun handleKeyAssign(keyCode: Int, event: KeyEvent): Boolean {
        val command = assigningCommand ?: return false
        val device = event.device ?: return false
        if (!GamepadUtils.isUsableGamepadKey(
                keyCode = keyCode,
                deviceId = event.deviceId,
                isVirtual = device.isVirtual,
                sources = device.sources,
            )
        ) return false

        repository.setMapping(keyCode, command)
        assigningCommand = null
        adapter?.setAssigningCommand(null)
        adapter?.refresh()
        Toast.makeText(this, getString(R.string.key_assigned, KeyCodeNames.getName(keyCode)), Toast.LENGTH_SHORT).show()
        return true
    }
}
