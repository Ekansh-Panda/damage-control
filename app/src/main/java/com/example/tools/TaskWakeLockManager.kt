package com.example.tools

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class WakeLockStatus(
    val held: Boolean = false,
    val renewals: Int = 0,
    val ignoringBatteryOptimizations: Boolean = false,
    val lastRenewedAtMs: Long = 0L,
)

/**
 * PhoneGo v0.4.4+ dynamic WakeLock renewal engine for long undisturbed background tasks.
 * Rather than acquiring a single upfront wake lock that can expire mid-mission, Feri renews
 * the partial wake lock periodically while a task is actively monitored and releases cleanly
 * on completion, failure, or KILL.
 */
class TaskWakeLockManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val leaseDurationMs: Long = 120_000L,
    private val renewIntervalMs: Long = 45_000L,
) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var renewJob: Job? = null

    private val _status = MutableStateFlow(
        WakeLockStatus(ignoringBatteryOptimizations = isIgnoringBatteryOptimizations()),
    )
    val status: StateFlow<WakeLockStatus> = _status.asStateFlow()

    fun isIgnoringBatteryOptimizations(): Boolean = runCatching {
        powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun refreshBatteryStatus() {
        _status.value = _status.value.copy(
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(),
        )
    }

    @Synchronized
    fun beginActiveTaskLease() {
        refreshBatteryStatus()
        acquireOrRenewLocked()
        if (renewJob?.isActive == true) return
        renewJob = scope.launch {
            while (true) {
                delay(renewIntervalMs)
                acquireOrRenewLocked()
            }
        }
    }

    @Synchronized
    fun pulseRenew() {
        if (renewJob?.isActive == true) {
            acquireOrRenewLocked()
        }
    }

    @Synchronized
    fun releaseTaskLease() {
        renewJob?.cancel()
        renewJob = null
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
        _status.value = _status.value.copy(
            held = false,
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(),
        )
    }

    @Synchronized
    private fun acquireOrRenewLocked() {
        runCatching {
            val wl = wakeLock ?: powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "FeriHands::LongTaskWakeLock",
            ).apply {
                setReferenceCounted(false)
                wakeLock = this
            }
            wl.acquire(leaseDurationMs)
            _status.value = _status.value.copy(
                held = true,
                renewals = _status.value.renewals + 1,
                lastRenewedAtMs = System.currentTimeMillis(),
                ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(),
            )
        }
    }
}
