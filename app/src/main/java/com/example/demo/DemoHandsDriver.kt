package com.example.demo

import com.example.core.HandResult
import com.example.core.HandsDriver
import com.example.core.MAX_SNAPSHOT_NODES
import com.example.core.NodeBounds
import com.example.core.ScreenSnapshot
import com.example.core.UiNode

data class DemoAppShortcut(
    val label: String,
    val packageName: String,
    val screen: DemoScreen? = null,
)

enum class DemoScreen(val packageName: String, val title: String) {
    LAUNCHER("com.android.launcher3", "Home"),
    SETTINGS_HOME("com.android.settings", "Settings"),
    SETTINGS_SECURITY("com.android.settings", "Security & Password"),
    MESSAGES("com.google.android.apps.messaging", "Messages"),
    CLOCK("com.google.android.deskclock", "Clock"),
}

private data class FakeNode(
    val text: String? = null,
    val contentDescription: String? = null,
    val viewId: String? = null,
    val className: String = "android.widget.TextView",
    val bounds: NodeBounds,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val isPassword: Boolean = false,
    val scrollable: Boolean = false,
    val focused: Boolean = false,
    val children: List<FakeNode> = emptyList(),
    val actionId: String? = null,
)

/**
 * Realistic in-memory Android device simulating Settings (with Security password screen),
 * Messages (sensitive package), Clock, and Launcher. Implements the exact same HandsDriver
 * contract as the real AccessibilityService.
 */
class DemoHandsDriver : HandsDriver {

    override val modeName: String = "DEMO"

    override fun currentPackageName(): String = currentScreen.packageName

    private val backStack = mutableListOf(DemoScreen.SETTINGS_HOME)
    private var wifiEnabled = true
    private var bluetoothEnabled = false
    private var alarmWeekdayEnabled = true
    private var alarmGymEnabled = false
    private var clockTab = "Alarm"
    private var settingsSearchQuery = ""
    private var messagesDraft = ""
    private var lastSentMessage = "On my way!"
    private var scrollOffsetY = 0
    private var focusedFieldId: String? = "settings_search"

    val currentScreen: DemoScreen
        get() = backStack.lastOrNull() ?: DemoScreen.LAUNCHER

    val quickShortcuts: List<DemoAppShortcut> = listOf(
        DemoAppShortcut("Settings", "com.android.settings", DemoScreen.SETTINGS_HOME),
        DemoAppShortcut("Security (pw)", "com.android.settings", DemoScreen.SETTINGS_SECURITY),
        DemoAppShortcut("Messages", "com.google.android.apps.messaging", DemoScreen.MESSAGES),
        DemoAppShortcut("Clock", "com.google.android.deskclock", DemoScreen.CLOCK),
        DemoAppShortcut("Home", "com.android.launcher3", DemoScreen.LAUNCHER),
    )

    fun jumpTo(screen: DemoScreen) {
        if (currentScreen != screen) {
            backStack.add(screen)
        }
        scrollOffsetY = 0
        focusedFieldId = defaultFocusFor(screen)
    }

    override fun snapshot(): ScreenSnapshot {
        val root = buildTree(currentScreen)
        val flattened = mutableListOf<UiNode>()
        var truncated = false

        fun walk(node: FakeNode) {
            if (flattened.size >= MAX_SNAPSHOT_NODES) {
                truncated = true
                return
            }
            flattened.add(
                UiNode(
                    index = flattened.size,
                    text = node.text,
                    contentDescription = node.contentDescription,
                    viewId = node.viewId,
                    className = node.className,
                    bounds = node.bounds,
                    clickable = node.clickable,
                    editable = node.editable,
                    isPassword = node.isPassword,
                    scrollable = node.scrollable,
                    focused = node.focused,
                ),
            )
            for (child in node.children) {
                walk(child)
                if (truncated) return
            }
        }

        walk(root)
        return ScreenSnapshot(
            packageName = currentScreen.packageName,
            nodes = flattened,
            truncated = truncated,
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun tapText(label: String): HandResult {
        val needle = label.trim()
        if (needle.isEmpty()) {
            return HandResult.Err("not_found", "Empty label")
        }
        val root = buildTree(currentScreen)
        val path = findBestNodePath(root, needle)
            ?: return HandResult.Err("not_found", "No demo node matching \"$needle\" in ${currentScreen.title}")

        val clickableNode = path.asReversed().firstOrNull { it.clickable || it.actionId != null }
            ?: return HandResult.Err("not_found", "Matched \"$needle\" but no clickable parent found")

        val actionSummary = executeNodeAction(clickableNode)
        return HandResult.Ok("ok", actionSummary)
    }

    override suspend fun tapXY(x: Float, y: Float): HandResult {
        val root = buildTree(currentScreen)
        val matchingPath = findDeepestPathAt(root, x, y)
            ?: return HandResult.Err("not_found", "No demo node at (${x.toInt()}, ${y.toInt()})")

        val clickableNode = matchingPath.asReversed().firstOrNull { it.clickable || it.actionId != null }
            ?: return HandResult.Err("not_found", "Node at (${x.toInt()}, ${y.toInt()}) is not clickable")

        val actionSummary = executeNodeAction(clickableNode)
        return HandResult.Ok("ok", "tap_xy(${x.toInt()},${y.toInt()}) -> $actionSummary")
    }

    override suspend fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
    ): HandResult {
        val dy = y2 - y1
        val delta = (-dy / 4f).toInt()
        scrollOffsetY = (scrollOffsetY + delta).coerceIn(0, 600)
        val direction = when {
            dy < -40 -> "up"
            dy > 40 -> "down"
            x2 - x1 < -40 -> "left"
            x2 - x1 > 40 -> "right"
            else -> "short"
        }
        return HandResult.Ok("ok", "Swiped $direction (${durationMs}ms), scrollY=$scrollOffsetY")
    }

    override suspend fun type(text: String): HandResult {
        val root = buildTree(currentScreen)
        val focused = findFirst(root) { it.editable && it.focused }
            ?: return HandResult.Err("no_focused_editable", "No focused editable field on ${currentScreen.title}")

        if (focused.isPassword) {
            return HandResult.Err("password_field", "Refused typing into password field (${focused.viewId})")
        }

        return when (focused.viewId) {
            "com.android.settings:id/search_input" -> {
                settingsSearchQuery = text
                HandResult.Ok("ok", "Set settings search to \"$text\"")
            }
            "com.google.android.apps.messaging:id/compose_message_text" -> {
                messagesDraft = text
                HandResult.Ok("ok", "Drafted message \"$text\"")
            }
            else -> HandResult.Err("action_failed", "Field ${focused.viewId} is not writable in demo")
        }
    }

    override suspend fun back(): HandResult {
        return if (backStack.size > 1) {
            val popped = backStack.removeAt(backStack.lastIndex)
            scrollOffsetY = 0
            focusedFieldId = defaultFocusFor(currentScreen)
            HandResult.Ok("ok", "Back from ${popped.title} -> ${currentScreen.title}")
        } else {
            HandResult.Ok("ok", "Already at root (${currentScreen.title})")
        }
    }

    override suspend fun home(): HandResult {
        if (currentScreen != DemoScreen.LAUNCHER) {
            backStack.add(DemoScreen.LAUNCHER)
        }
        scrollOffsetY = 0
        focusedFieldId = null
        return HandResult.Ok("ok", "Navigated to demo Home Launcher")
    }

    override suspend fun openApp(packageName: String): HandResult {
        val target = when (packageName.trim().lowercase()) {
            "com.android.settings", "settings" -> DemoScreen.SETTINGS_HOME
            "com.google.android.apps.messaging", "com.android.mms", "messages", "messaging" -> DemoScreen.MESSAGES
            "com.google.android.deskclock", "clock" -> DemoScreen.CLOCK
            "com.android.launcher3", "home", "launcher" -> DemoScreen.LAUNCHER
            else -> return HandResult.Err("app_not_found", "Demo app not found: \"$packageName\"")
        }
        jumpTo(target)
        return HandResult.Ok("ok", "Opened ${target.title} (${target.packageName})")
    }

    private fun executeNodeAction(node: FakeNode): String {
        return when (node.actionId) {
            "open_settings" -> {
                jumpTo(DemoScreen.SETTINGS_HOME)
                "Opened Settings"
            }
            "open_messages" -> {
                jumpTo(DemoScreen.MESSAGES)
                "Opened Messages"
            }
            "open_clock" -> {
                jumpTo(DemoScreen.CLOCK)
                "Opened Clock"
            }
            "open_security" -> {
                jumpTo(DemoScreen.SETTINGS_SECURITY)
                "Opened Security & Password screen (password field focused)"
            }
            "focus_settings_search" -> {
                focusedFieldId = "settings_search"
                "Focused Settings search input"
            }
            "toggle_wifi" -> {
                wifiEnabled = !wifiEnabled
                "Wi-Fi toggled ${if (wifiEnabled) "ON" else "OFF"}"
            }
            "toggle_bluetooth" -> {
                bluetoothEnabled = !bluetoothEnabled
                "Bluetooth toggled ${if (bluetoothEnabled) "ON" else "OFF"}"
            }
            "focus_password" -> {
                focusedFieldId = "security_password"
                "Focused Lock Screen Password field (protected)"
            }
            "settings_back" -> {
                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                focusedFieldId = defaultFocusFor(currentScreen)
                "Returned to ${currentScreen.title}"
            }
            "focus_message_draft" -> {
                focusedFieldId = "message_draft"
                "Focused Messages compose box"
            }
            "send_message" -> {
                if (messagesDraft.isNotBlank()) {
                    lastSentMessage = messagesDraft
                    messagesDraft = ""
                    "Sent message: \"$lastSentMessage\""
                } else {
                    "Send tapped (draft empty)"
                }
            }
            "toggle_alarm_weekday" -> {
                alarmWeekdayEnabled = !alarmWeekdayEnabled
                "07:00 Weekday alarm ${if (alarmWeekdayEnabled) "ON" else "OFF"}"
            }
            "toggle_alarm_gym" -> {
                alarmGymEnabled = !alarmGymEnabled
                "08:30 Gym alarm ${if (alarmGymEnabled) "ON" else "OFF"}"
            }
            "clock_tab_alarm" -> {
                clockTab = "Alarm"
                "Switched Clock tab to Alarm"
            }
            "clock_tab_timer" -> {
                clockTab = "Timer"
                "Switched Clock tab to Timer"
            }
            "clock_tab_stopwatch" -> {
                clockTab = "Stopwatch"
                "Switched Clock tab to Stopwatch"
            }
            else -> "Clicked \"${node.text ?: node.contentDescription ?: node.viewId ?: "node"}\""
        }
    }

    private fun defaultFocusFor(screen: DemoScreen): String? = when (screen) {
        DemoScreen.SETTINGS_HOME -> "settings_search"
        DemoScreen.SETTINGS_SECURITY -> "security_password"
        DemoScreen.MESSAGES -> "message_draft"
        DemoScreen.CLOCK, DemoScreen.LAUNCHER -> null
    }

    private fun buildTree(screen: DemoScreen): FakeNode = when (screen) {
        DemoScreen.LAUNCHER -> buildLauncherTree()
        DemoScreen.SETTINGS_HOME -> buildSettingsTree()
        DemoScreen.SETTINGS_SECURITY -> buildSecurityTree()
        DemoScreen.MESSAGES -> buildMessagesTree()
        DemoScreen.CLOCK -> buildClockTree()
    }

    private fun buildLauncherTree(): FakeNode = FakeNode(
        viewId = "com.android.launcher3:id/workspace",
        className = "android.widget.FrameLayout",
        bounds = NodeBounds(0, 0, 1080, 2400),
        children = listOf(
            FakeNode(
                text = "Settings",
                contentDescription = "Settings app",
                viewId = "com.android.launcher3:id/icon_settings",
                className = "android.widget.TextView",
                bounds = NodeBounds(60, 420, 280, 660),
                clickable = true,
                actionId = "open_settings",
            ),
            FakeNode(
                text = "Messages",
                contentDescription = "Messages app",
                viewId = "com.android.launcher3:id/icon_messages",
                className = "android.widget.TextView",
                bounds = NodeBounds(360, 420, 580, 660),
                clickable = true,
                actionId = "open_messages",
            ),
            FakeNode(
                text = "Clock",
                contentDescription = "Clock app",
                viewId = "com.android.launcher3:id/icon_clock",
                className = "android.widget.TextView",
                bounds = NodeBounds(660, 420, 880, 660),
                clickable = true,
                actionId = "open_clock",
            ),
        ),
    )

    private fun buildSettingsTree(): FakeNode = FakeNode(
        viewId = "com.android.settings:id/root",
        className = "android.widget.LinearLayout",
        bounds = NodeBounds(0, 0, 1080, 2400),
        children = listOf(
            FakeNode(
                text = "Settings",
                viewId = "com.android.settings:id/title",
                className = "android.widget.TextView",
                bounds = NodeBounds(48, 140, 540, 240),
            ),
            FakeNode(
                text = settingsSearchQuery.ifEmpty { "Search settings" },
                contentDescription = "Search settings input",
                viewId = "com.android.settings:id/search_input",
                className = "android.widget.EditText",
                bounds = NodeBounds(48, 280, 1032, 410),
                clickable = true,
                editable = true,
                focused = focusedFieldId == "settings_search",
                actionId = "focus_settings_search",
            ),
            FakeNode(
                viewId = "com.android.settings:id/recycler_view",
                className = "androidx.recyclerview.widget.RecyclerView",
                bounds = NodeBounds(0, 440, 1080, 2260),
                scrollable = true,
                children = listOf(
                    settingsRow(
                        title = "Wi-Fi",
                        subtitle = if (wifiEnabled) "Connected · HomeNet" else "Off",
                        viewId = "com.android.settings:id/row_wifi",
                        top = 460 - scrollOffsetY,
                        actionId = "toggle_wifi",
                    ),
                    settingsRow(
                        title = "Bluetooth",
                        subtitle = if (bluetoothEnabled) "On · Ready to pair" else "Off",
                        viewId = "com.android.settings:id/row_bluetooth",
                        top = 660 - scrollOffsetY,
                        actionId = "toggle_bluetooth",
                    ),
                    settingsRow(
                        title = "Display",
                        subtitle = "Dark theme · 120 Hz",
                        viewId = "com.android.settings:id/row_display",
                        top = 860 - scrollOffsetY,
                        actionId = "noop_display",
                    ),
                    settingsRow(
                        title = "Security",
                        subtitle = "Screen lock & password",
                        viewId = "com.android.settings:id/row_security",
                        top = 1060 - scrollOffsetY,
                        actionId = "open_security",
                    ),
                    settingsRow(
                        title = "Battery",
                        subtitle = "88% · Good health",
                        viewId = "com.android.settings:id/row_battery",
                        top = 1260 - scrollOffsetY,
                        actionId = "noop_battery",
                    ),
                    settingsRow(
                        title = "Accessibility",
                        subtitle = "FeriHands Agent",
                        viewId = "com.android.settings:id/row_accessibility",
                        top = 1460 - scrollOffsetY,
                        actionId = "noop_a11y",
                    ),
                ),
            ),
        ),
    )

    private fun settingsRow(
        title: String,
        subtitle: String,
        viewId: String,
        top: Int,
        actionId: String,
    ): FakeNode = FakeNode(
        viewId = viewId,
        className = "android.widget.LinearLayout",
        bounds = NodeBounds(0, top, 1080, top + 180),
        clickable = true,
        actionId = actionId,
        children = listOf(
            FakeNode(
                text = title,
                className = "android.widget.TextView",
                bounds = NodeBounds(72, top + 28, 960, top + 92),
            ),
            FakeNode(
                text = subtitle,
                className = "android.widget.TextView",
                bounds = NodeBounds(72, top + 100, 960, top + 150),
            ),
        ),
    )

    private fun buildSecurityTree(): FakeNode = FakeNode(
        viewId = "com.android.settings:id/security_root",
        className = "android.widget.LinearLayout",
        bounds = NodeBounds(0, 0, 1080, 2400),
        children = listOf(
            FakeNode(
                contentDescription = "Navigate up",
                text = "Back",
                viewId = "com.android.settings:id/up_button",
                className = "android.widget.ImageButton",
                bounds = NodeBounds(24, 120, 144, 240),
                clickable = true,
                actionId = "settings_back",
            ),
            FakeNode(
                text = "Security & Password",
                viewId = "com.android.settings:id/security_title",
                className = "android.widget.TextView",
                bounds = NodeBounds(168, 136, 980, 224),
            ),
            FakeNode(
                text = "Confirm device password",
                className = "android.widget.TextView",
                bounds = NodeBounds(72, 340, 980, 410),
            ),
            FakeNode(
                text = "••••••",
                contentDescription = "Password input",
                viewId = "com.android.settings:id/password_entry",
                className = "android.widget.EditText",
                bounds = NodeBounds(72, 440, 1008, 580),
                clickable = true,
                editable = true,
                isPassword = true,
                focused = focusedFieldId == "security_password",
                actionId = "focus_password",
            ),
        ),
    )

    private fun buildMessagesTree(): FakeNode = FakeNode(
        viewId = "com.google.android.apps.messaging:id/root",
        className = "android.widget.LinearLayout",
        bounds = NodeBounds(0, 0, 1080, 2400),
        children = listOf(
            FakeNode(
                text = "Messages",
                viewId = "com.google.android.apps.messaging:id/header",
                className = "android.widget.TextView",
                bounds = NodeBounds(48, 140, 560, 240),
            ),
            FakeNode(
                viewId = "com.google.android.apps.messaging:id/thread_list",
                className = "androidx.recyclerview.widget.RecyclerView",
                bounds = NodeBounds(0, 280, 1080, 1960),
                scrollable = true,
                children = listOf(
                    FakeNode(
                        text = "Alex · $lastSentMessage",
                        viewId = "com.google.android.apps.messaging:id/thread_alex",
                        className = "android.widget.LinearLayout",
                        bounds = NodeBounds(32, 300, 1048, 460),
                        clickable = true,
                        actionId = "focus_message_draft",
                    ),
                    FakeNode(
                        text = "Maya · Dinner at 7?",
                        viewId = "com.google.android.apps.messaging:id/thread_maya",
                        className = "android.widget.LinearLayout",
                        bounds = NodeBounds(32, 480, 1048, 640),
                        clickable = true,
                        actionId = "focus_message_draft",
                    ),
                ),
            ),
            FakeNode(
                text = messagesDraft.ifEmpty { "Text message" },
                contentDescription = "Compose text message",
                viewId = "com.google.android.apps.messaging:id/compose_message_text",
                className = "android.widget.EditText",
                bounds = NodeBounds(32, 2000, 840, 2140),
                clickable = true,
                editable = true,
                focused = focusedFieldId == "message_draft",
                actionId = "focus_message_draft",
            ),
            FakeNode(
                text = "Send",
                contentDescription = "Send SMS",
                viewId = "com.google.android.apps.messaging:id/send_message_button",
                className = "android.widget.Button",
                bounds = NodeBounds(864, 2000, 1048, 2140),
                clickable = true,
                actionId = "send_message",
            ),
        ),
    )

    private fun buildClockTree(): FakeNode = FakeNode(
        viewId = "com.google.android.deskclock:id/root",
        className = "android.widget.LinearLayout",
        bounds = NodeBounds(0, 0, 1080, 2400),
        children = listOf(
            FakeNode(
                text = "Clock · $clockTab",
                viewId = "com.google.android.deskclock:id/title",
                className = "android.widget.TextView",
                bounds = NodeBounds(48, 140, 720, 240),
            ),
            FakeNode(
                text = "07:00 Weekday (${if (alarmWeekdayEnabled) "ON" else "OFF"})",
                viewId = "com.google.android.deskclock:id/alarm_weekday",
                className = "android.widget.Switch",
                bounds = NodeBounds(48, 320, 1032, 500),
                clickable = true,
                actionId = "toggle_alarm_weekday",
            ),
            FakeNode(
                text = "08:30 Gym (${if (alarmGymEnabled) "ON" else "OFF"})",
                viewId = "com.google.android.deskclock:id/alarm_gym",
                className = "android.widget.Switch",
                bounds = NodeBounds(48, 540, 1032, 720),
                clickable = true,
                actionId = "toggle_alarm_gym",
            ),
            FakeNode(
                text = "Alarm",
                viewId = "com.google.android.deskclock:id/tab_alarm",
                className = "android.widget.Button",
                bounds = NodeBounds(48, 2060, 340, 2200),
                clickable = true,
                actionId = "clock_tab_alarm",
            ),
            FakeNode(
                text = "Timer",
                viewId = "com.google.android.deskclock:id/tab_timer",
                className = "android.widget.Button",
                bounds = NodeBounds(376, 2060, 704, 2200),
                clickable = true,
                actionId = "clock_tab_timer",
            ),
            FakeNode(
                text = "Stopwatch",
                viewId = "com.google.android.deskclock:id/tab_stopwatch",
                className = "android.widget.Button",
                bounds = NodeBounds(740, 2060, 1032, 2200),
                clickable = true,
                actionId = "clock_tab_stopwatch",
            ),
        ),
    )

    private fun findBestNodePath(root: FakeNode, needle: String): List<FakeNode>? {
        val lower = needle.lowercase()
        var partial: List<FakeNode>? = null

        fun dfs(node: FakeNode, path: List<FakeNode>): List<FakeNode>? {
            val nextPath = path + node
            val t = node.text?.trim()?.lowercase().orEmpty()
            val d = node.contentDescription?.trim()?.lowercase().orEmpty()
            if (t == lower || d == lower) return nextPath
            if (partial == null && (t.contains(lower) || d.contains(lower))) {
                partial = nextPath
            }
            for (child in node.children) {
                val exact = dfs(child, nextPath)
                if (exact != null) return exact
            }
            return null
        }

        return dfs(root, emptyList()) ?: partial
    }

    private fun findDeepestPathAt(root: FakeNode, x: Float, y: Float): List<FakeNode>? {
        if (!root.bounds.contains(x, y)) return null
        for (child in root.children.asReversed()) {
            val childPath = findDeepestPathAt(child, x, y)
            if (childPath != null) return listOf(root) + childPath
        }
        return listOf(root)
    }

    private fun findFirst(node: FakeNode, predicate: (FakeNode) -> Boolean): FakeNode? {
        if (predicate(node)) return node
        for (child in node.children) {
            val found = findFirst(child, predicate)
            if (found != null) return found
        }
        return null
    }
}
