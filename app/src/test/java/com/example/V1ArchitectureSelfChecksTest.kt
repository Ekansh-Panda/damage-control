package com.example

import com.example.core.NodeBounds
import com.example.core.ScreenSnapshot
import com.example.core.UiNode
import com.example.memory.PocketHippoRagStore
import com.example.mind.ApiFormat
import com.example.mind.MindJsonParser
import com.example.mind.ModelProviderPreset
import com.example.mind.MultiProviderMindModel
import com.example.mind.FeriSettingsStore
import com.example.tools.ScreenFingerprint
import com.example.tools.ShizukuCommandAllowlist
import com.example.tools.SkillGraphEngine
import com.example.tools.SkillMapStore
import com.example.tools.SkillStep
import com.example.vision.FrameDiffGate
import com.example.vision.VisionSafetyGate
import com.example.voice.EnergyVadAcousticDetector
import com.example.voice.FeriWakeWordEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.test.core.app.ApplicationProvider
import android.content.Context

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V1ArchitectureSelfChecksTest {

    private fun sampleSnapshot(pkg: String = "com.android.settings", includePassword: Boolean = false): ScreenSnapshot {
        val nodes = (0 until 20).map { i ->
            UiNode(
                index = i,
                text = if (i == 0) "Wi-Fi" else if (i == 1) "Bluetooth" else if (i % 2 == 0) "Option $i" else null,
                contentDescription = if (i == 1) "Bluetooth toggle" else null,
                viewId = "com.android.settings:id/row_$i",
                className = "android.widget.LinearLayout",
                bounds = NodeBounds(0, i * 80, 1080, (i + 1) * 80),
                clickable = i % 2 == 0 || i == 1,
                editable = false,
                isPassword = includePassword && i == 5,
                scrollable = i == 19,
            )
        }
        return ScreenSnapshot(pkg, nodes, false, 1_000L)
    }

    @Test
    fun p1_compressedDslAndDeltaShrinkPromptDramatically() {
        val snap1 = sampleSnapshot()
        val snap2 = snap1.copy(
            nodes = snap1.nodes.map {
                if (it.index == 0) it.copy(text = "Wi-Fi ON") else it
            },
        )
        val verbose = MindJsonParser.buildCompactObservation(
            goal = "Toggle Wi-Fi",
            milestones = emptyList(),
            round = 1,
            snapshot = snap1,
            notes = emptyList(),
            lastActionResult = "ok",
            diffSummary = "",
            historyTail = emptyList(),
            runningSummary = "",
            userMessages = emptyList(),
            useCompressedDsl = false,
        )
        val compact = MindJsonParser.buildCompactObservation(
            goal = "Toggle Wi-Fi",
            milestones = emptyList(),
            round = 1,
            snapshot = snap1,
            notes = emptyList(),
            lastActionResult = "ok",
            diffSummary = "",
            historyTail = emptyList(),
            runningSummary = "",
            userMessages = emptyList(),
            useCompressedDsl = true,
        )
        assertTrue("Compact DSL should be significantly smaller than verbose JSON", compact.length < verbose.length * 0.65)

        val delta = MindJsonParser.buildDeltaDsl(snap1, snap2)
        assertTrue(delta.contains("+0|B|Wi-Fi ON|"))
        assertTrue(delta.contains("-0|B|Wi-Fi|"))
        assertEquals("=UNCHANGED", MindJsonParser.buildDeltaDsl(snap1, snap1))
    }

    @Test
    fun p1_visionSafetyGateAndMultimodalPayloads() {
        val normal = sampleSnapshot(includePassword = false)
        val pwd = sampleSnapshot(includePassword = true)
        val bank = sampleSnapshot(pkg = "com.mybank.upi")

        assertNull(VisionSafetyGate.blockReason(normal, listOf("bank", "upi"), allowImages = true))
        assertEquals("vision_disabled", VisionSafetyGate.blockReason(normal, listOf("bank"), allowImages = false))
        assertEquals("password_screen_blocked", VisionSafetyGate.blockReason(pwd, listOf("bank"), allowImages = true))
        assertTrue(VisionSafetyGate.blockReason(bank, listOf("bank", "upi"), allowImages = true)!!.startsWith("sensitive_package_blocked"))

        val gate = FrameDiffGate(minBitDiff = 4)
        assertTrue(gate.hasChanged(0b0000L))
        assertFalse(gate.hasChanged(0b0001L))
        assertTrue(gate.hasChanged(0b1111_0000L))

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val model = MultiProviderMindModel(FeriSettingsStore(ctx))
        val gemini = model.buildPayloadPreview(
            ModelProviderPreset("gemini", "Gemini", "https://example.com", "gemini-2.5-flash", "gemini-2.5-flash", ApiFormat.GEMINI),
            "gemini-2.5-flash", "sys", "usr", imageBase64 = "AAAA",
        )
        val openai = model.buildPayloadPreview(
            ModelProviderPreset("openai", "OpenAI", "https://example.com", "gpt-4.1-mini", "gpt-4.1-mini", ApiFormat.OPENAI_COMPATIBLE),
            "gpt-4.1-mini", "sys", "usr", imageBase64 = "AAAA",
        )
        val anthropic = model.buildPayloadPreview(
            ModelProviderPreset("anthropic", "Anthropic", "https://example.com", "claude-3-7-sonnet-latest", "claude-3-7-sonnet-latest", ApiFormat.ANTHROPIC),
            "claude-3-7-sonnet-latest", "sys", "usr", imageBase64 = "AAAA",
        )
        assertTrue(gemini.contains("\"inlineData\""))
        assertTrue(openai.replace("\\/", "/").contains("data:image/webp;base64,AAAA"))
        assertTrue(anthropic.contains("\"cache_control\""))
        assertTrue(anthropic.contains("\"type\":\"base64\""))
    }

    @Test
    fun p2_pocketHippoRagHybridRetrievalPprAndRedaction() {
        val store = PocketHippoRagStore(context = null, clockMs = { 10_000L })
        val id1 = store.remember(
            content = "Ekansh prefers quiet mode after 11pm and OTP 123456 redacted",
            source = "user",
            importance = 0.8f,
            triples = listOf(Triple("Ekansh", "prefers", "quiet mode"), Triple("quiet mode", "activates", "DoNotDisturb")),
        )
        store.remember(
            content = "Open Spotify playlist for morning runs",
            source = "user",
            importance = 0.5f,
            triples = listOf(Triple("Spotify", "plays", "morning runs")),
        )

        val hits = store.retrieve("DoNotDisturb preference", limit = 3)
        assertTrue(hits.isNotEmpty())
        assertEquals(id1, hits.first().record.id)
        assertFalse(hits.first().record.content.contains("123456"))
        assertTrue(hits.first().record.content.contains("[REDACTED]"))
        assertEquals(2, store.memoryCount())
        assertEquals(3, store.tripleCount())

        val parsed = MindJsonParser.parseDecision(
            """{"think":"ok","action":{"name":"back","args":{}},"facts":[["Ekansh","uses","Pixel"]]}""",
        ).getOrThrow()
        assertEquals(1, parsed.facts.size)
        assertEquals(Triple("Ekansh", "uses", "Pixel"), parsed.facts.first())
    }

    @Test
    fun p3_skillGraphFingerprintingBfsAndDestructiveGuard() {
        val s1 = sampleSnapshot("com.android.settings")
        val s2 = sampleSnapshot("com.android.settings").copy(
            nodes = listOf(
                UiNode(0, "Wi-Fi 12:45", null, "wifi_title", "TextView", NodeBounds(0, 0, 500, 100), true, false, false, false),
            ),
        )
        val s2Later = s2.copy(
            nodes = listOf(
                UiNode(0, "Wi-Fi 09:10", null, "wifi_title", "TextView", NodeBounds(0, 0, 500, 100), true, false, false, false),
            ),
        )
        // Dynamic clock digits should produce identical screen fingerprints
        assertEquals(ScreenFingerprint.of(s2), ScreenFingerprint.of(s2Later))

        val store = SkillMapStore(context = null)
        val graph = SkillGraphEngine(context = null, skillStore = store)
        graph.recordTransition(s1, "tap_text", "Wi-Fi", s2, succeeded = true, latencyMs = 120L)
        val path = graph.findPath(ScreenFingerprint.of(s1), ScreenFingerprint.of(s2))
        assertEquals(1, path.size)
        assertEquals("Wi-Fi", path.first().arg)

        val compiled = graph.compileTraceToSkill(
            goal = "Open Wi-Fi",
            targetPackage = "com.android.settings",
            rawSteps = listOf(
                SkillStep("open_app", "com.android.settings"),
                SkillStep("tap_text", "Mistake"),
                SkillStep("back", ""),
                SkillStep("tap_text", "Wi-Fi"),
                SkillStep("tap_text", "Wi-Fi"),
            ),
        )
        assertNotNull(compiled)
        assertEquals(2, compiled!!.steps.size)

        val payBtn = UiNode(0, "Pay Now", null, null, "Button", NodeBounds(0, 0, 200, 80), true, false, false, false)
        val wifiBtn = UiNode(1, "Wi-Fi", null, null, "Button", NodeBounds(0, 0, 200, 80), true, false, false, false)
        assertFalse(SkillGraphEngine.isSafeToExplore(payBtn, "Pay Now"))
        assertTrue(SkillGraphEngine.isSafeToExplore(wifiBtn, "Wi-Fi"))
    }

    @Test
    fun p4_shizukuVirtualDisplayAllowlistBlocksInjection() {
        val start = ShizukuCommandAllowlist.buildStartOnDisplay(2, "com.android.settings/.Settings")
        assertNotNull(start)
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(start!!))
        assertEquals("--display", start[2])

        assertNull(ShizukuCommandAllowlist.buildStartOnDisplay(2, "com.evil;rm -rf /"))
        assertNull(ShizukuCommandAllowlist.buildTapOnDisplay(-1, 100f, 100f))
        val tap = ShizukuCommandAllowlist.buildTapOnDisplay(3, 250f, 500f)
        assertEquals(listOf("input", "-d", "3", "tap", "250", "500"), tap?.toList())
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("sh", "-c", "id")))
    }

    @Test
    fun p5_wakeWordEchoSuppressionBatteryGuardAndCooldown() = runTest {
        var ttsSpeaking = false
        var batteryPct = 80
        var now = 10_000L
        var triggers = 0

        val engine = FeriWakeWordEngine(
            context = null,
            scope = this,
            detector = EnergyVadAcousticDetector(requiredFrames = 2),
            onWakeDetected = { triggers++ },
            isTtsSpeakingProvider = { ttsSpeaking },
            batteryPctProvider = { batteryPct },
            clockMs = { now },
        )
        val loud = ShortArray(512) { 12_000 }

        engine.start("Feri")
        assertTrue(engine.state.value.listening)

        // Echo suppression blocks self-trigger during TTS
        ttsSpeaking = true
        assertFalse(engine.processFrame(loud, loud.size))
        assertFalse(engine.processFrame(loud, loud.size))
        assertEquals(0, triggers)

        // Trigger once TTS stops
        ttsSpeaking = false
        assertFalse(engine.processFrame(loud, loud.size))
        assertTrue(engine.processFrame(loud, loud.size))
        assertEquals(1, triggers)

        // Cooldown prevents immediate double-trigger
        now += 500L
        assertFalse(engine.processFrame(loud, loud.size))
        assertFalse(engine.processFrame(loud, loud.size))
        assertEquals(1, triggers)

        // Battery guard pauses below 15%
        now += 5_000L
        batteryPct = 10
        assertFalse(engine.processFrame(loud, loud.size))
        assertTrue(engine.state.value.pausedForLowBattery)

        // KILL stops cleanly
        engine.stopOnKill()
        assertFalse(engine.state.value.enabled)
        assertEquals("KILLED", engine.state.value.statusNote)
    }
}
