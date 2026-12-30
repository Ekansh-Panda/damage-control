package com.example.tools

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class ShizukuStatus(
    val installed: Boolean = false,
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val running: Boolean = false,
    val uid: Int = -1,
    val version: Int = -1,
    val modeLabel: String = "ACCESSIBILITY",
    val lastCommandResult: String = "",
    val pairingHint: String = "Android 11+: Developer Options -> Wireless Debugging -> Pair Shizuku, then tap GRANT.",
)

data class ShellResult(
    val ok: Boolean,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)

/**
 * Strict argv allowlist ensuring neither model nor user text can ever trigger arbitrary shell injection.
 * Never invokes `sh -c`. Only vetted tokenized commands pass.
 */
object ShizukuCommandAllowlist {
    private val safeInt = Regex("^\\d{1,6}$")
    private val safePkg = Regex("^[a-zA-Z0-9._-]{2,120}$")
    private val safeComponent = Regex("^[a-zA-Z0-9._/\\$-]{3,180}$")

    fun buildTap(x: Float, y: Float): Array<String>? {
        if (!x.isFinite() || !y.isFinite()) return null
        val sx = x.toInt().coerceIn(0, 10000).toString()
        val sy = y.toInt().coerceIn(0, 10000).toString()
        return arrayOf("input", "tap", sx, sy)
    }

    fun buildSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Array<String>? {
        if (!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) return null
        val s1 = x1.toInt().coerceIn(0, 10000).toString()
        val s2 = y1.toInt().coerceIn(0, 10000).toString()
        val s3 = x2.toInt().coerceIn(0, 10000).toString()
        val s4 = y2.toInt().coerceIn(0, 10000).toString()
        val d = durationMs.coerceIn(50L, 5000L).toString()
        return arrayOf("input", "swipe", s1, s2, s3, s4, d)
    }

    fun buildKeyEvent(keyCode: Int): Array<String>? {
        val code = keyCode.toString()
        return if (keyCode in 1..400 && safeInt.matches(code)) {
            arrayOf("input", "keyevent", code)
        } else null
    }

    fun buildExpandNotifications(): Array<String> = arrayOf("cmd", "statusbar", "expand-notifications")

    fun buildCollapsePanels(): Array<String> = arrayOf("cmd", "statusbar", "collapse")

    fun buildListPackages(): Array<String> = arrayOf("pm", "list", "packages", "-3")

    fun buildLaunchComponent(component: String): Array<String>? =
        if (safeComponent.matches(component)) arrayOf("am", "start", "-n", component) else null

    fun buildForceStop(packageName: String): Array<String>? =
        if (safePkg.matches(packageName)) arrayOf("am", "force-stop", packageName) else null

    fun buildTopActivity(): Array<String> = arrayOf("dumpsys", "activity", "top")

    fun buildDevicePowerInfo(): Array<String> = arrayOf("dumpsys", "battery")

    fun buildStartOnDisplay(displayId: Int, component: String): Array<String>? {
        if (displayId !in 0..99 || !safeComponent.matches(component)) return null
        return arrayOf("am", "start", "--display", displayId.toString(), "-n", component)
    }

    fun buildTapOnDisplay(displayId: Int, x: Float, y: Float): Array<String>? {
        if (displayId !in 0..99 || !x.isFinite() || !y.isFinite()) return null
        val sx = x.toInt().coerceIn(0, 10000).toString()
        val sy = y.toInt().coerceIn(0, 10000).toString()
        return arrayOf("input", "-d", displayId.toString(), "tap", sx, sy)
    }

    fun buildSwipeOnDisplay(
        displayId: Int,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
    ): Array<String>? {
        if (displayId !in 0..99 || !x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) return null
        val d = durationMs.coerceIn(50L, 5000L).toString()
        return arrayOf(
            "input", "-d", displayId.toString(), "swipe",
            x1.toInt().coerceIn(0, 10000).toString(),
            y1.toInt().coerceIn(0, 10000).toString(),
            x2.toInt().coerceIn(0, 10000).toString(),
            y2.toInt().coerceIn(0, 10000).toString(),
            d,
        )
    }

    fun buildKeyEventOnDisplay(displayId: Int, keyCode: Int): Array<String>? {
        if (displayId !in 0..99 || keyCode !in 1..400) return null
        return arrayOf("input", "-d", displayId.toString(), "keyevent", keyCode.toString())
    }

    fun buildMoveTaskToDisplay(taskId: Int, displayId: Int): Array<String>? {
        if (taskId !in 1..999_999 || displayId !in 0..99) return null
        return arrayOf("am", "display", "move-stack", taskId.toString(), displayId.toString())
    }

    fun isAllowedArgv(argv: Array<String>): Boolean {
        fun intAt(index: Int, range: IntRange): Boolean =
            argv.getOrNull(index)?.let {
                safeInt.matches(it) && it.toIntOrNull()?.let(range::contains) == true
            } == true

        fun coordinates(from: Int, count: Int): Boolean =
            (from until from + count).all { intAt(it, 0..10000) }

        return when (argv.firstOrNull()) {
            "input" -> when {
                argv.size == 4 && argv[1] == "tap" -> coordinates(2, 2)
                argv.size == 7 && argv[1] == "swipe" -> coordinates(2, 4) && intAt(6, 50..5000)
                argv.size == 3 && argv[1] == "keyevent" -> intAt(2, 1..400)
                argv.size == 6 && argv[1] == "-d" && intAt(2, 0..99) && argv[3] == "tap" ->
                    coordinates(4, 2)
                argv.size == 9 && argv[1] == "-d" && intAt(2, 0..99) && argv[3] == "swipe" ->
                    coordinates(4, 4) && intAt(8, 50..5000)
                argv.size == 5 && argv[1] == "-d" && intAt(2, 0..99) &&
                    argv[3] == "keyevent" -> intAt(4, 1..400)
                else -> false
            }
            "cmd" -> argv.contentEquals(arrayOf("cmd", "statusbar", "expand-notifications")) ||
                argv.contentEquals(arrayOf("cmd", "statusbar", "collapse"))
            "pm" -> argv.contentEquals(arrayOf("pm", "list", "packages", "-3"))
            "dumpsys" -> argv.contentEquals(arrayOf("dumpsys", "activity", "top")) ||
                argv.contentEquals(arrayOf("dumpsys", "battery"))
            "am" -> when {
                argv.size == 4 && argv[1] == "start" && argv[2] == "-n" ->
                    safeComponent.matches(argv[3])
                argv.size == 6 && argv[1] == "start" && argv[2] == "--display" &&
                    intAt(3, 0..99) && argv[4] == "-n" -> safeComponent.matches(argv[5])
                argv.size == 3 && argv[1] == "force-stop" -> safePkg.matches(argv[2])
                argv.size == 5 && argv[1] == "display" && argv[2] == "move-stack" &&
                    intAt(3, 1..999_999) -> intAt(4, 0..99)
                else -> false
            }
            else -> false
        }
    }
}

/**
 * Real Shizuku Binder execution engine (dev.rikka.shizuku:api:13.1.5).
 * Listens for binder attach/detach and permission grant events cleanly.
 * Never executes arbitrary shell strings or loads dynamic code.
 */
class ShizukuBridge(private val context: Context) {

    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private var bridgeEnabled = false
    private var listenersRegistered = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refresh(bridgeEnabled)
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refresh(bridgeEnabled)
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_REQ_CODE) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                _status.value = _status.value.copy(
                    permissionGranted = granted,
                    lastCommandResult = if (granted) "Shizuku permission granted" else "Shizuku permission denied",
                )
                refresh(bridgeEnabled)
            }
        }

    fun attachListeners() {
        if (listenersRegistered) return
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            listenersRegistered = true
        }
        refresh(bridgeEnabled)
    }

    fun detachListeners() {
        if (!listenersRegistered) return
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
        listenersRegistered = false
    }

    fun refresh(enabledFlag: Boolean = bridgeEnabled) {
        bridgeEnabled = enabledFlag
        val installed = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, PackageManager.GET_META_DATA)
            true
        }.getOrDefault(false)

        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = if (binderAlive) {
            runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
                .getOrDefault(false)
        } else {
            false
        }
        val uid = if (binderAlive) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1
        val version = if (binderAlive) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1

        val activeReal = enabledFlag && binderAlive && granted
        val modeLabel = when {
            activeReal -> "SHIZUKU UID $uid"
            binderAlive && granted -> "SHIZUKU READY (OFF)"
            binderAlive && !granted -> "SHIZUKU NEED PERM"
            !installed -> "SHIZUKU NOT INSTALLED"
            installed -> "SHIZUKU STANDBY"
            else -> "ACCESSIBILITY"
        }

        _status.value = _status.value.copy(
            installed = installed,
            binderAlive = binderAlive,
            permissionGranted = granted,
            running = activeReal,
            uid = uid,
            version = version,
            modeLabel = modeLabel,
        )
    }

    fun openShizukuApp(): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            ?: android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(SHIZUKU_DOWNLOAD_URL),
            )
        return runCatching {
            launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun requestPermission(): Boolean {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            val installed = runCatching {
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, PackageManager.GET_META_DATA)
                true
            }.getOrDefault(false)
            if (installed) {
                openShizukuApp()
                _status.value = _status.value.copy(
                    lastCommandResult = "Opening Shizuku — start the service via Wireless Debugging, then return and tap GRANT PERM.",
                )
            } else {
                val openedDownloadPage = openShizukuApp()
                _status.value = _status.value.copy(
                    lastCommandResult = if (openedDownloadPage) {
                        "Install Shizuku, start it via Wireless Debugging, then return and grant FeriHands access."
                    } else {
                        "Shizuku is not installed and no browser is available to open its download page."
                    },
                )
            }
            return false
        }
        val already = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (already) {
            refresh(true)
            _status.value = _status.value.copy(
                lastCommandResult = "Shizuku connected (UID ${_status.value.uid}).",
            )
            return true
        }
        val shouldShow = runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        if (shouldShow) {
            openShizukuApp()
            _status.value = _status.value.copy(
                lastCommandResult = "Permission previously denied — opening Shizuku so you can toggle FeriHands ON.",
            )
            return false
        }
        return runCatching {
            Shizuku.requestPermission(SHIZUKU_REQ_CODE)
            true
        }.getOrDefault(false)
    }

    suspend fun execAllowlisted(argv: Array<String>, timeoutMs: Long = 5_000L): ShellResult =
        withContext(Dispatchers.IO) {
            if (!ShizukuCommandAllowlist.isAllowedArgv(argv)) {
                return@withContext ShellResult(
                    ok = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = "blocked_by_allowlist",
                )
            }
            val current = _status.value
            if (!current.running) {
                val reason = when {
                    !current.binderAlive -> "shizuku_binder_not_ready"
                    !current.permissionGranted -> "shizuku_permission_missing"
                    else -> "shizuku_bridge_disabled"
                }
                _status.value = current.copy(lastCommandResult = reason)
                return@withContext ShellResult(
                    ok = false,
                    exitCode = -2,
                    stdout = "",
                    stderr = reason,
                )
            }
            runCatching {
                val proc = Shizuku.newProcess(argv, null, null)
                val outBuf = ByteArrayOutputStream()
                val errBuf = ByteArrayOutputStream()

                val outReader = Thread {
                    runCatching { proc.inputStream.copyTo(outBuf) }
                }.apply { start() }
                val errReader = Thread {
                    runCatching { proc.errorStream.copyTo(errBuf) }
                }.apply { start() }

                val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching ShellResult(false, -3, "", "timeout_${timeoutMs}ms")
                }
                outReader.join(500)
                errReader.join(500)
                val stdout = outBuf.toString("UTF-8").trim().take(2000)
                val stderr = errBuf.toString("UTF-8").trim().take(500)
                val code = proc.exitValue()
                val summary = if (code == 0) stdout.ifBlank { "exit=0 (${argv[0]})" } else "exit=$code: $stderr"
                _status.value = _status.value.copy(lastCommandResult = summary.take(120))
                ShellResult(ok = code == 0, exitCode = code, stdout = stdout, stderr = stderr)
            }.getOrElse { e ->
                val msg = e.message ?: "shizuku_exec_failed"
                _status.value = _status.value.copy(lastCommandResult = msg.take(120))
                ShellResult(ok = false, exitCode = -4, stdout = "", stderr = msg)
            }
        }

    suspend fun tapXY(x: Float, y: Float): ShellResult {
        val argv = ShizukuCommandAllowlist.buildTap(x, y)
            ?: return ShellResult(false, -1, "", "invalid_coords")
        return execAllowlisted(argv)
    }

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): ShellResult {
        val argv = ShizukuCommandAllowlist.buildSwipe(x1, y1, x2, y2, durationMs)
            ?: return ShellResult(false, -1, "", "invalid_swipe")
        return execAllowlisted(argv)
    }

    suspend fun inputKeyEvent(keyCode: Int): ShellResult {
        val argv = ShizukuCommandAllowlist.buildKeyEvent(keyCode)
            ?: return ShellResult(false, -1, "", "invalid_keycode")
        return execAllowlisted(argv)
    }

    suspend fun expandNotifications(): ShellResult =
        execAllowlisted(ShizukuCommandAllowlist.buildExpandNotifications())

    suspend fun listThirdPartyPackages(): ShellResult =
        execAllowlisted(ShizukuCommandAllowlist.buildListPackages())

    suspend fun dumpBatteryTelemetry(): ShellResult =
        execAllowlisted(ShizukuCommandAllowlist.buildDevicePowerInfo())

    suspend fun runSelfTest(): ShellResult = dumpBatteryTelemetry()

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
        private const val SHIZUKU_REQ_CODE = 7104
        const val KEYCODE_BACK = 4
        const val KEYCODE_HOME = 3
        const val KEYCODE_LOCK = 223
    }
}
