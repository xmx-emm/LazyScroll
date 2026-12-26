package com.shortvideocontrol.config

import android.view.InputDevice
import com.shortvideocontrol.util.GamepadUtils

/**
 * 连接的手柄设备信息
 */
data class GamepadDevice(
    val id: Int,
    val descriptor: String,
    val name: String,
    val vendorId: Int,
    val productId: Int,
) {
    val brand: GamepadBrand
        get() = GamepadBrand.detect(vendorId, productId, name)

    val displayName: String
        get() {
            val brandName = brand.displayName
            val deviceName = name.ifEmpty { "手柄 #$id" }
            return if (brand == GamepadBrand.GENERIC) deviceName
            else "$brandName · $deviceName"
        }
}

fun InputDevice.toGamepadDevice(): GamepadDevice? {
    if (!GamepadUtils.isUsableGamepadDevice(id, isVirtual, sources)) return null
    return GamepadDevice(
        id = id,
        descriptor = descriptor,
        name = name ?: "",
        vendorId = vendorId,
        productId = productId
    )
}
