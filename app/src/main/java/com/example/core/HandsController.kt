package com.example.core

import com.example.demo.DemoHandsDriver
import com.example.demo.DemoScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Central command router enforcing all non-negotiable FeriHands safety rules:
 * 1. KILL switch overrides every hand command and returns "killed".
 * 2. Sensitive packages prompt a confirmation dialog before tap/type.
 * 3. Password fields are always refused with "password_field" (enforced in both drivers).
 * Every command and result is appended to a timestamped ring log capped at 50 entries.
 */
class HandsController(
    private val realDriver: HandsDriver,
    val demoDriver: DemoHandsDriver = DemoHandsDriver(),
    initialDemoMode: Boolean = false,
) {
    private val _demoMode = MutableStateFlow(initialDemoMode)
    val demoMode: StateFlow<Boolean> = _demoMode.asStateFlow()

    private val _isKilled = MutableStateFlow(false)
    val isKilled: StateFlow<Boolean> = _isKilled.asStateFlow()

    private val _snapshot = MutableStateFlow(ScreenSnapshot.empty())
    val snapshot: StateFlow<ScreenSnapshot> = _snapshot.asStateFlow()

    private val _logs = MutableStateFlow<List<ActionLogEntry>>(emptyList())
    val logs: StateFlow<List<ActionLogEntry>> = _logs.asStateFlow()

    private val _sensitivePatterns = MutableStateFlow(SafetyPolicy.DEFAULT_SENSITIVE_PATTERNS)
    val sensitivePatterns: StateFlow<List<String>> = _sensitivePatterns.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _lastResult = MutableStateFlow<HandResult?>(null)
    val lastResult: StateFlow<HandResult?> = _lastResult.asStateFlow()

    private var nextLogId = 1L

    fun activeDriver(): HandsDriver = if (_demoMode.value) demoDriver else realDriver

    fun setDemoMode(enabled: Boolean) {
        _demoMode.value = enabled
        _pendingConfirmation.value = null
        val snap = activeDriver().snapshot()
        _snapshot.value = snap
        appendLog(
            mode = activeDriver().modeName,
            command = "mode(${if (enabled) "demo" else "live"})",
            packageName = snap.packageName,
            ok = true,
            resultCode = "ok",
            detail = "Switched driver to ${activeDriver().modeName}",
        )
    }

    fun setKilled(killed: Boolean) {
        _isKilled.value = killed
        if (killed) {
            _pendingConfirmation.value = null
        }
        appendLog(
            mode = activeDriver().modeName,
            command = if (killed) "kill(ON)" else "kill(OFF)",
            packageName = currentPackage(),
            ok = !killed,
            resultCode = if (killed) "killed" else "armed",
            detail = if (killed) "Emergency kill switch engaged" else "Kill switch released",
        )
    }

    fun addSensitivePattern(raw: String): Boolean {
        val normalized = SafetyPolicy.normalizePattern(raw) ?: return false
        val current = _sensitivePatterns.value
        if (current.any { it.equals(normalized, ignoreCase = true) }) return false
        _sensitivePatterns.value = current + normalized
        return true
    }

    fun removeSensitivePattern(pattern: String) {
        _sensitivePatterns.value = _sensitivePatterns.value.filterNot { it == pattern }
    }

    fun resetSensitivePatterns() {
        _sensitivePatterns.value = SafetyPolicy.DEFAULT_SENSITIVE_PATTERNS
    }

    fun dumpScreen(): ScreenSnapshot {
        val driver = activeDriver()
        val snap = driver.snapshot()
        _snapshot.value = snap
        val detail = "${snap.nodes.size} node(s)" + if (snap.truncated) " [capped at $MAX_SNAPSHOT_NODES]" else ""
        appendLog(
            mode = driver.modeName,
            command = "dump_screen()",
            packageName = snap.packageName,
            ok = true,
            resultCode = "ok",
            detail = detail,
        )
        return snap
    }

    fun jumpDemoScreen(screen: DemoScreen) {
        if (!_demoMode.value) return
        demoDriver.jumpTo(screen)
        val snap = demoDriver.snapshot()
        _snapshot.value = snap
        appendLog(
            mode = demoDriver.modeName,
            command = "demo_jump(${screen.title})",
            packageName = snap.packageName,
            ok = true,
            resultCode = "ok",
            detail = "Demo screen -> ${screen.packageName}",
        )
    }

    suspend fun execute(command: HandCommand, confirmedByUser: Boolean = false): HandResult {
        val driver = activeDriver()
        val pkg = currentPackage()

        // Rule 3: KILL overrides everything.
        if (_isKilled.value) {
            val result = HandResult.Err("killed", "Kill switch is ON; blocked ${command.actionName}")
            _lastResult.value = result
            appendLog(
                mode = driver.modeName,
                command = command.summary,
                packageName = pkg,
                ok = false,
                resultCode = "killed",
                detail = result.detail,
            )
            return result
        }

        // Rule 1: Sensitive package confirmation for tap/type.
        if (!confirmedByUser && command.requiresSensitiveConfirmation) {
            val matched = SafetyPolicy.matchSensitivePattern(pkg, _sensitivePatterns.value)
            if (matched != null) {
                val pending = PendingConfirmation(
                    command = command,
                    packageName = pkg,
                    matchedPattern = matched,
                )
                _pendingConfirmation.value = pending
                val result = HandResult.Err("confirm_required", "Package \"$pkg\" matched \"$matched\"")
                _lastResult.value = result
                appendLog(
                    mode = driver.modeName,
                    command = command.summary,
                    packageName = pkg,
                    ok = false,
                    resultCode = "confirm_required",
                    detail = result.detail,
                )
                return result
            }
        }

        // Execute through unified HandsDriver (Rule 2 password_field enforced by driver).
        val result = when (command) {
            is HandCommand.TapText -> driver.tapText(command.label)
            is HandCommand.TapXY -> driver.tapXY(command.x, command.y)
            is HandCommand.Swipe -> driver.swipe(command.x1, command.y1, command.x2, command.y2, command.durationMs)
            is HandCommand.TypeText -> driver.type(command.text)
            is HandCommand.Back -> driver.back()
            is HandCommand.Home -> driver.home()
            is HandCommand.OpenApp -> driver.openApp(command.packageName)
            is HandCommand.LongClickText -> driver.longClickText(command.label)
            is HandCommand.Scroll -> driver.scroll(command.forward)
            is HandCommand.OpenNotifications -> driver.openNotifications()
            is HandCommand.LockScreen -> driver.lockScreen()
        }

        _lastResult.value = result
        // Refresh snapshot after command so node view stays current in demo mode (and live when possible).
        if (_demoMode.value || result.isSuccess) {
            _snapshot.value = driver.snapshot()
        }
        val afterPkg = _snapshot.value.packageName.ifBlank { pkg }

        appendLog(
            mode = driver.modeName,
            command = command.summary,
            packageName = afterPkg,
            ok = result.isSuccess,
            resultCode = result.code,
            detail = result.detail,
        )
        return result
    }

    suspend fun approvePendingConfirmation(): HandResult? {
        val pending = _pendingConfirmation.value ?: return null
        _pendingConfirmation.value = null
        return execute(pending.command, confirmedByUser = true)
    }

    fun cancelPendingConfirmation() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        val result = HandResult.Err("cancelled", "User cancelled ${pending.command.actionName}")
        _lastResult.value = result
        appendLog(
            mode = activeDriver().modeName,
            command = pending.command.summary,
            packageName = pending.packageName,
            ok = false,
            resultCode = "cancelled",
            detail = result.detail,
        )
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun currentPackage(): String {
        val livePkg = activeDriver().currentPackageName()
        if (livePkg.isNotBlank()) return livePkg
        return _snapshot.value.packageName
    }

    private fun appendLog(
        mode: String,
        command: String,
        packageName: String?,
        ok: Boolean,
        resultCode: String,
        detail: String?,
    ) {
        val entry = ActionLogEntry(
            id = nextLogId++,
            timestampMs = System.currentTimeMillis(),
            mode = mode,
            command = command,
            packageName = packageName?.takeIf { it.isNotBlank() },
            ok = ok,
            resultCode = resultCode,
            detail = detail,
        )
        _logs.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }
}
