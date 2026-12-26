package com.shortvideocontrol

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.shortvideocontrol.accessibility.PageLayout
import com.shortvideocontrol.config.CustomControlPoint
import com.shortvideocontrol.config.CustomControlPointRepository
import com.shortvideocontrol.config.CustomControlPointSelector
import com.shortvideocontrol.config.GestureType
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.config.NormalizedCoordinates
import com.shortvideocontrol.databinding.ActivityCustomControlBinding
import com.shortvideocontrol.util.GamepadUtils

class CustomControlActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCustomControlBinding
    private lateinit var repository: CustomControlPointRepository
    private lateinit var adapter: CustomControlAdapter
    private val keyMappingRepository by lazy { KeyMappingRepository(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCustomControlBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        repository = CustomControlPointRepository(this)
        adapter = CustomControlAdapter(onDelete = { point ->
            repository.delete(point.id)
            refreshList()
            Toast.makeText(
                this,
                getString(R.string.custom_control_deleted, point.name),
                Toast.LENGTH_SHORT,
            ).show()
        })

        binding.recyclerPoints.layoutManager = LinearLayoutManager(this)
        binding.recyclerPoints.adapter = adapter

        binding.btnAddPoint.setOnClickListener { showAddDialog() }
        binding.btnEditPositions.setOnClickListener {
            Toast.makeText(
                this,
                R.string.custom_control_edit_positions_hint,
                Toast.LENGTH_LONG,
            ).show()
        }

        refreshList()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun refreshList() {
        val all = repository.getAll()
        adapter.submitList(all)
        binding.tvEmpty.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerPoints.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
    }

    private var pendingKeyCode: Int? = null

    private fun showAddDialog() {
        pendingKeyCode = null
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_control_point, null)

        val etName = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etName)
        val etApp = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etAppPackage)
        val spinnerGesture = dialogView.findViewById<Spinner>(R.id.spinnerGesture)
        val spinnerPage = dialogView.findViewById<Spinner>(R.id.spinnerPage)
        val etX = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etX)
        val etY = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etY)
        val tvBoundKey = dialogView.findViewById<android.widget.TextView>(R.id.tvBoundKey)

        val gestureTypes = GestureType.entries
        spinnerGesture.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            gestureTypes.map { it.displayName }
        )

        val pageTypes = PageLayout.entries
        spinnerPage.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            pageTypes.map { it.displayName }
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.custom_control_add_title)
            .setView(dialogView)
            .setPositiveButton(R.string.action_save, null)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = etName.text?.toString()?.trim() ?: ""
                if (name.isEmpty()) {
                    etName.error = getString(R.string.custom_control_name_required)
                    etName.requestFocus()
                    return@setOnClickListener
                }
                etName.error = null
                val boundKeyCode = pendingKeyCode
                if (boundKeyCode == null) {
                    tvBoundKey.error = getString(R.string.custom_control_key_required)
                    tvBoundKey.requestFocus()
                    return@setOnClickListener
                }
                tvBoundKey.error = null
                val appPkg = CustomControlPointSelector.normalizeAppPackage(
                    etApp.text?.toString().orEmpty()
                )
                val gesture = gestureTypes[spinnerGesture.selectedItemPosition]
                val page = pageTypes[spinnerPage.selectedItemPosition]
                val xPct = etX.text?.toString()?.toFloatOrNull()
                if (xPct == null || !xPct.isFinite() || xPct !in 0f..100f) {
                    etX.error = getString(
                        R.string.custom_control_percentage_invalid,
                        getString(R.string.custom_control_axis_x),
                    )
                    etX.requestFocus()
                    return@setOnClickListener
                }
                etX.error = null
                val yPct = etY.text?.toString()?.toFloatOrNull()
                if (yPct == null || !yPct.isFinite() || yPct !in 0f..100f) {
                    etY.error = getString(
                        R.string.custom_control_percentage_invalid,
                        getString(R.string.custom_control_axis_y),
                    )
                    etY.requestFocus()
                    return@setOnClickListener
                }
                etY.error = null
                val coordinates = NormalizedCoordinates.fromPercentages(xPct, yPct)
                    ?: return@setOnClickListener

                val point = CustomControlPoint(
                    id = repository.generateId(),
                    name = name,
                    appPackage = appPkg,
                    pageLayout = page,
                    gestureType = gesture,
                    xRatio = coordinates.xRatio,
                    yRatio = coordinates.yRatio,
                    boundKeyCode = boundKeyCode,
                )
                repository.save(point)
                refreshList()
                Toast.makeText(
                    this,
                    getString(R.string.custom_control_added, name),
                    Toast.LENGTH_SHORT,
                ).show()
                dialog.dismiss()
            }
        }

        dialog.setOnKeyListener { _, keyCode, event ->
            val device = event.device
            if (event.action == KeyEvent.ACTION_DOWN &&
                device != null &&
                GamepadUtils.isUsableGamepadKey(
                    keyCode = keyCode,
                    deviceId = event.deviceId,
                    isVirtual = device.isVirtual,
                    sources = device.sources,
                )
            ) {
                pendingKeyCode = keyCode
                tvBoundKey.error = null
                val keyName = KeyCodeNames.getName(keyCode)
                // 已映射默认功能的按键：提示自定义点将优先生效
                val mapped = keyMappingRepository.getMappings()[keyCode]
                tvBoundKey.text = if (mapped == null) {
                    getString(R.string.bound_key_format, keyName)
                } else {
                    getString(R.string.bound_key_format, keyName) +
                            getString(R.string.custom_control_overrides_mapping, mapped.displayName)
                }
                true
            } else false
        }

        dialog.show()
    }
}
