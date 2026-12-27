package com.shortvideocontrol.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.shortvideocontrol.MainActivity
import com.shortvideocontrol.R
import com.shortvideocontrol.util.AccessibilityServiceStatus
import java.lang.ref.WeakReference

class GamepadTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        listening = WeakReference(this)
        updateTile()
    }

    override fun onStopListening() {
        if (listening?.get() === this) listening = null
        super.onStopListening()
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
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) "正在控制" else "点击开启"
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
        /** 请系统弹窗把开关加进控制中心；[onResult] 为 null 表示系统没能处理，需要手动添加 */
        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        fun requestAdd(context: Context, onResult: (added: Boolean?) -> Unit) {
            try {
                context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(context, GamepadTileService::class.java),
                    context.getString(R.string.app_name),
                    Icon.createWithResource(context, R.drawable.ic_tile),
                    context.mainExecutor,
                ) { result ->
                    onResult(
                        when (result) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> true
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> false
                            else -> null
                        }
                    )
                }
            } catch (_: Exception) {
                onResult(null)
            }
        }

        /** 控制中心正展开时的磁贴；此时 requestListeningState 不会再次回调，要直接更新 */
        private var listening: WeakReference<GamepadTileService>? = null

        fun requestStateRefresh(context: Context) {
            listening?.get()?.let {
                it.updateTile()
                return
            }
            requestListeningState(
                context,
                ComponentName(context, GamepadTileService::class.java),
            )
        }
    }
}
