package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.mind.FeriSettingsStore
import java.util.Locale
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * FeriVoice v0.4.8 — device-only hold-to-talk STT with PhoneGo v0.4.8 gesture semantics:
 * - 250ms arming delay threshold
 * - 60s max recording cap with live elapsed counter
 * - Slide up to send immediately / slide higher to cancel
 * - Optional auto-send on release toggle
 * - Auto-selected highest-quality FEMALE device TTS, ducking on listen, KILL instant silence.
 */
class FeriVoiceEngine(
    private val context: Context?,
    private val settingsStore: FeriSettingsStore?,
    private val scope: CoroutineScope,
    private val onPartialText: (String) -> Unit = {},
    private val onFinalUtterance: (String) -> Unit = {},
    private val onListeningChanged: (Boolean, Float) -> Unit = { _, _ -> },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow(
        VoiceState(
            enabled = settingsStore?.state?.value?.voiceEnabled ?: true,
            demoMode = settingsStore?.state?.value?.useDemoVoice ?: true,
            autoSendOnRelease = settingsStore?.state?.value?.autoSendOnRelease ?: true,
            selectedVoiceName = DEMO_FEMALE_VOICE,
            selectedVoiceQuality = Voice.QUALITY_HIGH,
            selectedVoiceIsFemale = true,
            pitch = settingsStore?.state?.value?.ttsPitch ?: 1.0f,
            rate = settingsStore?.state?.value?.ttsRate ?: 1.05f,
        ),
    )
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var armJob: Job? = null
    private var timerJob: Job? = null
    private var demoListenJob: Job? = null
    private var demoSpeakJob: Job? = null
    private var nextLogId = 1L
    private var demoPhraseIdx = 0

    private val demoPhrases = listOf(
        listOf("Check", "Check Wi-Fi", "Check Wi-Fi and open Clock"),
        listOf("Open", "Open Messages", "Open Messages and check reply"),
        listOf("Also", "Also toggle", "Also toggle the 07:00 alarm"),
    )

    fun initialize() {
        val cfg = settingsStore?.state?.value
        if (cfg != null) {
            _state.update {
                it.copy(
                    enabled = cfg.voiceEnabled,
                    demoMode = cfg.useDemoVoice,
                    autoSendOnRelease = cfg.autoSendOnRelease,
                    pitch = cfg.ttsPitch,
                    rate = cfg.ttsRate,
                )
            }
        }
        if (_state.value.demoMode || context == null) {
            recordTtsEvent("voice_selected", DEMO_FEMALE_VOICE, "Auto-selected local female demo voice")
            return
        }
        initAndroidTts(context)
    }

    fun syncFromSettings() {
        val cfg = settingsStore?.state?.value ?: return
        val wasDemo = _state.value.demoMode
        _state.update {
            it.copy(
                enabled = cfg.voiceEnabled,
                demoMode = cfg.useDemoVoice,
                autoSendOnRelease = cfg.autoSendOnRelease,
                pitch = cfg.ttsPitch,
                rate = cfg.ttsRate,
            )
        }
        if (!cfg.voiceEnabled) {
            stopImmediately("muted")
            return
        }
        if (wasDemo && !cfg.useDemoVoice && context != null && tts == null) {
            initAndroidTts(context)
        }
        if (!cfg.useDemoVoice && ttsReady) {
            tts?.setPitch(cfg.ttsPitch)
            tts?.setSpeechRate(cfg.ttsRate)
        }
    }

    /**
     * Begins v0.4.8 hold-to-talk with 250ms arming delay (use skipArmDelay=true for tests).
     */
    fun startHoldToTalk(skipArmDelay: Boolean = false) {
        if (!_state.value.enabled) {
            _state.update { it.copy(statusNote = "VOICE OFF") }
            return
        }
        armJob?.cancel()
        if (skipArmDelay) {
            beginRecordingInternal()
            return
        }
        _state.update { it.copy(holdPhase = VoiceHoldPhase.ARMING_250MS, statusNote = "HOLD...") }
        armJob = scope.launch {
            delay(ARM_DELAY_MS)
            beginRecordingInternal()
        }
    }

    fun updateSlideDragOffsetDp(dragUpDp: Float) {
        val current = _state.value
        if (!current.isListening) return
        val nextPhase = when {
            dragUpDp >= SLIDE_CANCEL_THRESHOLD_DP -> VoiceHoldPhase.SLIDE_CANCEL
            dragUpDp >= SLIDE_SEND_THRESHOLD_DP -> VoiceHoldPhase.SLIDE_SEND
            else -> VoiceHoldPhase.RECORDING
        }
        if (nextPhase != current.holdPhase) {
            _state.update { it.copy(holdPhase = nextPhase) }
        }
    }

    fun releaseHoldToTalk() {
        armJob?.cancel()
        armJob = null
        timerJob?.cancel()
        timerJob = null

        val snapshot = _state.value
        if (!snapshot.isListening) {
            _state.update { it.copy(holdPhase = VoiceHoldPhase.IDLE, statusNote = "READY") }
            return
        }
        val captured = snapshot.partialText.trim()
        val cancelled = snapshot.holdPhase == VoiceHoldPhase.SLIDE_CANCEL
        val forceSend = snapshot.holdPhase == VoiceHoldPhase.SLIDE_SEND
        val shouldSend = !cancelled && captured.isNotEmpty() && (forceSend || snapshot.autoSendOnRelease)

        demoListenJob?.cancel()
        demoListenJob = null
        if (!snapshot.demoMode && context != null) {
            if (cancelled) speechRecognizer?.cancel() else speechRecognizer?.stopListening()
        }

        _state.update {
            it.copy(
                isListening = false,
                holdPhase = VoiceHoldPhase.IDLE,
                recordingElapsedSec = 0,
                micAmplitude = 0f,
                statusNote = if (cancelled) "CANCELLED" else "READY",
            )
        }
        onListeningChanged(false, 0f)
        if (cancelled) {
            recordTtsEvent("cancelled", snapshot.selectedVoiceName, "Slide-up cancel gesture")
        } else if (shouldSend) {
            onFinalUtterance(captured)
        }
    }

    private fun beginRecordingInternal() {
        duckForListening()
        _state.update {
            it.copy(
                isListening = true,
                holdPhase = VoiceHoldPhase.RECORDING,
                recordingElapsedSec = 0,
                partialText = "",
                micAmplitude = 0.22f,
                statusNote = if (it.demoMode) "DEMO LISTENING" else "LISTENING",
            )
        }
        onListeningChanged(true, 0.22f)

        // Hard 60-second recording cap.
        timerJob?.cancel()
        timerJob = scope.launch {
            for (sec in 1..MAX_RECORD_SECONDS) {
                delay(1_000L)
                if (!_state.value.isListening) return@launch
                _state.update { it.copy(recordingElapsedSec = sec) }
            }
            if (_state.value.isListening) {
                releaseHoldToTalk()
            }
        }

        if (_state.value.demoMode || context == null) {
            startDemoRecognition()
        } else {
            startAndroidRecognition(context)
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!_state.value.enabled) {
            recordTtsEvent("muted", _state.value.selectedVoiceName, clean)
            return
        }
        if (_state.value.isListening) {
            recordTtsEvent("duck", _state.value.selectedVoiceName, "Ducked while listening: $clean")
            return
        }
        if (_state.value.demoMode || !ttsReady || tts == null) {
            demoSpeakJob?.cancel()
            _state.update { it.copy(isSpeaking = true, statusNote = "TTS DEMO") }
            recordTtsEvent("speak", _state.value.selectedVoiceName, clean)
            demoSpeakJob = scope.launch {
                delay(450L)
                _state.update { it.copy(isSpeaking = false, statusNote = "READY") }
            }
            return
        }
        val engine = tts ?: return
        engine.setPitch(_state.value.pitch)
        engine.setSpeechRate(_state.value.rate)
        _state.update { it.copy(isSpeaking = true, statusNote = "SPEAKING") }
        recordTtsEvent("speak", _state.value.selectedVoiceName, clean)
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "feri_utt_${nextLogId}")
    }

    fun duckForListening() {
        val wasSpeaking = _state.value.isSpeaking
        demoSpeakJob?.cancel()
        tts?.stop()
        if (wasSpeaking) {
            recordTtsEvent("duck", _state.value.selectedVoiceName, "Ducked TTS for microphone")
        }
        _state.update { it.copy(isSpeaking = false) }
    }

    fun stopImmediately(reason: String = "stop_kill") {
        armJob?.cancel()
        timerJob?.cancel()
        demoListenJob?.cancel()
        demoSpeakJob?.cancel()
        speechRecognizer?.cancel()
        tts?.stop()
        _state.update {
            it.copy(
                isListening = false,
                isSpeaking = false,
                holdPhase = VoiceHoldPhase.IDLE,
                recordingElapsedSec = 0,
                micAmplitude = 0f,
                statusNote = if (reason == "stop_kill") "SILENCED (KILL)" else "MUTED",
            )
        }
        onListeningChanged(false, 0f)
        recordTtsEvent(reason, _state.value.selectedVoiceName, "All voice I/O halted immediately")
    }

    fun release() {
        armJob?.cancel()
        timerJob?.cancel()
        demoListenJob?.cancel()
        demoSpeakJob?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }

    private fun startDemoRecognition() {
        demoListenJob?.cancel()
        val steps = demoPhrases[demoPhraseIdx % demoPhrases.size]
        demoPhraseIdx++
        demoListenJob = scope.launch {
            for (i in steps.indices) {
                val partial = steps[i]
                val amp = (0.35f + 0.55f * kotlin.math.abs(sin((i + 1) * 1.1f))).coerceIn(0.2f, 1.0f)
                _state.update { it.copy(partialText = partial, micAmplitude = amp) }
                onPartialText(partial)
                onListeningChanged(true, amp)
                delay(220L)
            }
            var tick = 0
            while (_state.value.isListening) {
                val amp = (0.30f + 0.45f * kotlin.math.abs(sin(tick * 0.55f))).coerceIn(0.18f, 0.92f)
                _state.update { it.copy(micAmplitude = amp) }
                onListeningChanged(true, amp)
                tick++
                delay(90L)
            }
        }
    }

    private fun startAndroidRecognition(ctx: Context) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            _state.update { it.copy(statusNote = "NO STT ENGINE -> DEMO") }
            startDemoRecognition()
            return
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(ctx)
            speechRecognizer?.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _state.update { it.copy(statusNote = "SPEAK NOW") }
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.12f, 1.0f)
                        _state.update { it.copy(micAmplitude = normalized) }
                        if (_state.value.isListening) onListeningChanged(true, normalized)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        _state.update {
                            it.copy(
                                isListening = false,
                                holdPhase = VoiceHoldPhase.IDLE,
                                micAmplitude = 0f,
                                statusNote = "STT ERR $error",
                            )
                        }
                        onListeningChanged(false, 0f)
                    }
                    override fun onResults(results: Bundle?) {
                        val best = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (best.isNotEmpty()) {
                            _state.update { it.copy(partialText = best) }
                            onPartialText(best)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            _state.update { it.copy(partialText = partial) }
                            onPartialText(partial)
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                },
            )
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        speechRecognizer?.startListening(intent)
    }

    private fun initAndroidTts(ctx: Context) {
        tts = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                val engine = tts ?: return@TextToSpeech
                val localeTag = Locale.getDefault().toLanguageTag()
                val availableVoices = engine.voices?.toList().orEmpty()
                val candidates = availableVoices.map { v ->
                    CandidateVoice(v.name, v.locale?.toLanguageTag().orEmpty(), v.quality, v.isNetworkConnectionRequired)
                }
                val best = FemaleVoiceSelector.selectBestFemaleVoice(candidates, localeTag)
                val chosenObj = availableVoices.firstOrNull { it.name == best?.name }
                if (chosenObj != null) engine.voice = chosenObj else engine.language = Locale.getDefault()
                engine.setPitch(_state.value.pitch)
                engine.setSpeechRate(_state.value.rate)
                engine.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            _state.update { it.copy(isSpeaking = false, statusNote = "READY") }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _state.update { it.copy(isSpeaking = false, statusNote = "TTS ERR") }
                        }
                    },
                )
                val selectedName = chosenObj?.name ?: "device-default"
                _state.update {
                    it.copy(
                        selectedVoiceName = selectedName,
                        selectedVoiceQuality = chosenObj?.quality ?: 0,
                        selectedVoiceIsFemale = FemaleVoiceSelector.isLikelyFemale(selectedName),
                        statusNote = "READY",
                    )
                }
                recordTtsEvent("voice_selected", selectedName, "Auto-selected device female voice")
            } else {
                ttsReady = false
                _state.update { it.copy(statusNote = "TTS UNAVAILABLE") }
            }
        }
    }

    private fun recordTtsEvent(event: String, voiceName: String, text: String) {
        val entry = TtsLogEntry(nextLogId++, clockMs(), event, voiceName, text)
        _state.update { it.copy(ttsLog = (listOf(entry) + it.ttsLog).take(30)) }
    }

    companion object {
        const val DEMO_FEMALE_VOICE = "en-US-female-demo-local"
        const val ARM_DELAY_MS = 250L
        const val MAX_RECORD_SECONDS = 60
        const val SLIDE_SEND_THRESHOLD_DP = 72f
        const val SLIDE_CANCEL_THRESHOLD_DP = 148f
    }
}
