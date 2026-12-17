package com.wusper.dec.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume

class WusperAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Active polling is driven on-demand by DecisionAgentEngine
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    suspend fun captureScreen(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null
        }
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val hw = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace,
                            )
                            val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                            hw?.recycle()
                            screenshot.hardwareBuffer.close()
                            if (cont.isActive) cont.resume(sw)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    suspend fun performTap(x: Float, y: Float, durationMs: Long = 70L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchSingleGesture(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun performDoubleTap(x: Float, y: Float): Boolean {
        val first = performTap(x, y, 60L)
        delay(100L)
        val second = performTap(x, y, 60L)
        return first && second
    }

    suspend fun performLongPress(x: Float, y: Float): Boolean =
        performTap(x, y, 720L)

    suspend fun performSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 280L,
    ): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchSingleGesture(GestureDescription.Builder().addStroke(stroke).build())
    }

    /**
     * Smooth drag from (x1, y1) to (x2, y2) for sliders, sortable items, or swipe-to-delete rows.
     */
    suspend fun performDrag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 450L,
    ): Boolean = performSwipe(x1, y1, x2, y2, durationMs)

    /**
     * Two-finger pinch zoom gesture centered at (cx, cy).
     * zoomIn = true spreads fingers apart; zoomIn = false pinches fingers together.
     */
    suspend fun performPinchZoom(
        cx: Float,
        cy: Float,
        screenW: Int,
        screenH: Int,
        zoomIn: Boolean,
        durationMs: Long = 380L,
    ): Boolean {
        val minDim = minOf(screenW, screenH).toFloat()
        val innerOffset = (minDim * 0.06f).coerceAtLeast(36f)
        val outerOffset = (minDim * 0.24f).coerceAtLeast(140f)
        val startOffset = if (zoomIn) innerOffset else outerOffset
        val endOffset = if (zoomIn) outerOffset else innerOffset

        val maxX = (screenW - 20).toFloat().coerceAtLeast(1f)
        val maxY = (screenH - 20).toFloat().coerceAtLeast(1f)

        val p1 = Path().apply {
            moveTo((cx - startOffset).coerceIn(20f, maxX), (cy - startOffset * 0.5f).coerceIn(20f, maxY))
            lineTo((cx - endOffset).coerceIn(20f, maxX), (cy - endOffset * 0.5f).coerceIn(20f, maxY))
        }
        val p2 = Path().apply {
            moveTo((cx + startOffset).coerceIn(20f, maxX), (cy + startOffset * 0.5f).coerceIn(20f, maxY))
            lineTo((cx + endOffset).coerceIn(20f, maxX), (cy + endOffset * 0.5f).coerceIn(20f, maxY))
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0L, durationMs))
            .addStroke(GestureDescription.StrokeDescription(p2, 0L, durationMs))
            .build()
        return dispatchSingleGesture(gesture)
    }

    suspend fun performInputText(text: String): Boolean = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow ?: return@withContext false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root)
        if (target != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (ok) return@withContext true

            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("wusper_dec", text))
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            return@withContext target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        false
    }

    suspend fun performClearText(): Boolean = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow ?: return@withContext false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
            ?: return@withContext false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun performPasteText(): Boolean = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow ?: return@withContext false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
            ?: return@withContext false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    suspend fun performCopyFocusedText(): Boolean = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow ?: return@withContext false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
        if (focused != null) {
            if (focused.performAction(AccessibilityNodeInfo.ACTION_COPY)) {
                return@withContext true
            }
            val txt = focused.text?.toString().orEmpty()
            if (txt.isNotBlank()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("wusper_dec", txt))
                return@withContext true
            }
        }
        false
    }

    suspend fun performSubmitEnter(screenW: Int, screenH: Int): Boolean {
        val handled = withContext(Dispatchers.Main) {
            val root = rootInActiveWindow ?: return@withContext false
            val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
                ?: return@withContext false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } else {
                false
            }
        }
        if (handled) return true
        // Fallback: tap bottom-right IME Enter/Search key area
        return performTap(screenW * 0.92f, screenH * 0.93f)
    }

    suspend fun performFastScroll(screenW: Int, screenH: Int, toTop: Boolean): Boolean {
        val cx = screenW * 0.5f
        val y1 = if (toTop) screenH * 0.25f else screenH * 0.80f
        val y2 = if (toTop) screenH * 0.82f else screenH * 0.20f
        var ok = true
        repeat(3) {
            ok = performSwipe(cx, y1, cx, y2, durationMs = 180L) && ok
            delay(120L)
        }
        return ok
    }

    fun performGlobalBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performGlobalHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun performGlobalRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun performOpenNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun performOpenQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun performTakeScreenshot(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }

    fun collectUiSummary(maxItems: Int = 28): String {
        val root = rootInActiveWindow ?: return ""
        val items = ArrayList<String>(maxItems)
        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || items.size >= maxItems) return
            val label = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
            if (label.isNotBlank() && (node.isClickable || node.isEditable || label.length <= 40)) {
                val role = when {
                    node.isEditable -> "[input]"
                    node.isClickable -> "[btn]"
                    else -> "[txt]"
                }
                items.add("$role ${label.take(36)}")
            }
            for (i in 0 until node.childCount) {
                if (items.size >= maxItems) break
                traverse(node.getChild(i))
            }
        }
        traverse(root)
        val pkg = root.packageName?.toString().orEmpty()
        return buildString {
            if (pkg.isNotBlank()) append("ForegroundApp: $pkg\n")
            if (items.isNotEmpty()) append("VisibleUI: ").append(items.joinToString(" | "))
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchSingleGesture(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null,
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }

    companion object {
        @Volatile
        var instance: WusperAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            if (instance != null) return true
            val expected = "${context.packageName}/${WusperAccessibilityService::class.java.name}"
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
