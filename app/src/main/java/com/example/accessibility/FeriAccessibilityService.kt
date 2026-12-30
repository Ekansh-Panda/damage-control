package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.core.HandResult
import com.example.core.HandsDriver
import com.example.core.MAX_SNAPSHOT_NODES
import com.example.core.NodeBounds
import com.example.core.ScreenSnapshot
import com.example.core.UiNode
import java.util.ArrayDeque
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

class FeriAccessibilityService : AccessibilityService() {

    private val _lastPackageName = MutableStateFlow("")
    val lastPackageName: StateFlow<String> = _lastPackageName.asStateFlow()

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
        _isConnected.value = true
        rootInActiveWindow?.packageName?.toString()?.let { _lastPackageName.value = it }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            -> {
                val pkg = event.packageName?.toString()
                if (!pkg.isNullOrBlank()) {
                    _lastPackageName.value = pkg
                }
            }
        }
    }

    override fun onInterrupt() {
        // No continuous feedback active in WP-01.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _isConnected.value = false
        if (_instance.value === this) {
            _instance.value = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        if (_instance.value === this) {
            _instance.value = null
        }
        super.onDestroy()
    }

    fun captureSnapshot(): ScreenSnapshot {
        val root = rootInActiveWindow
            ?: return ScreenSnapshot.empty(packageName = _lastPackageName.value)
        return captureRootSnapshot(root, fallbackPkg = _lastPackageName.value)
    }

    /**
     * Multi-display snapshot capture for P4 Virtual Display (Android 11+ windowsOnAllDisplays).
     * Falls back cleanly to the default active window on older APIs or when displayId == 0.
     */
    fun captureSnapshotForDisplay(displayId: Int): ScreenSnapshot {
        if (displayId == android.view.Display.DEFAULT_DISPLAY ||
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R
        ) {
            return captureSnapshot()
        }
        return runCatching {
            val allDisplays = windowsOnAllDisplays
            val displayWindows = allDisplays.get(displayId) ?: return@runCatching ScreenSnapshot.empty()
            val targetRoot = displayWindows
                .sortedByDescending { it.layer }
                .firstNotNullOfOrNull { it.root }
                ?: return@runCatching ScreenSnapshot.empty()
            captureRootSnapshot(targetRoot, fallbackPkg = "")
        }.getOrElse { ScreenSnapshot.empty() }
    }

    private fun captureRootSnapshot(root: AccessibilityNodeInfo, fallbackPkg: String): ScreenSnapshot {
        val pkg = root.packageName?.toString()?.ifBlank { fallbackPkg } ?: fallbackPkg

        val collected = mutableListOf<UiNode>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var truncated = false
        val rect = Rect()

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (collected.size >= MAX_SNAPSHOT_NODES) {
                truncated = true
                break
            }

            node.getBoundsInScreen(rect)
            val text = node.text?.toString()?.takeIf { it.isNotBlank() }
            val desc = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            val viewId = node.viewIdResourceName?.takeIf { it.isNotBlank() }
            val className = node.className?.toString()?.takeIf { it.isNotBlank() }

            collected.add(
                UiNode(
                    index = collected.size,
                    text = text,
                    contentDescription = desc,
                    viewId = viewId,
                    className = className,
                    bounds = NodeBounds(rect.left, rect.top, rect.right, rect.bottom),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    isPassword = node.isPassword,
                    scrollable = node.isScrollable,
                    focused = node.isFocused || node.isAccessibilityFocused,
                ),
            )

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                queue.add(child)
            }
        }

        return ScreenSnapshot(
            packageName = pkg,
            nodes = collected,
            truncated = truncated,
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    /**
     * Silent screenshot capture via AccessibilityService.takeScreenshot() (Android 11+).
     * Zero MediaProjection dialogs. Returns a mutable software Bitmap copy ready for OCR/WebP.
     */
    suspend fun captureScreenshotBitmap(
        displayId: Int = android.view.Display.DEFAULT_DISPLAY,
    ): android.graphics.Bitmap? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return null
        return withTimeoutOrNull(4_000L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    takeScreenshot(
                        displayId,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(result: ScreenshotResult) {
                                val bmp = runCatching {
                                    val buffer = result.hardwareBuffer
                                    val hwBmp = android.graphics.Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                    val swBmp = hwBmp?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                    hwBmp?.recycle()
                                    buffer.close()
                                    swBmp
                                }.getOrNull()
                                if (cont.isActive) cont.resume(bmp)
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                    )
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    fun currentPackageName(): String {
        return rootInActiveWindow?.packageName?.toString()?.ifBlank { _lastPackageName.value }
            ?: _lastPackageName.value
    }

    fun tapTextNode(label: String): HandResult {
        val needle = label.trim()
        if (needle.isEmpty()) {
            return HandResult.Err("not_found", "Empty label")
        }
        val root = rootInActiveWindow
            ?: return HandResult.Err("service_unavailable", "No active window")

        val matched = findBestTextMatch(root, needle)
            ?: return HandResult.Err("not_found", "No node matching \"$needle\"")

        val clickableTarget = climbToClickableParent(matched)
            ?: return HandResult.Err("not_found", "Matched node has no clickable ancestor")

        val clicked = clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return if (clicked) {
            HandResult.Ok("ok", "Tapped \"$needle\"")
        } else {
            HandResult.Err("action_failed", "ACTION_CLICK returned false for \"$needle\"")
        }
    }

    suspend fun dispatchTapXY(x: Float, y: Float): HandResult {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 50L)
        return dispatchSingleGesture(stroke, "tap_xy(${x.toInt()}, ${y.toInt()})")
    }

    suspend fun dispatchSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
    ): HandResult {
        val safeDuration = durationMs.coerceIn(16L, 5000L)
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        return dispatchSingleGesture(
            stroke,
            "swipe(${x1.toInt()},${y1.toInt()} -> ${x2.toInt()},${y2.toInt()}, ${safeDuration}ms)",
        )
    }

    private suspend fun dispatchSingleGesture(
        stroke: GestureDescription.StrokeDescription,
        desc: String,
    ): HandResult {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return withTimeoutOrNull(6000L) {
            suspendCancellableCoroutine { cont ->
                val callback = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) {
                            cont.resume(HandResult.Ok("ok", "Dispatched $desc"))
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) {
                            cont.resume(HandResult.Err("gesture_cancelled", "Gesture cancelled: $desc"))
                        }
                    }
                }
                val accepted = dispatchGesture(gesture, callback, null)
                if (!accepted && cont.isActive) {
                    cont.resume(HandResult.Err("gesture_failed", "dispatchGesture returned false"))
                }
            }
        } ?: HandResult.Err("gesture_timeout", "Timed out waiting for $desc")
    }

    fun typeIntoFocused(text: String): HandResult {
        val root = rootInActiveWindow
            ?: return HandResult.Err("service_unavailable", "No active window")

        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFocusedEditableFallback(root)
            ?: return HandResult.Err("no_focused_editable", "No focused editable input field")

        if (target.isPassword) {
            return HandResult.Err("password_field", "Refused typing into password field")
        }

        if (!target.isEditable) {
            return HandResult.Err("not_editable", "Focused node is not editable")
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            HandResult.Ok("ok", "Typed ${text.length} char(s)")
        } else {
            HandResult.Err("action_failed", "ACTION_SET_TEXT returned false")
        }
    }

    fun performBack(): HandResult {
        val ok = performGlobalAction(GLOBAL_ACTION_BACK)
        return if (ok) HandResult.Ok("ok", "GLOBAL_ACTION_BACK")
        else HandResult.Err("action_failed", "GLOBAL_ACTION_BACK failed")
    }

    fun performHome(): HandResult {
        val ok = performGlobalAction(GLOBAL_ACTION_HOME)
        return if (ok) HandResult.Ok("ok", "GLOBAL_ACTION_HOME")
        else HandResult.Err("action_failed", "GLOBAL_ACTION_HOME failed")
    }

    fun performOpenNotifications(): HandResult {
        val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        return if (ok) HandResult.Ok("ok", "GLOBAL_ACTION_NOTIFICATIONS")
        else HandResult.Err("action_failed", "GLOBAL_ACTION_NOTIFICATIONS failed")
    }

    fun performLockScreen(): HandResult {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            if (ok) HandResult.Ok("ok", "GLOBAL_ACTION_LOCK_SCREEN")
            else HandResult.Err("action_failed", "GLOBAL_ACTION_LOCK_SCREEN failed")
        } else {
            HandResult.Err("unsupported", "Requires Android 9+")
        }
    }

    fun performLongClickNode(label: String): HandResult {
        val needle = label.trim()
        val root = rootInActiveWindow ?: return HandResult.Err("service_unavailable", "No active window")
        val matched = findBestTextMatch(root, needle)
            ?: return HandResult.Err("not_found", "No node matching \"$needle\"")
        var current: AccessibilityNodeInfo? = matched
        var hops = 0
        while (current != null && hops < 12) {
            if (current.isLongClickable) {
                val ok = current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                return if (ok) HandResult.Ok("ok", "Long-clicked \"$needle\"")
                else HandResult.Err("action_failed", "ACTION_LONG_CLICK failed")
            }
            current = current.parent
            hops++
        }
        return HandResult.Err("not_found", "No long-clickable ancestor for \"$needle\"")
    }

    fun performScrollNode(forward: Boolean): HandResult {
        val root = rootInActiveWindow ?: return HandResult.Err("service_unavailable", "No active window")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        while (queue.isNotEmpty() && visited < 300) {
            val node = queue.removeFirst()
            visited++
            if (node.isScrollable && node.performAction(action)) {
                return HandResult.Ok("ok", if (forward) "Scrolled forward" else "Scrolled backward")
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::add)
            }
        }
        return HandResult.Err("not_found", "No scrollable container found")
    }

    private fun findBestTextMatch(root: AccessibilityNodeInfo, needle: String): AccessibilityNodeInfo? {
        val lower = needle.lowercase()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var partialMatch: AccessibilityNodeInfo? = null
        var visited = 0

        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (t == lower || d == lower) {
                return node
            }
            if (partialMatch == null && (t.contains(lower) || d.contains(lower))) {
                partialMatch = node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::add)
            }
        }
        return partialMatch
    }

    private fun climbToClickableParent(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = start
        var hops = 0
        while (current != null && hops < 12) {
            if (current.isClickable || current.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }) {
                return current
            }
            current = current.parent
            hops++
        }
        return null
    }

    private fun findFocusedEditableFallback(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            if (node.isEditable && (node.isFocused || node.isAccessibilityFocused)) {
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::add)
            }
        }
        return null
    }

    companion object {
        private val _instance = MutableStateFlow<FeriAccessibilityService?>(null)
        val instance: StateFlow<FeriAccessibilityService?> = _instance.asStateFlow()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, FeriAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expected) return true
            }
            return false
        }
    }
}

class RealHandsDriver(
    private val context: Context,
    private val serviceProvider: () -> FeriAccessibilityService? = {
        FeriAccessibilityService.instance.value
    },
) : HandsDriver {

    override val modeName: String = "LIVE"

    override fun currentPackageName(): String =
        serviceProvider()?.currentPackageName().orEmpty()

    override fun snapshot(): ScreenSnapshot {
        val service = serviceProvider() ?: return ScreenSnapshot.empty()
        return service.captureSnapshot()
    }

    override suspend fun tapText(label: String): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.tapTextNode(label)
    }

    override suspend fun tapXY(x: Float, y: Float): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.dispatchTapXY(x, y)
    }

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.dispatchSwipe(x1, y1, x2, y2, durationMs)
    }

    override suspend fun type(text: String): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.typeIntoFocused(text)
    }

    override suspend fun back(): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.performBack()
    }

    override suspend fun home(): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.performHome()
    }

    override suspend fun longClickText(label: String): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.performLongClickNode(label)
    }

    override suspend fun scroll(forward: Boolean): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.performScrollNode(forward)
    }

    override suspend fun openNotifications(): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.performOpenNotifications()
    }

    override suspend fun lockScreen(): HandResult {
        val service = serviceProvider()
            ?: return HandResult.Err("service_unavailable", "Enable FeriHands in Accessibility Settings")
        return service.performLockScreen()
    }

    override suspend fun openApp(packageName: String): HandResult {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) {
            return HandResult.Err("app_not_found", "Empty package name")
        }
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return HandResult.Err("app_not_found", "No launch intent for $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            HandResult.Ok("ok", "Launched $pkg")
        } catch (e: Exception) {
            HandResult.Err("app_not_found", e.message ?: "Failed to launch $pkg")
        }
    }
}
