package com.example.tools

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import com.example.core.HandResult
import com.example.core.SafetyPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CapturedNotification(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
    val canReply: Boolean,
    val isDemo: Boolean = false,
)

/**
 * Rootless NotificationListenerService bridge capturing incoming notifications
 * and supporting guarded inline replies via RemoteInput.
 * Includes seeded Demo notifications so emulator flows work with zero permissions.
 */
class FeriNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val n = sbn.notification ?: return
        val extras = n.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && body.isBlank()) return

        val replyAction = findReplyAction(n)
        if (replyAction != null) {
            replyActions[sbn.key] = replyAction
        }
        val item = CapturedNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            title = title,
            text = body,
            timestampMs = sbn.postTime,
            canReply = replyAction != null,
        )
        _notifications.update { list ->
            (listOf(item) + list.filterNot { it.key == item.key }).take(MAX_CAPTURED_NOTIFICATIONS)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        replyActions.remove(sbn.key)
    }

    private fun findReplyAction(notification: Notification): Notification.Action? =
        notification.actions?.firstOrNull { action ->
            action.remoteInputs?.isNotEmpty() == true
        }

    companion object {
        private const val MAX_CAPTURED_NOTIFICATIONS = 30
        private val replyActions = mutableMapOf<String, Notification.Action>()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _notifications = MutableStateFlow(demoNotifications())
        val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, FeriNotificationListener::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(flat)
            while (splitter.hasNext()) {
                if (ComponentName.unflattenFromString(splitter.next()) == expected) return true
            }
            return false
        }

        fun sendInlineReply(
            context: Context,
            notification: CapturedNotification,
            replyText: String,
            sensitivePatterns: Collection<String>,
            confirmedByUser: Boolean = false,
        ): HandResult {
            val clean = replyText.trim()
            if (clean.isEmpty()) return HandResult.Err("empty_reply", "Reply text is blank")
            if (!confirmedByUser) {
                val matched = SafetyPolicy.matchSensitivePattern(notification.packageName, sensitivePatterns)
                if (matched != null) {
                    return HandResult.Err("confirm_required", "Protected package \"${notification.packageName}\" ($matched)")
                }
            }
            if (notification.isDemo) {
                _notifications.update { list ->
                    list.map {
                        if (it.key == notification.key) it.copy(text = "Replied: \"$clean\"") else it
                    }
                }
                return HandResult.Ok("ok", "Demo reply sent to ${notification.title}")
            }
            val action = replyActions[notification.key]
                ?: return HandResult.Err("no_reply_action", "Notification has no inline reply action")
            val remoteInput = action.remoteInputs?.firstOrNull()
                ?: return HandResult.Err("no_remote_input", "Missing RemoteInput")
            return runCatching {
                val intent = Intent()
                val bundle = Bundle().apply { putCharSequence(remoteInput.resultKey, clean) }
                RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
                action.actionIntent.send(context, 0, intent)
                HandResult.Ok("ok", "Replied to ${notification.title}")
            }.getOrElse {
                HandResult.Err("reply_failed", it.message ?: "Failed to send reply")
            }
        }

        fun clearInbox() {
            _notifications.value = emptyList()
        }

        fun seedDemoInbox() {
            _notifications.value = demoNotifications()
        }

        private fun demoNotifications(): List<CapturedNotification> = listOf(
            CapturedNotification(
                key = "demo_msg_1",
                packageName = "com.google.android.apps.messaging",
                title = "Maya",
                text = "Dinner at 7 tonight?",
                timestampMs = System.currentTimeMillis() - 120_000L,
                canReply = true,
                isDemo = true,
            ),
            CapturedNotification(
                key = "demo_cal_1",
                packageName = "com.google.android.calendar",
                title = "Design Review",
                text = "Starts in 25 minutes",
                timestampMs = System.currentTimeMillis() - 480_000L,
                canReply = false,
                isDemo = true,
            ),
            CapturedNotification(
                key = "demo_clk_1",
                packageName = "com.google.android.deskclock",
                title = "Upcoming Alarm",
                text = "07:00 Weekday",
                timestampMs = System.currentTimeMillis() - 900_000L,
                canReply = false,
                isDemo = true,
            ),
        )
    }
}
