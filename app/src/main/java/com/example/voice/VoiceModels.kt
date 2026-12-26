package com.example.voice

data class TtsLogEntry(
    val id: Long,
    val timestampMs: Long,
    val event: String, // "speak", "duck", "stop_kill", "voice_selected", "muted"
    val voiceName: String,
    val text: String,
)

enum class VoiceHoldPhase {
    IDLE,
    ARMING_250MS,
    RECORDING,
    SLIDE_SEND,
    SLIDE_CANCEL,
}

data class VoiceState(
    val enabled: Boolean = true,
    val demoMode: Boolean = true,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val holdPhase: VoiceHoldPhase = VoiceHoldPhase.IDLE,
    val recordingElapsedSec: Int = 0,
    val autoSendOnRelease: Boolean = true,
    val partialText: String = "",
    val micAmplitude: Float = 0f,
    val selectedVoiceName: String = "uninitialized",
    val selectedVoiceQuality: Int = 0,
    val selectedVoiceIsFemale: Boolean = true,
    val statusNote: String = "READY",
    val pitch: Float = 1.0f,
    val rate: Float = 1.05f,
    val ttsLog: List<TtsLogEntry> = emptyList(),
)

data class CandidateVoice(
    val name: String,
    val languageTag: String,
    val quality: Int,
    val isNetworkRequired: Boolean,
)

/**
 * Pure voice selection scorer — chooses the highest-quality device FEMALE voice
 * matching the target locale, preferring offline-local voices.
 * Device voices only; never cloning or celebrity voices.
 */
object FemaleVoiceSelector {

    private val femaleTokens = listOf(
        "female",
        "woman",
        "sfg",
        "sfb",
        "tpf",
        "tpc",
        "iol",
        "iob",
        "ena",
        "end",
        "samantha",
        "karen",
        "moira",
        "veena",
        "aria",
        "jenny",
        "f1",
        "f2",
        "f3",
        "-f",
        "_f",
    )

    private val maleTokens = listOf(
        "male",
        "man",
        "sfd",
        "iom",
        "tpd",
        "enc",
        "m1",
        "m2",
        "-m",
        "_m",
    )

    fun isLikelyFemale(voiceName: String): Boolean {
        val lower = voiceName.lowercase()
        val hasExplicitMale = maleTokens.any { lower.contains(it) } && !lower.contains("female")
        if (hasExplicitMale) return false
        return femaleTokens.any { lower.contains(it) }
    }

    fun selectBestFemaleVoice(
        candidates: List<CandidateVoice>,
        preferredLanguage: String,
    ): CandidateVoice? {
        if (candidates.isEmpty()) return null
        val prefLang = preferredLanguage.lowercase().substringBefore('-').substringBefore('_')
        return candidates.maxByOrNull { v ->
            val vLang = v.languageTag.lowercase().substringBefore('-').substringBefore('_')
            var score = v.quality * 10
            if (isLikelyFemale(v.name)) score += 10_000
            if (v.languageTag.equals(preferredLanguage, ignoreCase = true)) score += 2_000
            else if (vLang == prefLang) score += 1_000
            if (!v.isNetworkRequired) score += 250
            score
        }
    }
}
