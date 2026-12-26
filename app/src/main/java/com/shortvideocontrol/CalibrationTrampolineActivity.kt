package com.shortvideocontrol

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.shortvideocontrol.accessibility.ShortVideoAccessibilityService

/**
 * 位置校准跳板
 * 从通知栏点击「位置校准」时启动：自动收起通知栏，然后在当前页面上打开校准叠加层
 */
class CalibrationTrampolineActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = ShortVideoAccessibilityService.instance
        if (service == null) {
            Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_SHORT).show()
        } else {
            // 等通知栏收起、回到目标 App 后再识别页面并打开编辑器
            service.handler.postDelayed({ service.showPositionEditor() }, 450L)
        }
        finish()
    }
}
