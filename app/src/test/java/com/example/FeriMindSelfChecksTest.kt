package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.HandResult
import com.example.core.HandsController
import com.example.core.HandsDriver
import com.example.core.ScreenSnapshot
import com.example.mind.FeriMindEngine
import com.example.mind.FeriSettingsStore
import com.example.mind.InMemoryMindStore
import com.example.mind.MindJsonParser
import com.example.mind.ScriptedDemoModel
import com.example.mind.TaskStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeriMindSelfChecksTest {

    private val unusedReal = object : HandsDriver {
        override val modeName: String = "LIVE"
        override fun snapshot(): ScreenSnapshot = ScreenSnapshot.empty()
        override suspend fun tapText(label: String): HandResult = HandResult.Err("service_unavailable")
        override suspend fun tapXY(x: Float, y: Float): HandResult = HandResult.Err("service_unavailable")
        override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): HandResult =
            HandResult.Err("service_unavailable")
        override suspend fun type(text: String): HandResult = HandResult.Err("service_unavailable")
        override suspend fun back(): HandResult = HandResult.Err("service_unavailable")
        override suspend fun home(): HandResult = HandResult.Err("service_unavailable")
        override suspend fun openApp(packageName: String): HandResult = HandResult.Err("service_unavailable")
    }

    private fun newSettings(): FeriSettingsStore {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return FeriSettingsStore(ctx).apply {
            clearApiKey()
            setUseDemoModel(true)
            setMaxRounds(40)
        }
    }

    @Test
    fun check1_scriptedTaskCompletesAndZeroImagesSent() = runTest {
        val model = ScriptedDemoModel(ScriptedDemoModel.Scenario.MULTI_APP_SETTINGS_CLOCK)
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val engine = FeriMindEngine(hands, store, newSettings(), this, { model }, stepDelayMs = 0L)

        engine.startTask("Toggle Wi-Fi and update 07:00 alarm", model)
        advanceUntilIdle()

        assertEquals(TaskStatus.COMPLETED, engine.agentState.value.taskStatus)
        assertTrue(engine.agentState.value.milestones.all { it.done })
        assertTrue(model.observedPayloads.isNotEmpty())
        assertTrue(model.observedPayloads.all { MindJsonParser.assertTextOnlyPayload(it) })
        assertFalse(MindJsonParser.assertTextOnlyPayload("""{"inline_data":{"mime_type":"image/png"}}"""))
    }

    @Test
    fun liveTaskWithoutProviderKeyFailsInsteadOfFallingBackToDemoPlan() = runTest {
        val settings = newSettings().apply {
            setUseDemoModel(false)
            clearApiKey()
        }
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val engine = FeriMindEngine(hands, store, settings, this, stepDelayMs = 0L)

        engine.startTask("A live task without credentials")
        advanceUntilIdle()

        assertEquals(TaskStatus.FAILED, engine.agentState.value.taskStatus)
        assertTrue("Missing credentials must fail before a model round is recorded", engine.transcript.value.isEmpty())
    }

    @Test
    fun check2_resumeAfterSimulatedProcessDeath() = runTest {
        val store = InMemoryMindStore()
        val settings = newSettings()
        settings.setMaxRounds(2)

        // First engine stops at round 2 budget checkpoint.
        val hands1 = HandsController(unusedReal, initialDemoMode = true)
        val engine1 = FeriMindEngine(hands1, store, settings, this, { ScriptedDemoModel() }, stepDelayMs = 0L)
        engine1.startTask("Toggle Wi-Fi and update 07:00 alarm")
        advanceUntilIdle()
        assertEquals(TaskStatus.BUDGET_STOPPED, engine1.agentState.value.taskStatus)
        assertEquals(2, store.loadCheckpoint()?.round)

        // Fresh engine simulates process restart reading ONLY persisted store.
        settings.setMaxRounds(10)
        val hands2 = HandsController(unusedReal, initialDemoMode = true)
        val engine2 = FeriMindEngine(hands2, store, settings, this, { ScriptedDemoModel() }, stepDelayMs = 0L)
        assertTrue(engine2.canResume())
        engine2.resumeFromCheckpoint()
        advanceUntilIdle()

        assertEquals(TaskStatus.COMPLETED, engine2.agentState.value.taskStatus)
        assertTrue(engine2.agentState.value.round > 2)
    }

    @Test
    fun check3_loopDetectorFiresAndAsksUser() = runTest {
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val engine = FeriMindEngine(
            hands, store, newSettings(), this,
            { ScriptedDemoModel(ScriptedDemoModel.Scenario.INFINITE_LOOP) },
            stepDelayMs = 0L,
        )
        engine.startTask("Stuck loop test")
        advanceUntilIdle()

        assertEquals(TaskStatus.LOOP_ASK_USER, engine.agentState.value.taskStatus)
    }

    @Test
    fun check4_sensitiveStepConfirmPausesAndSpeaksPrompt() = runTest {
        val spoken = mutableListOf<String>()
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val engine = FeriMindEngine(
            hands, store, newSettings(), this,
            { ScriptedDemoModel(ScriptedDemoModel.Scenario.SENSITIVE_CONFIRM) },
            stepDelayMs = 0L,
            onSpeak = { spoken.add(it) },
        )
        engine.startTask("Send a message")
        advanceUntilIdle()

        assertEquals(TaskStatus.PAUSED_CONFIRM, engine.agentState.value.taskStatus)
        assertTrue("Expected confirm prompt to be spoken", spoken.any { it.contains("confirm", ignoreCase = true) })

        engine.approvePendingStep()
        advanceUntilIdle()
        assertEquals(TaskStatus.COMPLETED, engine.agentState.value.taskStatus)
    }

    @Test
    fun check5_killAbortsAndCheckpointsKilled() = runTest {
        var silenced = false
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val engine = FeriMindEngine(
            hands, store, newSettings(), this,
            { ScriptedDemoModel() },
            stepDelayMs = 500L,
            onKillSilence = { silenced = true },
        )
        engine.startTask("Long task")
        testScheduler.runCurrent()
        engine.abortWithKill()
        advanceUntilIdle()

        assertEquals(TaskStatus.KILLED, engine.agentState.value.taskStatus)
        assertEquals(TaskStatus.KILLED, store.loadCheckpoint()?.status)
        assertTrue(silenced)
    }

    @Test
    fun check6_notesPersistAcrossTasks() = runTest {
        val store = InMemoryMindStore()
        val settings = newSettings()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val model1 = ScriptedDemoModel()
        val engine1 = FeriMindEngine(hands, store, settings, this, { model1 }, stepDelayMs = 0L)
        engine1.startTask("First routine")
        advanceUntilIdle()
        assertTrue(store.loadNotes().isNotEmpty())

        // Second task on a fresh engine sees prior notes in its observation JSON.
        val model2 = ScriptedDemoModel()
        val engine2 = FeriMindEngine(hands, store, settings, this, { model2 }, stepDelayMs = 0L)
        engine2.startTask("Second routine", model2)
        advanceUntilIdle()
        assertTrue(model2.observedPayloads.first().contains("Wi-Fi"))
    }

    @Test
    fun check7_malformedJsonRepairedOnce() = runTest {
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val model = ScriptedDemoModel(ScriptedDemoModel.Scenario.MALFORMED_ONCE_THEN_REPAIR)
        val engine = FeriMindEngine(hands, store, newSettings(), this, { model }, stepDelayMs = 0L)

        engine.startTask("Repair test", model)
        advanceUntilIdle()

        assertEquals(TaskStatus.COMPLETED, engine.agentState.value.taskStatus)
    }

    @Test
    fun check8_apiKeyNeverExposedOrLogged() {
        val settings = newSettings()
        val fakeKey = "SUPER_PRIVATE_TEST_KEY_987654"
        settings.saveApiKey(fakeKey)
        assertTrue(settings.state.value.hasApiKey)
        assertFalse(settings.state.value.toString().contains(fakeKey))
        val scrubbed = settings.redactSecret("Error with key $fakeKey inside response")
        assertFalse(scrubbed.contains(fakeKey))
        assertTrue(scrubbed.contains("[REDACTED]"))
        settings.clearApiKey()
        assertFalse(settings.state.value.hasApiKey)
    }

    @Test
    fun check9_midRunMessageQueuedIntoNextRound() = runTest {
        val model = ScriptedDemoModel()
        val store = InMemoryMindStore()
        val hands = HandsController(unusedReal, initialDemoMode = true)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val engine = FeriMindEngine(hands, store, newSettings(), scope, { model }, stepDelayMs = 100L)

        engine.enqueueUserMessage("Keep Bluetooth off")
        engine.startTask("Check settings")
        // Enqueue mid-run after startTask clears initial queue
        scope.testScheduler.advanceTimeBy(10L)
        engine.enqueueUserMessage("Keep Bluetooth off")
        scope.advanceUntilIdle()

        assertEquals(TaskStatus.COMPLETED, engine.agentState.value.taskStatus)
        assertNotNull(model.observedPayloads.firstOrNull { it.contains("Keep Bluetooth off") })
    }
}
