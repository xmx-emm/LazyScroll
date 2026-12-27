package com.shortvideocontrol

import android.content.Intent
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.RadioButton
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.ControlPreferences
import com.shortvideocontrol.config.GamepadDevice
import com.shortvideocontrol.config.GamepadDeviceRepository
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.databinding.ActivityGamepadBinding
import com.shortvideocontrol.input.AxisInputInterpreter
import com.shortvideocontrol.util.GamepadScanner
import com.shortvideocontrol.util.GamepadUtils

/** 手柄与键位：选择手柄、按键测试、当前键位与手柄相关开关 */
class GamepadActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGamepadBinding
    private lateinit var deviceRepository: GamepadDeviceRepository
    private lateinit var keyMappingRepository: KeyMappingRepository
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshGamepadList()
        override fun onInputDeviceChanged(deviceId: Int) = refreshGamepadList()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshGamepadList()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGamepadBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        deviceRepository = GamepadDeviceRepository(this)
        keyMappingRepository = KeyMappingRepository(this)

        binding.btnKeyMapping.setOnClickListener {
            startActivity(Intent(this, KeyMappingActivity::class.java))
        }
        binding.btnCustomControl.setOnClickListener {
            startActivity(Intent(this, CustomControlActivity::class.java))
        }
        binding.switchJoyconSideways.isChecked = ControlPreferences.isJoyconSidewaysEnabled(this)
        binding.switchComboPause.isChecked = ControlPreferences.isComboPauseEnabled(this)
        binding.switchJoyconSideways.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setJoyconSidewaysEnabled(this, checked)
        }
        binding.switchComboPause.setOnCheckedChangeListener { _, checked ->
            ControlPreferences.setComboPauseEnabled(this, checked)
        }
    }

    override fun onStart() {
        super.onStart()
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputDeviceListener, null)
    }

    override fun onResume() {
        super.onResume()
        refreshGamepadList()
        updateKeymapSummary()
    }

    override fun onStop() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputDeviceListener)
        super.onStop()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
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
                if (binding.tvNoGamepad.isVisible) refreshGamepadList()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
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
