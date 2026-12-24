// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.a11y

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import gg.neighbor.musedive.core.command.ScreenItem
import gg.neighbor.musedive.core.command.ScreenItems
import gg.neighbor.musedive.core.command.ScreenSnapshot

/**
 * Reads the visible windows' accessibility trees into screen texts with their boxes in dp.
 * Password fields are never read; texts under a window that covers them (a dialog, the notification shade) are
 * left out, as they are not visible.
 */
class ScreenTreeReader(private val service: AccessibilityService, private val display: DisplayInfo) {
    fun read(): ScreenSnapshot {
        val size = display.sizeDp()
        val raw = mutableListOf<ScreenItem>()
        val covering = mutableListOf<Rect>()
        val packages = mutableSetOf<String>()
        var keyboard = false
        // Topmost first, so each window knows what lies above it.
        for (window in service.windows.sortedByDescending { it.layer }) {
            when (window.type) {
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> {
                    // Its keys are not read, but what lies under them is hidden all the same.
                    keyboard = true
                    covering += Rect().also(window::getBoundsInScreen)
                    continue
                }
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> continue
            }
            val bounds = Rect().also(window::getBoundsInScreen)
            val root = window.root ?: continue
            val app = root.packageName?.toString()?.also(packages::add)
            val budget = intArrayOf(MAX_NODES)
            collect(root, Scope(bounds, covering.toList(), app), raw, budget, clickableDepthLeft = 0)
            covering += bounds
        }
        val active = service.rootInActiveWindow?.packageName?.toString()
        return ScreenSnapshot(size.x, size.y, ScreenItems.arrange(raw, size.x, size.y), active, keyboard, packages)
    }

    /** The window being read: its bounds, the windows above it and its app. */
    private class Scope(val window: Rect, val above: List<Rect>, val app: String?)

    private fun collect(
        node: AccessibilityNodeInfo,
        scope: Scope,
        out: MutableList<ScreenItem>,
        budget: IntArray,
        clickableDepthLeft: Int,
    ) {
        if (budget[0]-- <= 0) return
        val visible = node.isVisibleToUser
        val nodeClickable = visible && node.isClickable
        var nextClickableDepth = (clickableDepthLeft - 1).coerceAtLeast(0)
        if (visible) {
            item(node, scope, nodeClickable || clickableDepthLeft > 0)?.let(out::add)
            // Compute non-fullscreen clickable inheritance top-down to avoid repeated node.parent Binder IPC calls.
            if (nodeClickable && nextClickableDepth == 0) {
                val winArea = scope.window.width().toLong() * scope.window.height().toLong()
                val r = Rect().also(node::getBoundsInScreen)
                val area = r.width().toLong() * r.height().toLong()
                if (winArea <= 0L || area < (winArea * 0.85).toLong()) {
                    nextClickableDepth = MAX_CLICKABLE_ANCESTOR_DEPTH
                }
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, scope, out, budget, nextClickableDepth)
        }
    }

    private fun item(node: AccessibilityNodeInfo, scope: Scope, effectiveClickable: Boolean): ScreenItem? {
        val window = scope.window
        val above = scope.above
        val password = node.isPassword
        val showingHint = node.isShowingHintText
        val own = if (password) "" else node.text?.toString()?.takeIf { !showingHint }.orEmpty()
        val hintText = if (password) "" else node.hintText?.toString().orEmpty()
        val contentDesc = if (password) "" else node.contentDescription?.toString().orEmpty()
        val rawFallbackText = if (password) "" else node.text?.toString().orEmpty()
        val (text, hint) = when {
            password -> ScreenItems.PASSWORD_TEXT to false
            own.isNotBlank() -> own to false
            showingHint || hintText.isNotBlank() -> (hintText.ifBlank { rawFallbackText }) to true
            contentDesc.isNotBlank() -> contentDesc to false
            node.isEditable -> "[text field]" to true
            else -> "" to false
        }
        if (text.isBlank()) return null
        val aliases = if (password) {
            emptyList()
        } else {
            listOf(own, hintText, contentDesc)
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != text.trim() }
                .distinct()
        }
        val box = Rect().also(node::getBoundsInScreen)
        if (!box.intersect(window)) return null
        if (above.any { it.contains(box.centerX(), box.centerY()) }) return null
        val d = display.density().toDouble()
        return ScreenItem(
            text = text,
            left = box.left / d,
            top = box.top / d,
            right = box.right / d,
            bottom = box.bottom / d,
            editable = node.isEditable,
            focused = node.isFocused,
            checked = isChecked(node),
            selected = node.isSelected,
            hint = hint,
            password = password,
            clickable = effectiveClickable,
            scrollable = node.isScrollable,
            ref = node,
            app = scope.app,
            aliases = aliases,
        )
    }

    private fun isChecked(node: AccessibilityNodeInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 36) node.checked == AccessibilityNodeInfo.CHECKED_STATE_TRUE
        else @Suppress("DEPRECATION") node.isChecked

    private companion object {
        /** Bounds the walk of a pathological tree (a huge list); real screens have a few hundred nodes. */
        const val MAX_NODES = 4_000
        const val MAX_CLICKABLE_ANCESTOR_DEPTH = 5
    }
}
