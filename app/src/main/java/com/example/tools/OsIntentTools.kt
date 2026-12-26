package com.example.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import com.example.core.HandResult

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
)

/**
 * Zero-tap rootless Android OS tools executed via standard Intents, ClipboardManager,
 * and PackageManager without needing accessibility clicks or root.
 */
class OsIntentTools(private val context: Context) {

    fun setAlarm(hour: Int, minute: Int, label: String): HandResult = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        HandResult.Ok("ok", "Alarm set %02d:%02d (%s)".format(hour, minute, label))
    }.getOrElse {
        HandResult.Err("intent_failed", it.message ?: "Unable to set alarm")
    }

    fun startTimer(seconds: Int, label: String): HandResult = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        HandResult.Ok("ok", "Timer ${seconds}s ($label)")
    }.getOrElse {
        HandResult.Err("intent_failed", it.message ?: "Unable to start timer")
    }

    fun openUrl(url: String): HandResult = runCatching {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        HandResult.Ok("ok", "Opened $normalized")
    }.getOrElse {
        HandResult.Err("intent_failed", it.message ?: "Unable to open URL")
    }

    fun writeClipboard(text: String): HandResult = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Feri", text))
        HandResult.Ok("ok", "Copied ${text.length} char(s) to clipboard")
    }.getOrElse {
        HandResult.Err("clipboard_failed", it.message ?: "Clipboard write failed")
    }

    fun readClipboard(): String? = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()

    fun listInstalledLauncherApps(): List<InstalledAppInfo> = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { info ->
                InstalledAppInfo(
                    label = info.loadLabel(pm).toString(),
                    packageName = info.activityInfo.packageName,
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())

    fun openSettingsPanel(action: String) {
        runCatching {
            val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(intent)
        }
    }

    fun openOverlayPermissionSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(intent)
        }
    }

    fun openNotificationListenerSettings() {
        openSettingsPanel(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    fun openDeveloperSettings() {
        openSettingsPanel(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    }
}
