package com.shortvideocontrol.util

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * 真实屏幕尺寸（含状态栏/导航栏/刘海区域）
 * dispatchGesture 与无障碍节点 bounds 均使用整屏坐标系，
 * 因此比例坐标必须基于真实尺寸计算，否则在带挖孔/手势导航的设备上会偏移
 */
object ScreenMetrics {

    fun realBounds(context: Context): Rect {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            Rect(wm.maximumWindowMetrics.bounds)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
    }
}
