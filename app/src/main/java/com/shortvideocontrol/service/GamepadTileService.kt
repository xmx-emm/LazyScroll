package com.shortvideocontrol.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.shortvideocontrol.MainActivity
import com.shortvideocontrol.util.AccessibilityServiceStatus

class GamepadTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (GamepadInputService.isRunning) {
            startService(Intent(this, GamepadInputService::class.java).apply {
                action = GamepadInputService.ACTION_STOP
            })
        } else {
            if (!AccessibilityServiceStatus.isEnabled(this)) {
                openSetupScreen()
                updateTile()
                return
            }
            val intent = Intent(this, GamepadInputService::class.java).apply {
                action = GamepadInputService.ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val running = GamepadInputService.isRunning
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (running) "手柄控制中" else "手柄控制"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) "点击关闭" else "点击开启"
        }
        tile.updateTile()
    }

    /** 无障碍未开启时磁贴无法启动服务：收起面板并跳转设置页，而不是静默失败 */
    @SuppressLint("StartActivityAndCollapseDeprecated") // 废弃重载仅在 API<34 分支执行
    private fun openSetupScreen() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this, 3, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        fun requestStateRefresh(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, GamepadTileService::class.java),
            )
        }
    }
}
