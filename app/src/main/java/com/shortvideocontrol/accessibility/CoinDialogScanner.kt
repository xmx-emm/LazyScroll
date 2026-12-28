package com.shortvideocontrol.accessibility

import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot

/** B站投币窗口：1 枚 / 2 枚两个选项加一个确认按钮，新旧两种样式控件名不同 */
object CoinDialogScanner {

    data class Dialog(val one: NodeSnapshot, val two: NodeSnapshot?, val pay: NodeSnapshot)

    private val oneIds = listOf("layout_one", "pay_22")
    private val twoIds = listOf("layout_two", "pay_33")
    private val payIds = listOf("pay_coins", "pay")

    fun detect(root: AccessibilityNodeInfo): Dialog? {
        val found = mutableMapOf<String, NodeSnapshot>()
        NodeUtils.walk(root) { snap ->
            if (snap.viewId in allIds && !snap.bounds.isEmpty && snap.node.isVisibleToUser) {
                found.putIfAbsent(snap.viewId, snap)
            }
            true
        }
        val one = oneIds.firstNotNullOfOrNull(found::get) ?: return null
        val pay = payIds.firstNotNullOfOrNull(found::get) ?: return null
        return Dialog(one, twoIds.firstNotNullOfOrNull(found::get), pay)
    }

    private val allIds = (oneIds + twoIds + payIds).toSet()
}
