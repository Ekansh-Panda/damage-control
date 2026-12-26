package com.example.mind

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

interface MindModel {
    val isMock: Boolean
    val modelLabel: String
    suspend fun generatePlan(goal: String, notes: List<String>): Result<String>
    suspend fun nextRound(
        systemPrompt: String,
        observationJson: String,
        repairInstruction: String? = null,
    ): Result<String>
}

/**
 * Direct TEXT-ONLY Gemini REST client using the user-supplied API key stored app-private.
 * Key travels solely in the x-goog-api-key HTTP header (never in URL, never logged, never shown).
 */
class GeminiTextModel(
    private val settingsStore: FeriSettingsStore,
) : MindModel {

    override val isMock: Boolean = false
    override val modelLabel: String
        get() = settingsStore.state.value.modelId

    override suspend fun generatePlan(goal: String, notes: List<String>): Result<String> {
        val prompt = buildString {
            append("Goal: ").append(goal).append("\n")
            if (notes.isNotEmpty()) {
                append("Prior notes: ").append(notes.joinToString(" | ")).append("\n")
            }
            append(
                "Return EXACTLY one JSON object with milestones for accomplishing this goal on an Android phone: " +
                    "{\"milestones\":[{\"id\":\"m1\",\"title\":\"...\",\"done\":false}]}",
            )
        }
        return callGemini(FeriPersona.SYSTEM_PROMPT, prompt)
    }

    override suspend fun nextRound(
        systemPrompt: String,
        observationJson: String,
        repairInstruction: String?,
    ): Result<String> {
        val userPrompt = buildString {
            append("Observation JSON (TEXT ONLY):\n").append(observationJson).append("\n\n")
            append(
                "Available actions: tap_text(label), tap_xy(x,y), swipe(x1,y1,x2,y2,ms), " +
                    "type(text), back(), home(), open_app(package). " +
                    "Set sensitive=true for financial/messaging/irreversible steps. " +
                    "Set needs_handover=true with handover_reason for password/captcha steps. " +
                    "Reply with EXACTLY one JSON object: " +
                    "{\"think\":\"...\",\"action\":{\"name\":\"...\",\"args\":{}},\"note\":null," +
                    "\"milestone_done\":null,\"finished\":false,\"answer\":null,\"sensitive\":false," +
                    "\"needs_handover\":false,\"handover_reason\":null}",
            )
            if (!repairInstruction.isNullOrBlank()) {
                append("\nREPAIR: ").append(repairInstruction)
            }
        }
        return callGemini(systemPrompt, userPrompt)
    }

    private suspend fun callGemini(systemPrompt: String, userText: String): Result<String> =
        withContext(Dispatchers.IO) {
            val apiKey = settingsStore.readApiKeyInternal()
                ?: return@withContext Result.failure(IllegalStateException("missing_api_key"))

            val modelId = settingsStore.state.value.modelId.ifBlank { DEFAULT_MODEL_ID }
            val endpoint =
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"

            val bodyJson = JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt)),
                    ),
                )
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", userText))),
                    ),
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("temperature", 0.2),
                )
                .toString()

            // Hard safety assertion: never transmit images or screenshots.
            if (!MindJsonParser.assertTextOnlyPayload(bodyJson)) {
                return@withContext Result.failure(SecurityException("image_payload_blocked"))
            }

            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                connection.outputStream.use { os ->
                    os.write(bodyJson.toByteArray(Charsets.UTF_8))
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val rawResponse = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val safeMsg = settingsStore.redactSecret("HTTP $status from Gemini ($modelId)")
                    return@withContext Result.failure(IllegalStateException(safeMsg))
                }
                val root = JSONObject(rawResponse)
                val text = root
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                Result.success(text)
            } catch (e: Exception) {
                val safe = settingsStore.redactSecret(e.message ?: "gemini_network_error")
                Result.failure(IllegalStateException(safe))
            } finally {
                connection?.disconnect()
            }
        }
}

/**
 * Mock-first scripted multi-app brain for emulator demos and deterministic self-checks.
 * Requires zero API key and zero network traffic.
 */
class ScriptedDemoModel(
    private val scenario: Scenario = Scenario.MULTI_APP_SETTINGS_CLOCK,
) : MindModel {

    enum class Scenario {
        MULTI_APP_SETTINGS_CLOCK,
        MALFORMED_ONCE_THEN_REPAIR,
        INFINITE_LOOP,
        SENSITIVE_CONFIRM,
        PASSWORD_HANDOVER,
    }

    override val isMock: Boolean = true
    override val modelLabel: String = "scripted-demo-v0.2"

    private var malformedInjected = false
    val observedPayloads = mutableListOf<String>()

    fun reset() {
        malformedInjected = false
        observedPayloads.clear()
    }

    override suspend fun generatePlan(goal: String, notes: List<String>): Result<String> {
        val lower = goal.lowercase()
        val json = when {
            lower.contains("message") || lower.contains("sms") || scenario == Scenario.SENSITIVE_CONFIRM ->
                """{"milestones":[
                    {"id":"m1","title":"Open Messages app","done":false},
                    {"id":"m2","title":"Draft reply with confirmation","done":false},
                    {"id":"m3","title":"Report result to Ekansh","done":false}
                ]}"""
            lower.contains("password") || scenario == Scenario.PASSWORD_HANDOVER ->
                """{"milestones":[
                    {"id":"m1","title":"Open Security settings","done":false},
                    {"id":"m2","title":"Hand over password entry","done":false}
                ]}"""
            else ->
                """{"milestones":[
                    {"id":"m1","title":"Inspect Settings and toggle Wi-Fi","done":false},
                    {"id":"m2","title":"Open Clock and toggle 07:00 alarm","done":false},
                    {"id":"m3","title":"Save note and brief Ekansh","done":false}
                ]}"""
        }
        return Result.success(json)
    }

    override suspend fun nextRound(
        systemPrompt: String,
        observationJson: String,
        repairInstruction: String?,
    ): Result<String> {
        observedPayloads.add(observationJson)
        val obs = JSONObject(observationJson)
        val round = obs.optInt("round", 1)
        val goal = obs.optString("goal").lowercase()
        val userMsgs = obs.optJSONArray("user_messages")
        val noteHint = if (userMsgs != null && userMsgs.length() > 0) {
            "Heard Ekansh: ${userMsgs.optString(userMsgs.length() - 1)}"
        } else null

        if (scenario == Scenario.MALFORMED_ONCE_THEN_REPAIR && !malformedInjected && repairInstruction == null) {
            malformedInjected = true
            return Result.success("SORRY_NOT_JSON {{{ broken")
        }

        if (scenario == Scenario.INFINITE_LOOP) {
            return Result.success(
                """{"think":"Trying Wi-Fi again to test loop guard.","action":{"name":"tap_text","args":{"label":"Wi-Fi"}},"finished":false}""",
            )
        }

        if (scenario == Scenario.SENSITIVE_CONFIRM || goal.contains("message") || goal.contains("sms")) {
            return Result.success(
                when (round) {
                    1 -> """{"think":"Opening Messages first, Ekansh.","action":{"name":"open_app","args":{"package":"com.google.android.apps.messaging"}},"milestone_done":"m1","finished":false}"""
                    2 -> """{"think":"Messages is protected. Asking before typing.","action":{"name":"type","args":{"text":"Be there in 10."}},"milestone_done":"m2","sensitive":true,"finished":false}"""
                    else -> """{"think":"All done cleanly.","milestone_done":"m3","finished":true,"answer":"Ekansh, your message draft is ready in Messages."}"""
                },
            )
        }

        if (scenario == Scenario.PASSWORD_HANDOVER || goal.contains("password")) {
            return Result.success(
                when (round) {
                    1 -> """{"think":"Opening Security settings for you.","action":{"name":"tap_text","args":{"label":"Security"}},"milestone_done":"m1","finished":false}"""
                    2 -> """{"think":"This screen asks for a password. Handing over to you, Ekansh.","action":{"name":"type","args":{"text":"never_typed"}},"needs_handover":true,"handover_reason":"Password field detected. Enter your lock password manually, then tap Continue.","finished":false}"""
                    else -> """{"think":"You handled the password step safely.","milestone_done":"m2","finished":true,"answer":"Ready, Ekansh. I skipped the password field and finished safely."}"""
                },
            )
        }

        val response = when (round) {
            1 -> """{"think":"Checking Settings and toggling Wi-Fi for you, Ekansh.","action":{"name":"tap_text","args":{"label":"Wi-Fi"}},"note":"${noteHint ?: "Toggled Wi-Fi during demo routine"}","finished":false}"""
            2 -> """{"think":"Opening Settings search to note status.","action":{"name":"type","args":{"text":"Clock"}},"milestone_done":"m1","finished":false}"""
            3 -> """{"think":"Switching over to Clock now.","action":{"name":"open_app","args":{"package":"com.google.android.deskclock"}},"finished":false}"""
            4 -> """{"think":"Toggling the 07:00 Weekday alarm.","action":{"name":"tap_text","args":{"label":"07:00 Weekday"}},"milestone_done":"m2","finished":false}"""
            else -> """{"think":"Everything requested is complete.","note":"${noteHint ?: "Verified Wi-Fi and Weekday alarm"}","milestone_done":"m3","finished":true,"answer":"Done, Ekansh. I toggled Wi-Fi in Settings, updated the 07:00 alarm in Clock, and saved a note."}"""
        }
        return Result.success(response)
    }
}
