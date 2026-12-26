package com.example.core

const val MAX_SNAPSHOT_NODES = 150
const val MAX_LOG_ENTRIES = 50

data class NodeBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom

    fun area(): Long =
        (right - left).coerceAtLeast(0).toLong() * (bottom - top).coerceAtLeast(0).toLong()

    fun toCompactString(): String = "[$left,$top][$right,$bottom]"
}

data class UiNode(
    val index: Int,
    val text: String?,
    val contentDescription: String?,
    val viewId: String?,
    val className: String?,
    val bounds: NodeBounds,
    val clickable: Boolean,
    val editable: Boolean,
    val isPassword: Boolean,
    val scrollable: Boolean,
    val focused: Boolean = false,
) {
    val shortClassName: String
        get() = className?.substringAfterLast('.')?.ifBlank { className } ?: "Unknown"

    val displayLabel: String
        get() = when {
            !text.isNullOrBlank() -> text
            !contentDescription.isNullOrBlank() -> contentDescription
            !viewId.isNullOrBlank() -> viewId.substringAfterLast('/')
            else -> shortClassName
        }
}

data class ScreenSnapshot(
    val packageName: String,
    val nodes: List<UiNode>,
    val truncated: Boolean,
    val capturedAtMs: Long,
) {
    companion object {
        fun empty(packageName: String = ""): ScreenSnapshot = ScreenSnapshot(
            packageName = packageName,
            nodes = emptyList(),
            truncated = false,
            capturedAtMs = System.currentTimeMillis(),
        )
    }
}

sealed class HandResult {
    abstract val code: String
    abstract val detail: String?

    data class Ok(
        override val code: String = "ok",
        override val detail: String? = null,
    ) : HandResult()

    data class Err(
        override val code: String,
        override val detail: String? = null,
    ) : HandResult()

    val isSuccess: Boolean get() = this is Ok
}

sealed class HandCommand(
    val actionName: String,
    val summary: String,
) {
    data class TapText(val label: String) : HandCommand("tap_text", "tap_text(\"$label\")")
    data class TapXY(val x: Float, val y: Float) : HandCommand("tap_xy", "tap_xy(${x.toInt()}, ${y.toInt()})")
    data class Swipe(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val durationMs: Long,
    ) : HandCommand(
        "swipe",
        "swipe(${x1.toInt()},${y1.toInt()} -> ${x2.toInt()},${y2.toInt()}, ${durationMs}ms)",
    )

    data class TypeText(val text: String) : HandCommand("type", "type(\"${text.take(40)}\")")
    data object Back : HandCommand("back", "back()")
    data object Home : HandCommand("home", "home()")
    data class OpenApp(val packageName: String) : HandCommand("open_app", "open_app(\"$packageName\")")
    data class LongClickText(val label: String) : HandCommand("long_click", "long_click(\"$label\")")
    data class Scroll(val forward: Boolean) : HandCommand("scroll", "scroll(${if (forward) "down" else "up"})")
    data object OpenNotifications : HandCommand("open_notifications", "open_notifications()")
    data object LockScreen : HandCommand("lock_screen", "lock_screen()")

    val requiresSensitiveConfirmation: Boolean
        get() = when (this) {
            is TapText, is TapXY, is TypeText, is LongClickText -> true
            is Swipe, Back, Home, is OpenApp, is Scroll, OpenNotifications, LockScreen -> false
        }
}

data class ActionLogEntry(
    val id: Long,
    val timestampMs: Long,
    val mode: String,
    val command: String,
    val packageName: String?,
    val ok: Boolean,
    val resultCode: String,
    val detail: String? = null,
)

data class PendingConfirmation(
    val command: HandCommand,
    val packageName: String,
    val matchedPattern: String,
)
