package com.example.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.view.Display
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VirtualDisplayStatus(
    val active: Boolean = false,
    val displayId: Int = Display.DEFAULT_DISPLAY,
    val width: Int = 720,
    val height: Int = 1600,
    val densityDpi: Int = 320,
    val fallbackToMain: Boolean = true,
    val lastError: String = "",
) {
    val label: String
        get() = when {
            active && displayId != Display.DEFAULT_DISPLAY -> "VD #$displayId (${width}x$height)"
            lastError.isNotBlank() -> "MAIN FALLBACK ($lastError)"
            else -> "MAIN DISPLAY (0)"
        }
}

/**
 * P4 Virtual Display Controller.
 * Creates an isolated headless VirtualDisplay backed by an ImageReader surface so Feri can
 * drive background apps via Shizuku (`am start --display`, `input -d`) and observe them
 * via `windowsOnAllDisplays` + frame capture without hijacking your foreground screen.
 * Cleanly falls back to display 0 whenever Shizuku is offline or an OEM blocks virtual displays.
 */
class VirtualDisplayController(
    private val context: Context?,
    private val shizukuBridge: ShizukuBridge,
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val _status = MutableStateFlow(VirtualDisplayStatus())
    val status: StateFlow<VirtualDisplayStatus> = _status.asStateFlow()

    @Synchronized
    fun createOrReuse(
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT,
        densityDpi: Int = DEFAULT_DPI,
    ): VirtualDisplayStatus {
        val current = _status.value
        if (current.active && virtualDisplay != null) return current

        val ctx = context ?: return fallback("no_context")
        val shizuku = shizukuBridge.status.value
        if (!shizuku.binderAlive || !shizuku.permissionGranted) {
            return fallback("shizuku_required")
        }

        return runCatching {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
            val vd = dm.createVirtualDisplay(
                "FeriHandsAgentVD",
                width,
                height,
                densityDpi,
                reader.surface,
                flags,
            ) ?: run {
                reader.close()
                return@runCatching fallback("vd_create_null")
            }

            imageReader = reader
            virtualDisplay = vd
            val id = vd.display?.displayId ?: Display.DEFAULT_DISPLAY
            VirtualDisplayStatus(
                active = id != Display.DEFAULT_DISPLAY,
                displayId = id,
                width = width,
                height = height,
                densityDpi = densityDpi,
                fallbackToMain = id == Display.DEFAULT_DISPLAY,
                lastError = "",
            ).also { _status.value = it }
        }.getOrElse { e ->
            release()
            fallback(e.message?.take(48) ?: "vd_rejected")
        }
    }

    @Synchronized
    fun captureFrameBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val plane = image.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val padded = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888,
            )
            padded.copyPixelsFromBuffer(buffer)
            if (rowPadding == 0) {
                padded
            } else {
                Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
            }
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }
    }

    suspend fun launchComponent(component: String): ShellResult {
        val id = _status.value.displayId
        val argv = ShizukuCommandAllowlist.buildStartOnDisplay(id, component)
            ?: return ShellResult(false, -1, "", "invalid_component_or_display")
        return shizukuBridge.execAllowlisted(argv)
    }

    suspend fun tap(x: Float, y: Float): ShellResult {
        val id = _status.value.displayId
        val argv = ShizukuCommandAllowlist.buildTapOnDisplay(id, x, y)
            ?: return ShellResult(false, -1, "", "invalid_tap")
        return shizukuBridge.execAllowlisted(argv)
    }

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): ShellResult {
        val id = _status.value.displayId
        val argv = ShizukuCommandAllowlist.buildSwipeOnDisplay(id, x1, y1, x2, y2, durationMs)
            ?: return ShellResult(false, -1, "", "invalid_swipe")
        return shizukuBridge.execAllowlisted(argv)
    }

    suspend fun keyEvent(keyCode: Int): ShellResult {
        val id = _status.value.displayId
        val argv = ShizukuCommandAllowlist.buildKeyEventOnDisplay(id, keyCode)
            ?: return ShellResult(false, -1, "", "invalid_key")
        return shizukuBridge.execAllowlisted(argv)
    }

    suspend fun moveTaskToMainDisplay(taskId: Int): ShellResult {
        val argv = ShizukuCommandAllowlist.buildMoveTaskToDisplay(taskId, Display.DEFAULT_DISPLAY)
            ?: return ShellResult(false, -1, "", "invalid_task")
        return shizukuBridge.execAllowlisted(argv)
    }

    @Synchronized
    fun release() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        virtualDisplay = null
        imageReader = null
        _status.value = VirtualDisplayStatus()
    }

    private fun fallback(reason: String): VirtualDisplayStatus = VirtualDisplayStatus(
        active = false,
        displayId = Display.DEFAULT_DISPLAY,
        fallbackToMain = true,
        lastError = reason,
    ).also { _status.value = it }

    companion object {
        const val DEFAULT_WIDTH = 720
        const val DEFAULT_HEIGHT = 1600
        const val DEFAULT_DPI = 320
    }
}
