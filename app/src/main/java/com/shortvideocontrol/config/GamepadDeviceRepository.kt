package com.shortvideocontrol.config

import android.content.Context
import androidx.core.content.edit
import com.shortvideocontrol.util.GamepadUtils

/**
 * 活动手柄设备选择存储
 */
class GamepadDeviceRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Stable selection key; null means the legacy preference has not migrated yet. */
    private val activeSelectionKey: String?
        get() = prefs.getString(KEY_ACTIVE_SELECTION, null)

    val selectsAllDevices: Boolean
        get() = activeSelectionKey == GamepadDeviceSelection.ALL_DEVICES

    /** Convert the previous runtime-ID preference once a matching device is available. */
    fun migrateLegacySelection(connectedDevices: List<GamepadDevice>) {
        if (activeSelectionKey != null) return
        GamepadDeviceSelection.fromLegacyId(
            legacyDeviceId = prefs.getInt(KEY_ACTIVE_DEVICE, ALL_DEVICES_ID),
            connectedDevices = connectedDevices,
        )?.let(::persistSelection)
    }

    fun isSelected(device: GamepadDevice): Boolean =
        activeSelectionKey?.let { selection ->
            GamepadDeviceSelection.matches(selection, device.descriptor)
        } == true

    fun selectAllDevices() {
        persistSelection(GamepadDeviceSelection.ALL_DEVICES)
    }

    fun selectDevice(device: GamepadDevice) {
        val selection = requireNotNull(
            GamepadDeviceSelection.forDescriptor(device.descriptor)
        ) { "Controller descriptor must not be blank" }
        persistSelection(selection)
    }

    /** Apply the same physical-device and stable-selection rule to key and axis events. */
    fun acceptsInputFrom(
        eventDeviceId: Int,
        eventIsVirtual: Boolean,
        eventSources: Int,
        eventDescriptor: String?,
    ): Boolean {
        if (!GamepadUtils.isUsableGamepadDevice(eventDeviceId, eventIsVirtual, eventSources)) {
            return false
        }
        val selection = activeSelectionKey ?: migrateLegacyEvent(
            eventDeviceId,
            eventDescriptor,
        ) ?: return false
        return GamepadDeviceSelection.matches(selection, eventDescriptor)
    }

    private fun migrateLegacyEvent(
        eventDeviceId: Int,
        eventDescriptor: String?,
    ): String? {
        val legacyDeviceId = prefs.getInt(KEY_ACTIVE_DEVICE, ALL_DEVICES_ID)
        val selection = when {
            legacyDeviceId == ALL_DEVICES_ID -> GamepadDeviceSelection.ALL_DEVICES
            legacyDeviceId == eventDeviceId ->
                GamepadDeviceSelection.forDescriptor(eventDescriptor)
            else -> null
        }
        selection?.let(::persistSelection)
        return selection
    }

    private fun persistSelection(selection: String) {
        prefs.edit {
            putString(KEY_ACTIVE_SELECTION, selection)
            remove(KEY_ACTIVE_DEVICE)
        }
    }

    companion object {
        private const val PREFS_NAME = "gamepad_device"
        private const val KEY_ACTIVE_DEVICE = "active_device_id"
        private const val KEY_ACTIVE_SELECTION = "active_device_selection_v2"
        /** Legacy all-devices sentinel retained only for v1 preference migration. */
        const val ALL_DEVICES_ID = -1
        /** Fixed all-devices RadioButton ID, outside the range used by View.generateViewId(). */
        const val RADIO_ID_ALL_DEVICES = 0x7FFF0000
    }
}

/** Pure stable-selection and one-time migration rules shared with JVM tests. */
internal object GamepadDeviceSelection {
    const val ALL_DEVICES = "all"
    private const val DESCRIPTOR_PREFIX = "descriptor:"

    fun forDescriptor(descriptor: String?): String? =
        descriptor?.takeIf(String::isNotBlank)?.let { DESCRIPTOR_PREFIX + it }

    fun matches(selection: String, eventDescriptor: String?): Boolean =
        selection == ALL_DEVICES || selection == forDescriptor(eventDescriptor)

    fun fromLegacyId(
        legacyDeviceId: Int,
        connectedDevices: List<GamepadDevice>,
    ): String? = when (legacyDeviceId) {
        GamepadDeviceRepository.ALL_DEVICES_ID -> ALL_DEVICES
        else -> connectedDevices.firstOrNull { it.id == legacyDeviceId }
            ?.descriptor
            ?.let(::forDescriptor)
    }
}
