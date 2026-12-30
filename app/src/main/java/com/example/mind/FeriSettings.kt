package com.example.mind

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FeriSettingsSnapshot(
    val providerId: String = "gemini",
    val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
    val modelId: String = DEFAULT_MODEL_ID,
    val visionModelId: String = DEFAULT_MODEL_ID,
    val visionEnabled: Boolean = false,
    val maxRounds: Int = DEFAULT_MAX_ROUNDS,
    val maxDurationMinutes: Int = DEFAULT_MAX_MINUTES,
    val hasApiKey: Boolean = false,
    val keystoreHardwareReady: Boolean = false,
    val useDemoModel: Boolean = false,
    val hudLiteMode: Boolean = false,
    val voiceEnabled: Boolean = true,
    val useDemoVoice: Boolean = false,
    val autoSendOnRelease: Boolean = true,
    val bubbleEnabled: Boolean = true,
    val shizukuEnabled: Boolean = false,
    val compressedDslEnabled: Boolean = true,
    val virtualDisplayEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val ttsPitch: Float = 1.0f,
    val ttsRate: Float = 1.05f,
)

const val DEFAULT_MODEL_ID = "gemini-2.5-flash"
const val DEFAULT_MAX_ROUNDS = 35
const val DEFAULT_MAX_MINUTES = 10

/**
 * App-private settings backed by hardware Keystore-encrypted KeystoreVault.
 * Secrets are NEVER exposed in StateFlow snapshots, UI strings, URLs, or logs.
 */
class FeriSettingsStore(context: Context) {

    private val settingsPrefs: SharedPreferences =
        context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)

    private val secretPrefs: SharedPreferences =
        context.getSharedPreferences(PREFS_SECRETS, Context.MODE_PRIVATE)

    val vault = KeystoreVault(secretPrefs)

    private val _state = MutableStateFlow(loadSnapshot())
    val state: StateFlow<FeriSettingsSnapshot> = _state.asStateFlow()

    private fun loadSnapshot(): FeriSettingsSnapshot {
        val providerId = settingsPrefs.getString(KEY_PROVIDER_ID, "gemini") ?: "gemini"
        val preset = ProviderCatalog.byId(providerId)
        val modelId = settingsPrefs.getString(KEY_MODEL_ID, preset.defaultTextModel)
            ?.ifBlank { preset.defaultTextModel } ?: preset.defaultTextModel
        val visionModel = settingsPrefs.getString(KEY_VISION_MODEL_ID, preset.defaultVisionModel)
            ?.ifBlank { preset.defaultVisionModel } ?: preset.defaultVisionModel
        val baseUrl = settingsPrefs.getString(KEY_BASE_URL, preset.baseUrl)
            ?.ifBlank { preset.baseUrl } ?: preset.baseUrl
        return FeriSettingsSnapshot(
            providerId = preset.id,
            baseUrl = baseUrl,
            modelId = modelId,
            visionModelId = visionModel,
            visionEnabled = settingsPrefs.getBoolean(KEY_VISION_ENABLED, false),
            maxRounds = settingsPrefs.getInt(KEY_MAX_ROUNDS, DEFAULT_MAX_ROUNDS).coerceIn(1, 200),
            maxDurationMinutes = settingsPrefs.getInt(KEY_MAX_MINUTES, DEFAULT_MAX_MINUTES).coerceIn(1, 60),
            hasApiKey = vault.hasSecret(preset.id),
            keystoreHardwareReady = vault.isHardwareBackedAvailable,
            useDemoModel = settingsPrefs.getBoolean(KEY_USE_DEMO_MODEL, false),
            hudLiteMode = settingsPrefs.getBoolean(KEY_HUD_LITE_MODE, false),
            voiceEnabled = settingsPrefs.getBoolean(KEY_VOICE_ENABLED, true),
            useDemoVoice = settingsPrefs.getBoolean(KEY_USE_DEMO_VOICE, false),
            autoSendOnRelease = settingsPrefs.getBoolean(KEY_AUTO_SEND_VOICE, true),
            bubbleEnabled = settingsPrefs.getBoolean(KEY_BUBBLE_ENABLED, true),
            shizukuEnabled = settingsPrefs.getBoolean(KEY_SHIZUKU_ENABLED, false),
            compressedDslEnabled = settingsPrefs.getBoolean(KEY_COMPRESSED_DSL, true),
            virtualDisplayEnabled = settingsPrefs.getBoolean(KEY_VIRTUAL_DISPLAY, false),
            wakeWordEnabled = settingsPrefs.getBoolean(KEY_WAKE_WORD, false),
            ttsPitch = settingsPrefs.getFloat(KEY_TTS_PITCH, 1.0f).coerceIn(0.6f, 1.5f),
            ttsRate = settingsPrefs.getFloat(KEY_TTS_RATE, 1.05f).coerceIn(0.5f, 1.8f),
        )
    }

    fun selectProvider(providerId: String) {
        val preset = ProviderCatalog.byId(providerId)
        settingsPrefs.edit()
            .putString(KEY_PROVIDER_ID, preset.id)
            .putString(KEY_BASE_URL, preset.baseUrl)
            .putString(KEY_MODEL_ID, preset.defaultTextModel)
            .putString(KEY_VISION_MODEL_ID, preset.defaultVisionModel)
            .apply()
        _state.value = loadSnapshot()
    }

    fun setBaseUrl(url: String) {
        val clean = url.trim().ifBlank { ProviderCatalog.byId(_state.value.providerId).baseUrl }
        settingsPrefs.edit().putString(KEY_BASE_URL, clean).apply()
        _state.value = loadSnapshot()
    }

    fun saveApiKey(rawKey: String, providerId: String = _state.value.providerId) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) return
        vault.putSecret(providerId, cleaned)
        settingsPrefs.edit().putBoolean(KEY_USE_DEMO_MODEL, false).apply()
        _state.value = loadSnapshot()
    }

    fun clearApiKey(providerId: String = _state.value.providerId) {
        vault.removeSecret(providerId)
        _state.value = loadSnapshot()
    }

    fun readApiKeyInternal(providerId: String = _state.value.providerId): String? =
        vault.getSecret(providerId)

    fun redactSecret(input: String): String =
        vault.redactAllKnownSecrets(input, ProviderCatalog.presets.map { it.id })

    fun setModelId(modelId: String) {
        val preset = ProviderCatalog.byId(_state.value.providerId)
        val clean = modelId.trim().ifBlank { preset.defaultTextModel }
        settingsPrefs.edit().putString(KEY_MODEL_ID, clean).apply()
        _state.value = loadSnapshot()
    }

    fun setVisionModelId(modelId: String) {
        val preset = ProviderCatalog.byId(_state.value.providerId)
        val clean = modelId.trim().ifBlank { preset.defaultVisionModel }
        settingsPrefs.edit().putString(KEY_VISION_MODEL_ID, clean).apply()
        _state.value = loadSnapshot()
    }

    fun setVisionEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_VISION_ENABLED, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setMaxRounds(rounds: Int) {
        settingsPrefs.edit().putInt(KEY_MAX_ROUNDS, rounds.coerceIn(1, 200)).apply()
        _state.value = loadSnapshot()
    }

    fun setUseDemoModel(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_USE_DEMO_MODEL, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setHudLiteMode(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_HUD_LITE_MODE, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setVoiceEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_VOICE_ENABLED, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setUseDemoVoice(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_USE_DEMO_VOICE, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setAutoSendOnRelease(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_AUTO_SEND_VOICE, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setBubbleEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_BUBBLE_ENABLED, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setShizukuEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_SHIZUKU_ENABLED, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setCompressedDslEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_COMPRESSED_DSL, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setVirtualDisplayEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_VIRTUAL_DISPLAY, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_WAKE_WORD, enabled).apply()
        _state.value = loadSnapshot()
    }

    fun setTtsPitch(pitch: Float) {
        settingsPrefs.edit().putFloat(KEY_TTS_PITCH, pitch.coerceIn(0.6f, 1.5f)).apply()
        _state.value = loadSnapshot()
    }

    fun setTtsRate(rate: Float) {
        settingsPrefs.edit().putFloat(KEY_TTS_RATE, rate.coerceIn(0.5f, 1.8f)).apply()
        _state.value = loadSnapshot()
    }

    companion object {
        const val PREFS_SETTINGS = "ferimind_settings"
        const val PREFS_SECRETS = "ferimind_secrets"
        private const val KEY_PROVIDER_ID = "provider_id"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL_ID = "model_id"
        private const val KEY_VISION_MODEL_ID = "vision_model_id"
        private const val KEY_VISION_ENABLED = "vision_enabled"
        private const val KEY_MAX_ROUNDS = "max_rounds"
        private const val KEY_MAX_MINUTES = "max_minutes"
        private const val KEY_USE_DEMO_MODEL = "use_demo_model"
        private const val KEY_HUD_LITE_MODE = "hud_lite_mode"
        private const val KEY_VOICE_ENABLED = "voice_enabled"
        private const val KEY_USE_DEMO_VOICE = "use_demo_voice"
        private const val KEY_AUTO_SEND_VOICE = "auto_send_voice"
        private const val KEY_BUBBLE_ENABLED = "bubble_enabled"
        private const val KEY_SHIZUKU_ENABLED = "shizuku_enabled"
        private const val KEY_COMPRESSED_DSL = "compressed_dsl_enabled"
        private const val KEY_VIRTUAL_DISPLAY = "virtual_display_enabled"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
        private const val KEY_TTS_PITCH = "tts_pitch"
        private const val KEY_TTS_RATE = "tts_rate"
    }
}
