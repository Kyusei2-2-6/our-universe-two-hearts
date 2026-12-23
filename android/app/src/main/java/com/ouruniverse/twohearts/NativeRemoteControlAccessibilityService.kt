package com.ouruniverse.twohearts

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Owner-enabled accessibility bridge for explicit remote-control commands.
 * No command is accepted unless the foreground agent has a live, encrypted pair,
 * the owner has enabled screen sharing, and the owner has opted in for this session.
 */
class NativeRemoteControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var activeService: NativeRemoteControlAccessibilityService? = null

        fun isAvailable(): Boolean = activeService != null

        fun tap(normalizedX: Float, normalizedY: Float): Boolean {
            val service = activeService ?: return false
            if (!normalizedX.isFinite() || !normalizedY.isFinite()) return false
            if (normalizedX !in 0f..1f || normalizedY !in 0f..1f) return false
            val metrics = service.resources.displayMetrics
            val x = normalizedX * (metrics.widthPixels - 1).coerceAtLeast(1)
            val y = normalizedY * (metrics.heightPixels - 1).coerceAtLeast(1)
            val path = Path().apply {
                moveTo(x, y)
                lineTo((x + 1f).coerceAtMost(metrics.widthPixels.toFloat()), y)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
                .build()
            return service.dispatchGesture(gesture, null, null)
        }

        fun swipe(
            startX: Float,
            startY: Float,
            endX: Float,
            endY: Float,
            durationMs: Long
        ): Boolean {
            val service = activeService ?: return false
            val points = listOf(startX, startY, endX, endY)
            if (points.any { !it.isFinite() || it !in 0f..1f }) return false
            val metrics = service.resources.displayMetrics
            val path = Path().apply {
                moveTo(startX * metrics.widthPixels, startY * metrics.heightPixels)
                lineTo(endX * metrics.widthPixels, endY * metrics.heightPixels)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(100L, 1200L)))
                .build()
            return service.dispatchGesture(gesture, null, null)
        }

        fun back(): Boolean =
            activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) == true

        fun home(): Boolean =
            activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) == true

        fun recents(): Boolean =
            activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) == true

        fun setFocusedText(text: String): Boolean {
            val service = activeService ?: return false
            if (text.length > 500) return false
            val target = service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: return false
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        }
    }
}
