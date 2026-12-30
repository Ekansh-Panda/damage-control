package com.example.vision

import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import com.example.core.NodeBounds
import com.example.core.SafetyPolicy
import com.example.core.ScreenSnapshot
import com.example.core.UiNode
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Vision representation produced by the local T2 OCR / T3 Cloud Vision pipeline.
 */
data class OcrElement(
    val text: String,
    val bounds: NodeBounds,
    val confidence: Float = 1.0f,
)

data class VisionFrame(
    val width: Int,
    val height: Int,
    val imageBase64: String?,
    val mimeType: String,
    val frameHash: Long,
    val byteSize: Int,
    val capturedAtMs: Long,
    val ocrElements: List<OcrElement> = emptyList(),
    val blockedReason: String? = null,
) {
    val isBlocked: Boolean get() = !blockedReason.isNullOrBlank()
}

/**
 * Pluggable on-device OCR engine (0 cloud tokens).
 * Hosts can register an ML Kit / Tesseract implementation at runtime without inflating the core APK.
 */
fun interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap): List<OcrElement>
}

object NoOpOcrEngine : OcrEngine {
    override suspend fun recognize(bitmap: Bitmap): List<OcrElement> = emptyList()
}

/**
 * Hard privacy guard preventing screenshots of password screens or protected packages
 * from ever leaving the device.
 */
object VisionSafetyGate {
    fun blockReason(
        snapshot: ScreenSnapshot,
        sensitivePatterns: List<String>,
        allowImages: Boolean,
    ): String? {
        if (!allowImages) return "vision_disabled"
        if (snapshot.nodes.any { it.isPassword }) return "password_screen_blocked"
        val matched = SafetyPolicy.matchSensitivePattern(snapshot.packageName, sensitivePatterns)
        if (matched != null) return "sensitive_package_blocked:$matched"
        return null
    }

    /**
     * Returns true when an accessibility tree looks too sparse to navigate without vision
     * (e.g., games, custom Canvas, WebView without ARIA labels).
     */
    fun needsVisionFallback(snapshot: ScreenSnapshot, consecutiveFailures: Int): Boolean {
        if (consecutiveFailures >= 2) return true
        val meaningful = snapshot.nodes.count { n ->
            !n.text.isNullOrBlank() || !n.contentDescription.isNullOrBlank() || n.clickable || n.editable
        }
        return snapshot.nodes.isEmpty() || meaningful <= 2
    }
}

/**
 * Fast perceptual/grid frame-difference gate so unchanged screens never burn OCR or vision tokens.
 */
class FrameDiffGate(private val minBitDiff: Int = 4) {
    private var lastHash: Long? = null

    fun hasChanged(newHash: Long): Boolean {
        val prev = lastHash
        lastHash = newHash
        if (prev == null) return true
        val diffBits = java.lang.Long.bitCount(prev xor newHash)
        return diffBits >= minBitDiff
    }

    fun reset() {
        lastHash = null
    }

    companion object {
        /**
         * Computes a 64-bit difference hash (dHash) over a 9x8 grayscale grid.
         */
        fun computeDHash(lumaGrid9x8: IntArray): Long {
            require(lumaGrid9x8.size >= 72) { "Expected 9x8 = 72 luma samples" }
            var hash = 0L
            var bit = 0
            for (y in 0 until 8) {
                val row = y * 9
                for (x in 0 until 8) {
                    if (lumaGrid9x8[row + x] > lumaGrid9x8[row + x + 1]) {
                        hash = hash or (1L shl bit)
                    }
                    bit++
                }
            }
            return hash
        }

        fun computeBitmapDHash(bitmap: Bitmap): Long {
            val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            val luma = IntArray(72)
            for (y in 0 until 8) {
                for (x in 0 until 9) {
                    val c = scaled.getPixel(x, y)
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    luma[y * 9 + x] = (r * 299 + g * 587 + b * 114) / 1000
                }
            }
            if (scaled !== bitmap) scaled.recycle()
            return computeDHash(luma)
        }
    }
}

/**
 * Compresses screenshots into tiny WebP payloads (max 768px longest side, Q=65)
 * to keep T3 cloud vision requests around ~250-600 image tokens instead of 2000+.
 */
object VisionCompressor {
    const val MAX_LONG_EDGE_PX = 768
    const val WEBP_QUALITY = 65

    fun compressToWebpBase64(bitmap: Bitmap, maxLongEdge: Int = MAX_LONG_EDGE_PX): Pair<String, Int> {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val scale = if (max(w, h) > maxLongEdge) maxLongEdge.toFloat() / max(w, h).toFloat() else 1f
        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
        val targetH = (h * scale).roundToInt().coerceAtLeast(1)
        val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, targetW, targetH, true) else bitmap

        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
        resized.compress(fmt, WEBP_QUALITY, out)
        if (resized !== bitmap) resized.recycle()

        val bytes = out.toByteArray()
        return Base64.encodeToString(bytes, Base64.NO_WRAP) to bytes.size
    }

    /**
     * Fuses OCR elements into an existing ScreenSnapshot without duplicating nodes that already have matching text.
     */
    fun fuseOcrIntoSnapshot(snapshot: ScreenSnapshot, ocrElements: List<OcrElement>): ScreenSnapshot {
        if (ocrElements.isEmpty()) return snapshot
        val existingLabels = snapshot.nodes.mapNotNull { it.text?.trim()?.lowercase() }.toMutableSet()
        val extraNodes = mutableListOf<UiNode>()
        var nextIndex = snapshot.nodes.size
        for (el in ocrElements) {
            val clean = el.text.trim()
            if (clean.isEmpty()) continue
            val key = clean.lowercase()
            if (key in existingLabels) continue
            existingLabels.add(key)
            val area = el.bounds.area()
            val clickableGuess = area in 400L..450_000L && abs(el.bounds.bottom - el.bounds.top) >= 16
            extraNodes.add(
                UiNode(
                    index = nextIndex++,
                    text = clean,
                    contentDescription = "ocr",
                    viewId = null,
                    className = "OcrText",
                    bounds = el.bounds,
                    clickable = clickableGuess,
                    editable = false,
                    isPassword = false,
                    scrollable = false,
                ),
            )
        }
        return if (extraNodes.isEmpty()) snapshot else snapshot.copy(nodes = snapshot.nodes + extraNodes)
    }
}

/**
 * Coordinates the T2 local OCR + T3 WebP cloud vision fallback pipeline.
 */
class FeriVisionEngine(
    @Volatile var ocrEngine: OcrEngine = NoOpOcrEngine,
    private val frameDiffGate: FrameDiffGate = FrameDiffGate(),
) {
    fun resetGate() {
        frameDiffGate.reset()
    }

    suspend fun prepareVisionFrame(
        bitmap: Bitmap?,
        snapshot: ScreenSnapshot,
        sensitivePatterns: List<String>,
        allowImages: Boolean,
        includeEncodedImage: Boolean,
        forceRefresh: Boolean = false,
    ): VisionFrame {
        val now = System.currentTimeMillis()
        val blocked = VisionSafetyGate.blockReason(snapshot, sensitivePatterns, allowImages)
        if (blocked != null) {
            return VisionFrame(0, 0, null, "image/webp", 0L, 0, now, emptyList(), blockedReason = blocked)
        }
        if (bitmap == null) {
            return VisionFrame(0, 0, null, "image/webp", 0L, 0, now, emptyList(), blockedReason = "no_bitmap")
        }
        val hash = FrameDiffGate.computeBitmapDHash(bitmap)
        if (!forceRefresh && !frameDiffGate.hasChanged(hash)) {
            return VisionFrame(bitmap.width, bitmap.height, null, "image/webp", hash, 0, now, emptyList(), blockedReason = "unchanged_frame")
        }
        val ocr = runCatching { ocrEngine.recognize(bitmap) }.getOrDefault(emptyList())
        if (!includeEncodedImage) {
            return VisionFrame(bitmap.width, bitmap.height, null, "image/webp", hash, 0, now, ocr, blockedReason = null)
        }
        val (b64, size) = VisionCompressor.compressToWebpBase64(bitmap)
        return VisionFrame(bitmap.width, bitmap.height, b64, "image/webp", hash, size, now, ocr, blockedReason = null)
    }
}
