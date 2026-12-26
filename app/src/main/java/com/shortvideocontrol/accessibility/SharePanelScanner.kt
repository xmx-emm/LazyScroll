package com.shortvideocontrol.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.shortvideocontrol.accessibility.NodeUtils.NodeSnapshot
import java.util.Locale

/**
 * Detects the share sheet without relying on a particular app's resource ids.
 * A rail button only contains the word "share"; a real sheet also exposes
 * several share targets (or a target plus a dismiss action) in one window.
 */
object SharePanelScanner {

    data class PanelInfo(
        val bounds: Rect,
        val title: NodeSnapshot?,
        val close: NodeSnapshot?,
        val targetCount: Int,
    )

    private val targetKeywords = listOf(
        "微信", "朋友圈", "qq", "微博", "复制链接", "保存本地",
        "抖音好友", "蓝牙", "附近分享", "附近的设备", "短信", "邮件",
        "whatsapp", "messenger", "facebook", "telegram", "gmail", "line",
        "copy link", "share via", "nearby share",
    )
    private val dismissLabels = setOf(
        "取消", "关闭", "取消按钮", "关闭按钮", "取消分享", "关闭分享面板",
        "close", "closebutton", "cancel", "cancelbutton",
    )
    private val asciiTargetPatterns = targetKeywords
        .filter { keyword -> keyword.all { it.code < 128 } }
        .associateWith { keyword ->
            val phrase = keyword.trim()
                .split(Regex("\\s+"))
                .joinToString("\\s*") { Regex.escape(it.lowercase(Locale.ROOT)) }
            Regex("(?<![a-z0-9])$phrase(?![a-z0-9])")
        }

    /** Returns a share sheet only when multiple independent signals agree. */
    fun detect(root: AccessibilityNodeInfo, screen: Rect): PanelInfo? {
        if (screen.isEmpty && root.childCount == 0) return null

        var title: NodeSnapshot? = null
        var close: NodeSnapshot? = null
        var resolverGrid: NodeSnapshot? = null
        val targetNodes = LinkedHashSet<AccessibilityNodeInfo>()
        val targetKinds = linkedSetOf<String>()
        val signalNodes = mutableListOf<NodeSnapshot>()

        NodeUtils.walk(root) { snap ->
            if (snap.depth > 16) return@walk false
            // Accessibility trees can retain off-screen/covered nodes while a
            // resolver is animating. They must not contribute share signals.
            if (!isVisibleInWindow(snap, screen)) return@walk true
            if (resolverGrid == null && isResolverGrid(snap.viewId)) {
                resolverGrid = snap
                signalNodes += snap
            }
            val rawLabel = snap.label
            val label = normalize(rawLabel)
            if (label.isEmpty()) return@walk true

            if (title == null && isShareTitle(rawLabel)) {
                title = snap
                signalNodes += snap
            }
            val matchingTargets = matchingTargetKeywords(rawLabel)
            if (matchingTargets.isNotEmpty()) {
                findClickableAnchor(snap.node)?.let { anchor ->
                    if (targetNodes.add(anchor)) {
                        // Count one share target per clickable item even when
                        // its label contains several known keywords.
                        targetKinds += matchingTargets.map(::normalize)
                        signalNodes += snap
                    }
                }
            }
            if (close == null && isDismissLabel(rawLabel) &&
                NodeUtils.hasClickableSelfOrAncestor(snap.node)
            ) {
                close = snap
                signalNodes += snap
            }
            true
        }

        val structuralTargetCount = resolverGrid?.let { countClickableDescendants(it.node) } ?: 0
        // Repeated card actions must not manufacture a share sheet. A Bilibili
        // feed, for example, exposes several independent buttons with the same
        // label. Resolver grids keep their structural count because their app
        // names are not predictable enough for the keyword list.
        val keywordTargetCount = effectiveKeywordTargetCount(targetNodes.size, targetKinds)
        val targetCount = maxOf(keywordTargetCount, structuralTargetCount)
        // A regular in-page Share action is clickable. Only a static title is
        // strong evidence that the whole window is a share sheet.
        val hasTitle = title?.let { !NodeUtils.hasClickableSelfOrAncestor(it.node) } == true
        val hasDismiss = close != null
        val enoughSignals = hasEnoughSignals(targetCount, hasTitle, hasDismiss) ||
                hasEnoughResolverSignals(structuralTargetCount, hasTitle, hasDismiss)
        if (!enoughSignals) return null

        // A normal vertical rail can expose a share label and one unrelated
        // keyword elsewhere. Reject a cluster that lives entirely in the rail.
        if (!screen.isEmpty && signalNodes.isNotEmpty()) {
            val railLeft = screen.left + (screen.width() * 0.68f).toInt()
            val allInRail = signalNodes.all { it.bounds.centerX() >= railLeft }
            if (allInRail) return null
        }

        val top = signalNodes.minOfOrNull { it.bounds.top } ?: return null
        val bounds = if (!screen.isEmpty) {
            Rect(screen.left, (top - 12).coerceAtLeast(screen.top), screen.right, screen.bottom)
        } else {
            val union = Rect(signalNodes.first().bounds)
            signalNodes.drop(1).forEach { union.union(it.bounds) }
            union.inset(-16, -16)
            union
        }
        return PanelInfo(bounds, title, close ?: findCloseButton(root, bounds), targetCount)
    }

    fun findCloseButton(root: AccessibilityNodeInfo, panel: Rect): NodeSnapshot? =
        NodeUtils.findFirst(root) { snap ->
            if (!isVisibleInWindow(snap, panel) || !Rect.intersects(panel, snap.bounds)) {
                return@findFirst false
            }
            isDismissLabel(snap.label) && NodeUtils.hasClickableSelfOrAncestor(snap.node)
        }

    private fun isVisibleInWindow(snap: NodeSnapshot, window: Rect): Boolean {
        if (snap.bounds.isEmpty || !snap.node.isVisibleToUser) return false
        return window.isEmpty || Rect.intersects(window, snap.bounds)
    }

    /** Kept small and pure so detector regressions can be unit-tested. */
    internal fun isShareTitle(label: String): Boolean {
        val value = normalize(label)
        return value == "分享" || value.startsWith("分享到") ||
                value.startsWith("分享至") || value.startsWith("分享给") ||
                value == "share" || ENGLISH_SHARE_TITLE.containsMatchIn(
                    label.trim().lowercase(Locale.ROOT)
                )
    }

    internal fun normalize(label: String): String =
        label.trim().replace(Regex("\\s+"), "").lowercase(Locale.ROOT)

    /** Returns the known share-target tokens present in a label. */
    internal fun matchingTargetKeywords(label: String): List<String> {
        val value = normalize(label)
        val lowerLabel = label.trim().lowercase(Locale.ROOT)
        val matches = targetKeywords.filter { keyword ->
            asciiTargetPatterns[keyword]?.containsMatchIn(lowerLabel)
                ?: value.contains(normalize(keyword))
        }
        // Prefer the longest token when a label contains nested hints such as
        // "复制链接" + "复制" or "保存本地" + "保存". One target must not
        // satisfy the multi-target threshold by itself.
        return matches.filter { candidate ->
            val normalizedCandidate = normalize(candidate)
            matches.none { other ->
                other != candidate && normalize(other).contains(normalizedCandidate)
            }
        }
    }

    private fun findClickableAnchor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 5) {
            if (current.isClickable) return current
            current = current.parent
            hops++
        }
        return null
    }

    private fun isResolverGrid(viewId: String): Boolean {
        val id = viewId.lowercase(Locale.ROOT)
        return id == "resolver_grid" || id == "resolver_list" ||
                id == "chooser_grid" || id.endsWith("_resolver_grid")
    }

    private fun countClickableDescendants(grid: AccessibilityNodeInfo): Int {
        val anchors = LinkedHashSet<AccessibilityNodeInfo>()
        NodeUtils.walk(grid) { snap ->
            if (snap.depth > 0) {
                findClickableAnchor(snap.node)?.let { anchor ->
                    if (anchor != grid) anchors += anchor
                }
            }
            true
        }
        return anchors.size
    }

    internal fun isDismissLabel(label: String): Boolean = normalize(label) in dismissLabels

    internal fun hasEnoughSignals(
        targetCount: Int,
        hasStaticTitle: Boolean,
        hasDismiss: Boolean,
    ): Boolean = targetCount >= 3 ||
            (targetCount >= 2 && (hasStaticTitle || hasDismiss)) ||
            (targetCount >= 1 && hasStaticTitle && hasDismiss)

    internal fun hasEnoughResolverSignals(
        structuralTargetCount: Int,
        hasTitle: Boolean,
        hasDismiss: Boolean,
    ): Boolean = structuralTargetCount >= 2 && (hasTitle || hasDismiss)

    internal fun effectiveKeywordTargetCount(
        clickableAnchorCount: Int,
        targetKinds: Collection<String>,
    ): Int = minOf(clickableAnchorCount, targetKinds.toSet().size)

    private val ENGLISH_SHARE_TITLE = Regex("^share\\s*(?:to|via)(?![a-z0-9])")
}
