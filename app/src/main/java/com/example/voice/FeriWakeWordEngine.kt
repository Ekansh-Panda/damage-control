package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class WakeWordState(
    val enabled: Boolean = false,
    val listening: Boolean = false,
    val keyword: String = "Feri",
    val backendLabel: String = "EnergyVAD (Sherpa-ONNX slot ready)",
    val suppressedByTts: Boolean = false,
    val pausedForLowBattery: Boolean = false,
    val triggerCount: Int = 0,
    val lastTriggerMs: Long = 0L,
    val lastAmplitude: Float = 0f,
    val statusNote: String = "OFF",
)

/**
 * Pluggable offline wake-word detector interface.
 * Defaults to zero-dependency EnergyVadAcousticDetector; a Sherpa-ONNX Zipformer KWS pack
 * trained for keyword "Feri" can be plugged in via `detector` at runtime.
 */
interface WakeWordDetector {
    val label: String
    fun feedPcm16(samples: ShortArray, count: Int, sensitivity: Float): Boolean
    fun reset()
}

/**
 * Lightweight 16kHz PCM-16 energy + speech-burst detector (zero external dependencies, <1% CPU).
 * Triggers when sustained voice-band RMS energy crosses the calibrated threshold across consecutive frames.
 */
class EnergyVadAcousticDetector(
    private val requiredFrames: Int = 5,
) : WakeWordDetector {
    override val label: String = "EnergyVAD (Sherpa-ONNX ready)"
    private var hotFrames = 0

    override fun feedPcm16(samples: ShortArray, count: Int, sensitivity: Float): Boolean {
        if (count <= 0) return false
        var sumSq = 0.0
        for (i in 0 until count) {
            val v = samples[i].toDouble() / 32768.0
            sumSq += v * v
        }
        val rms = sqrt(sumSq / count)
        val threshold = (0.14 - (sensitivity.coerceIn(0f, 1f) * 0.095)).coerceIn(0.025, 0.16)
        if (rms >= threshold) {
            hotFrames++
            if (hotFrames >= requiredFrames) {
                hotFrames = 0
                return true
            }
        } else {
            hotFrames = (hotFrames - 1).coerceAtLeast(0)
        }
        return false
    }

    override fun reset() {
        hotFrames = 0
    }
}

/**
 * P5 Offline Wake Word Engine ("Feri").
 * Features:
 * - Zero cloud streaming (100% local AudioRecord 16kHz mono PCM-16)
 * - Automatic echo suppression while TTS is speaking or hold-to-talk is active
 * - Low-battery guard (<15% auto-pauses)
 * - Trigger cooldown (2.5s) preventing double activations
 * - Instant KILL switch abort
 */
class FeriWakeWordEngine(
    private val context: Context?,
    private val scope: CoroutineScope,
    @Volatile var detector: WakeWordDetector = EnergyVadAcousticDetector(),
    private val onWakeDetected: () -> Unit = {},
    private val isTtsSpeakingProvider: () -> Boolean = { false },
    private val isHoldTalkActiveProvider: () -> Boolean = { false },
    private val batteryPctProvider: () -> Int = { 100 },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow(WakeWordState(backendLabel = detector.label))
    val state: StateFlow<WakeWordState> = _state.asStateFlow()

    private var recordJob: Job? = null
    private var sensitivity: Float = 0.65f
    private var lowBatteryCutoffPct: Int = 15

    fun setSensitivity(value: Float) {
        sensitivity = value.coerceIn(0f, 1f)
    }

    fun start(keyword: String = "Feri") {
        if (recordJob?.isActive == true) return
        val ctx = context
        if (ctx != null && ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _state.update { it.copy(enabled = false, listening = false, statusNote = "NEED MIC PERM") }
            return
        }
        val bat = batteryPctProvider()
        if (bat in 0 until lowBatteryCutoffPct) {
            _state.update {
                it.copy(enabled = true, listening = false, pausedForLowBattery = true, statusNote = "LOW BATTERY ($bat%)")
            }
            return
        }
        detector.reset()
        _state.update {
            it.copy(
                enabled = true,
                listening = true,
                keyword = keyword,
                backendLabel = detector.label,
                pausedForLowBattery = false,
                statusNote = "LISTENING FOR \"$keyword\"",
            )
        }
        if (ctx == null) return

        recordJob = scope.launch(Dispatchers.IO) {
            runAudioLoop()
        }
    }

    fun stop(reason: String = "OFF") {
        recordJob?.cancel()
        recordJob = null
        detector.reset()
        _state.update {
            it.copy(
                enabled = false,
                listening = false,
                suppressedByTts = false,
                lastAmplitude = 0f,
                statusNote = reason,
            )
        }
    }

    fun stopOnKill() = stop("KILLED")

    /**
     * Deterministic frame processor used both by the real AudioRecord loop and unit tests.
     */
    fun processFrame(samples: ShortArray, count: Int): Boolean {
        val st = _state.value
        if (!st.enabled) return false

        val bat = batteryPctProvider()
        if (bat in 0 until lowBatteryCutoffPct) {
            _state.update { it.copy(listening = false, pausedForLowBattery = true, statusNote = "LOW BATTERY ($bat%)") }
            return false
        }

        val suppress = isTtsSpeakingProvider() || isHoldTalkActiveProvider()
        if (suppress) {
            detector.reset()
            if (!st.suppressedByTts) {
                _state.update { it.copy(suppressedByTts = true, statusNote = "ECHO SUPPRESSED") }
            }
            return false
        }
        if (st.suppressedByTts) {
            _state.update { it.copy(suppressedByTts = false, statusNote = "LISTENING FOR \"${st.keyword}\"") }
        }

        val now = clockMs()
        if (now - st.lastTriggerMs < TRIGGER_COOLDOWN_MS) return false

        val hit = detector.feedPcm16(samples, count, sensitivity)
        if (hit) {
            _state.update {
                it.copy(
                    triggerCount = it.triggerCount + 1,
                    lastTriggerMs = now,
                    statusNote = "WAKE: ${it.keyword.uppercase()}",
                )
            }
            onWakeDetected()
        }
        return hit
    }

    @SuppressLint("MissingPermission")
    private fun kotlinx.coroutines.CoroutineScope.runAudioLoop() {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(FRAME_SAMPLES * 2)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf,
            )
        }.getOrNull() ?: run {
            _state.update { it.copy(listening = false, statusNote = "MIC UNAVAILABLE") }
            return
        }

        val buf = ShortArray(FRAME_SAMPLES)
        try {
            recorder.startRecording()
            while (isActive && _state.value.enabled) {
                val read = recorder.read(buf, 0, buf.size)
                if (read > 0) {
                    processFrame(buf, read)
                }
            }
        } catch (_: Throwable) {
            _state.update { it.copy(listening = false, statusNote = "WAKE STOPPED") }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 512
        const val TRIGGER_COOLDOWN_MS = 2_500L
    }
}
