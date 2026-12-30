package com.example.mind

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class ApiFormat {
    GEMINI,
    OPENAI_COMPATIBLE,
    ANTHROPIC,
}

data class ModelProviderPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultTextModel: String,
    val defaultVisionModel: String,
    val apiFormat: ApiFormat,
    val requiresKey: Boolean = true,
)

data class ConnectionTestResult(
    val ok: Boolean,
    val providerLabel: String,
    val statusCode: Int,
    val latencyMs: Long,
    val message: String,
)

object ProviderCatalog {
    val presets: List<ModelProviderPreset> = listOf(
        ModelProviderPreset(
            id = "gemini",
            label = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            defaultTextModel = "gemini-2.5-flash",
            defaultVisionModel = "gemini-2.5-flash",
            apiFormat = ApiFormat.GEMINI,
        ),
        ModelProviderPreset(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultTextModel = "gpt-4.1-mini",
            defaultVisionModel = "gpt-4.1-mini",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "deepseek",
            label = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultTextModel = "deepseek-chat",
            defaultVisionModel = "deepseek-chat",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "anthropic",
            label = "Anthropic",
            baseUrl = "https://api.anthropic.com/v1",
            defaultTextModel = "claude-3-7-sonnet-latest",
            defaultVisionModel = "claude-3-7-sonnet-latest",
            apiFormat = ApiFormat.ANTHROPIC,
        ),
        ModelProviderPreset(
            id = "openrouter",
            label = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultTextModel = "google/gemini-2.5-flash",
            defaultVisionModel = "google/gemini-2.5-flash",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "zhipu",
            label = "Zhipu GLM",
            baseUrl = "https://open.bigmodel.cn/api/paas/v4",
            defaultTextModel = "glm-4-flash",
            defaultVisionModel = "glm-4v-flash",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "bailian",
            label = "Alibaba Bailian",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultTextModel = "qwen-plus",
            defaultVisionModel = "qwen-vl-plus",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "siliconflow",
            label = "SiliconFlow",
            baseUrl = "https://api.siliconflow.cn/v1",
            defaultTextModel = "Qwen/Qwen2.5-72B-Instruct",
            defaultVisionModel = "Qwen/Qwen2.5-VL-72B-Instruct",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "moonshot",
            label = "Moonshot Kimi",
            baseUrl = "https://api.moonshot.cn/v1",
            defaultTextModel = "moonshot-v1-8k",
            defaultVisionModel = "moonshot-v1-8k-vision-preview",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
        ModelProviderPreset(
            id = "local",
            label = "Local / Ollama",
            baseUrl = "http://127.0.0.1:11434/v1",
            defaultTextModel = "qwen2.5:7b",
            defaultVisionModel = "llava:7b",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
            requiresKey = false,
        ),
        ModelProviderPreset(
            id = "custom",
            label = "Custom OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultTextModel = "gpt-4o-mini",
            defaultVisionModel = "gpt-4o-mini",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
        ),
    )

    fun byId(id: String): ModelProviderPreset =
        presets.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: presets.first()
}

/**
 * Multi-provider unified LLM client matching PhoneGo v0.4.8 provider presets.
 * Supports text-only default payloads AND optional user-gated vision fallback.
 * API keys are NEVER logged, NEVER placed in URLs, and always scrubbed on error.
 */
class MultiProviderMindModel(
    private val settingsStore: FeriSettingsStore,
) : MindModel {

    override val isMock: Boolean = false
    override val modelLabel: String
        get() = "${settingsStore.state.value.providerId}:${settingsStore.state.value.modelId}"

    override suspend fun generatePlan(goal: String, notes: List<String>): Result<String> {
        val prompt = buildString {
            append("Goal: ").append(goal).append("\n")
            if (notes.isNotEmpty()) append("Notes: ").append(notes.joinToString(" | ")).append("\n")
            append(
                "Return EXACTLY one JSON object: " +
                    "{\"milestones\":[{\"id\":\"m1\",\"title\":\"...\",\"done\":false}]}",
            )
        }
        return invoke(FeriPersona.SYSTEM_PROMPT, prompt, allowImages = false)
    }

    override suspend fun nextRound(
        systemPrompt: String,
        observationJson: String,
        repairInstruction: String?,
    ): Result<String> {
        val userPrompt = buildString {
            append("Observation JSON:\n").append(observationJson).append("\n\n")
            append(
                "Actions: tap_text(label), tap_xy(x,y), swipe(x1,y1,x2,y2,ms), type(text), " +
                    "back(), home(), open_app(package), long_click(label), scroll(direction), " +
                    "open_notifications(), lock_screen(), set_alarm(hour,minute,label), copy(text). " +
                    "Reply with EXACTLY one JSON object: " +
                    "{\"think\":\"...\",\"action\":{\"name\":\"...\",\"args\":{}},\"note\":null," +
                    "\"milestone_done\":null,\"finished\":false,\"answer\":null,\"sensitive\":false," +
                    "\"needs_handover\":false,\"handover_reason\":null}",
            )
            if (!repairInstruction.isNullOrBlank()) {
                append("\nREPAIR: ").append(repairInstruction)
            }
        }
        return invoke(systemPrompt, userPrompt, allowImages = settingsStore.state.value.visionEnabled)
    }

    suspend fun testConnection(apiKeyOverride: String? = null): ConnectionTestResult = withContext(Dispatchers.IO) {
        val cfg = settingsStore.state.value
        val preset = ProviderCatalog.byId(cfg.providerId)
        val started = System.currentTimeMillis()
        val effectiveKey = apiKeyOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: settingsStore.readApiKeyInternal(preset.id)
        if (cfg.useDemoModel && effectiveKey.isNullOrBlank() && preset.requiresKey) {
            return@withContext ConnectionTestResult(
                ok = true,
                providerLabel = "Demo (${preset.label})",
                statusCode = 200,
                latencyMs = 1L,
                message = "Demo brain active. Paste an API key and tap SAVE KEY to connect live.",
            )
        }
        val res = invoke(
            systemPrompt = "Reply with JSON {\"ok\":true}.",
            userPrompt = "Ping",
            allowImages = false,
            apiKeyOverride = effectiveKey,
        )
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        res.fold(
            onSuccess = {
                ConnectionTestResult(
                    ok = true,
                    providerLabel = preset.label,
                    statusCode = 200,
                    latencyMs = elapsed,
                    message = "Connected to ${sanitizeModelId(preset, cfg.modelId)} (${elapsed}ms)",
                )
            },
            onFailure = { err ->
                val rawMsg = err.message ?: "connection_failed"
                val statusCode = Regex("HTTP\\s+(\\d{3})").find(rawMsg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val safe = settingsStore.redactSecret(rawMsg)
                    .let { if (!effectiveKey.isNullOrBlank()) it.replace(effectiveKey, "[REDACTED]") else it }
                ConnectionTestResult(
                    ok = false,
                    providerLabel = preset.label,
                    statusCode = statusCode,
                    latencyMs = elapsed,
                    message = safe,
                )
            },
        )
    }

    private fun sanitizeModelId(preset: ModelProviderPreset, rawModelId: String): String {
        val trimmed = rawModelId.trim().ifBlank { preset.defaultTextModel }
        return if (preset.apiFormat == ApiFormat.GEMINI) trimmed.removePrefix("models/") else trimmed
    }

    fun buildPayloadPreview(
        preset: ModelProviderPreset,
        modelId: String,
        systemPrompt: String,
        userText: String,
        includeJsonResponseFormat: Boolean = true,
        imageBase64: String? = null,
        imageMimeType: String = "image/webp",
    ): String = when (preset.apiFormat) {
        ApiFormat.GEMINI -> JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))),
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", userText))
                                .apply {
                                    if (!imageBase64.isNullOrBlank()) {
                                        put(
                                            JSONObject().put(
                                                "inlineData",
                                                JSONObject()
                                                    .put("mimeType", imageMimeType)
                                                    .put("data", imageBase64),
                                            ),
                                        )
                                    }
                                },
                        ),
                ),
            )
            .put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("temperature", 0.2),
            )
            .toString()

        ApiFormat.OPENAI_COMPATIBLE -> JSONObject()
            .put("model", modelId)
            .put("temperature", 0.2)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(
                        JSONObject().put("role", "user").put(
                            "content",
                            if (imageBase64.isNullOrBlank()) {
                                userText
                            } else {
                                JSONArray()
                                    .put(JSONObject().put("type", "text").put("text", userText))
                                    .put(
                                        JSONObject()
                                            .put("type", "image_url")
                                            .put(
                                                "image_url",
                                                JSONObject().put("url", "data:$imageMimeType;base64,$imageBase64"),
                                            ),
                                    )
                            },
                        ),
                    ),
            )
            .apply {
                if (includeJsonResponseFormat && preset.id != "local") {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
            }
            .toString()

        ApiFormat.ANTHROPIC -> JSONObject()
            .put("model", modelId)
            .put("max_tokens", 1024)
            .put(
                "system",
                JSONArray().put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", systemPrompt)
                        .put("cache_control", JSONObject().put("type", "ephemeral")),
                ),
            )
            .put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "content",
                        if (imageBase64.isNullOrBlank()) {
                            userText
                        } else {
                            JSONArray()
                                .put(
                                    JSONObject().put("type", "image").put(
                                        "source",
                                        JSONObject()
                                            .put("type", "base64")
                                            .put("media_type", imageMimeType)
                                            .put("data", imageBase64),
                                    ),
                                )
                                .put(JSONObject().put("type", "text").put("text", userText))
                        },
                    ),
                ),
            )
            .toString()
    }

    suspend fun nextRoundWithVision(
        systemPrompt: String,
        observationJson: String,
        imageBase64: String?,
        imageMimeType: String = "image/webp",
        repairInstruction: String? = null,
    ): Result<String> {
        val userPrompt = buildString {
            append("Observation:\n").append(observationJson).append("\n\n")
            append(
                "Actions: tap_text(label), tap_xy(x,y), swipe(x1,y1,x2,y2,ms), type(text), " +
                    "back(), home(), open_app(package), long_click(label), scroll(direction), " +
                    "open_notifications(), lock_screen(). " +
                    "Optional facts: [[\"subject\",\"relation\",\"object\"]]. " +
                    "Reply with EXACTLY one JSON object: " +
                    "{\"think\":\"...\",\"action\":{\"name\":\"...\",\"args\":{}},\"note\":null," +
                    "\"milestone_done\":null,\"finished\":false,\"answer\":null,\"sensitive\":false," +
                    "\"needs_handover\":false,\"handover_reason\":null,\"facts\":[]}",
            )
            if (!repairInstruction.isNullOrBlank()) {
                append("\nREPAIR: ").append(repairInstruction)
            }
        }
        return invoke(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            allowImages = settingsStore.state.value.visionEnabled && !imageBase64.isNullOrBlank(),
            imageBase64 = if (settingsStore.state.value.visionEnabled) imageBase64 else null,
            imageMimeType = imageMimeType,
        )
    }

    private suspend fun invoke(
        systemPrompt: String,
        userPrompt: String,
        allowImages: Boolean,
        apiKeyOverride: String? = null,
        includeJsonResponseFormat: Boolean = true,
        imageBase64: String? = null,
        imageMimeType: String = "image/webp",
    ): Result<String> = withContext(Dispatchers.IO) {
        val cfg = settingsStore.state.value
        val preset = ProviderCatalog.byId(cfg.providerId)
        val baseUrl = cfg.baseUrl.ifBlank { preset.baseUrl }.trim().trimEnd('/')
        val useVisionModel = allowImages && !imageBase64.isNullOrBlank()
        val chosenModelRaw = if (useVisionModel) cfg.visionModelId else cfg.modelId
        val modelId = sanitizeModelId(preset, chosenModelRaw)
        val apiKey = apiKeyOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: settingsStore.readApiKeyInternal(preset.id)
        if (preset.requiresKey && apiKey.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Missing API key for ${preset.label}. Paste key and tap SAVE KEY."),
            )
        }

        val payload = buildPayloadPreview(
            preset = preset,
            modelId = modelId,
            systemPrompt = systemPrompt,
            userText = userPrompt,
            includeJsonResponseFormat = includeJsonResponseFormat,
            imageBase64 = if (allowImages) imageBase64 else null,
            imageMimeType = imageMimeType,
        )
        if (!allowImages && !MindJsonParser.assertTextOnlyPayload(payload)) {
            return@withContext Result.failure(SecurityException("image_payload_blocked"))
        }

        val endpoint = when (preset.apiFormat) {
            ApiFormat.GEMINI -> "$baseUrl/models/$modelId:generateContent"
            ApiFormat.OPENAI_COMPATIBLE -> "$baseUrl/chat/completions"
            ApiFormat.ANTHROPIC -> "$baseUrl/messages"
        }

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                when (preset.apiFormat) {
                    ApiFormat.GEMINI -> if (!apiKey.isNullOrBlank()) setRequestProperty("x-goog-api-key", apiKey)
                    ApiFormat.OPENAI_COMPATIBLE -> if (!apiKey.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
                    ApiFormat.ANTHROPIC -> {
                        if (!apiKey.isNullOrBlank()) setRequestProperty("x-api-key", apiKey)
                        setRequestProperty("anthropic-version", "2023-06-01")
                    }
                }
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                if (code == 400 &&
                    includeJsonResponseFormat &&
                    preset.apiFormat == ApiFormat.OPENAI_COMPATIBLE &&
                    raw.contains("response_format", ignoreCase = true)
                ) {
                    conn.disconnect()
                    conn = null
                    return@withContext invoke(
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                        allowImages = allowImages,
                        apiKeyOverride = apiKeyOverride,
                        includeJsonResponseFormat = false,
                    )
                }
                val detail = extractErrorMessage(raw)
                val safeDetail = settingsStore.redactSecret(detail)
                    .let { if (!apiKey.isNullOrBlank()) it.replace(apiKey, "[REDACTED]") else it }
                return@withContext Result.failure(
                    IllegalStateException("HTTP $code from ${preset.label}: $safeDetail"),
                )
            }
            val parsedText = extractText(preset.apiFormat, raw)
            Result.success(parsedText)
        } catch (e: Exception) {
            val safeMsg = settingsStore.redactSecret(e.message ?: "provider_error")
                .let { if (!apiKey.isNullOrBlank()) it.replace(apiKey, "[REDACTED]") else it }
            Result.failure(IllegalStateException(safeMsg))
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractErrorMessage(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return "Empty error response"
        return runCatching {
            val root = JSONObject(cleaned)
            val errObj = root.optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
                ?: cleaned.take(220)
        }.getOrElse { cleaned.take(220) }
    }

    private fun extractText(format: ApiFormat, raw: String): String {
        val root = JSONObject(raw)
        return when (format) {
            ApiFormat.GEMINI -> {
                val candidates = root.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    val block = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                    throw IllegalStateException(
                        if (block.isNotBlank()) "Gemini blocked prompt: $block" else "Gemini returned no candidates",
                    )
                }
                val parts = candidates.getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                var nonThoughtText: String? = null
                var firstText: String? = null
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val txt = part.optString("text", "")
                    if (txt.isBlank()) continue
                    if (firstText == null) firstText = txt
                    if (!part.optBoolean("thought", false)) {
                        nonThoughtText = txt
                    }
                }
                nonThoughtText ?: firstText
                    ?: throw IllegalStateException("Gemini response contained no text parts")
            }
            ApiFormat.OPENAI_COMPATIBLE -> root.getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message").getString("content")
            ApiFormat.ANTHROPIC -> root.getJSONArray("content")
                .getJSONObject(0).getString("text")
        }
    }
}
