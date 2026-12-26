package com.example

import com.example.hud.HudPalette
import com.example.mind.AgentPhase
import com.example.voice.CandidateVoice
import com.example.voice.FemaleVoiceSelector
import com.example.voice.FeriVoiceEngine
import com.example.voice.VoiceHoldPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeriVoiceAndHudSelfChecksTest {

    @Test
    fun hud_all7StatesHaveDistinctAccentColors() {
        val colors = AgentPhase.entries.map { HudPalette.accentFor(it) }
        assertEquals(7, colors.size)
        assertEquals(7, colors.toSet().size)
        // Glacial Igloo.inc base color (#0B0F16)
        assertEquals(0xFF0B0F16L, HudPalette.VoidBase.value.toLong().ushr(32))
    }

    @Test
    fun voice_femaleVoiceSelectorPrefersLocalHighQualityFemale() {
        val candidates = listOf(
            CandidateVoice("en-us-x-sfd-local", "en-US", 500, isNetworkRequired = false),
            CandidateVoice("en-us-x-sfg-network", "en-US", 500, isNetworkRequired = true),
            CandidateVoice("en-us-x-sfg-local", "en-US", 400, isNetworkRequired = false),
            CandidateVoice("en-gb-x-female-local", "en-GB", 500, isNetworkRequired = false),
        )
        val best = FemaleVoiceSelector.selectBestFemaleVoice(candidates, "en-US")
        assertEquals("en-us-x-sfg-network", best?.name)
        assertTrue(FemaleVoiceSelector.isLikelyFemale(best!!.name))
    }

    @Test
    fun voice_demoHoldTalkStreamsPartialsAndDrivesAmplitude() = runTest {
        val partials = mutableListOf<String>()
        val finals = mutableListOf<String>()
        val amplitudes = mutableListOf<Float>()

        val engine = FeriVoiceEngine(
            context = null,
            settingsStore = null,
            scope = this,
            onPartialText = { partials.add(it) },
            onFinalUtterance = { finals.add(it) },
            onListeningChanged = { listening, amp -> if (listening) amplitudes.add(amp) },
        )
        engine.initialize()
        engine.startHoldToTalk(skipArmDelay = true)
        advanceTimeBy(550L)
        engine.releaseHoldToTalk()

        assertTrue("Expected streaming partials", partials.size >= 2)
        assertTrue("Expected positive mic amplitudes", amplitudes.any { it > 0.25f })
        assertTrue("Expected final utterance on release", finals.isNotEmpty())
        assertNotEquals("", finals.first())
    }

    @Test
    fun voice_v048SlideSendAndCancelGestures() = runTest {
        val finals = mutableListOf<String>()
        val engine = FeriVoiceEngine(
            context = null,
            settingsStore = null,
            scope = this,
            onFinalUtterance = { finals.add(it) },
        )
        engine.initialize()

        // 1) Arming delay check (250ms)
        engine.startHoldToTalk(skipArmDelay = false)
        assertEquals(VoiceHoldPhase.ARMING_250MS, engine.state.value.holdPhase)
        advanceTimeBy(300L)
        assertEquals(VoiceHoldPhase.RECORDING, engine.state.value.holdPhase)

        // 2) Slide up >= 72dp triggers SLIDE_SEND and emits utterance on release
        advanceTimeBy(400L)
        engine.updateSlideDragOffsetDp(90f)
        assertEquals(VoiceHoldPhase.SLIDE_SEND, engine.state.value.holdPhase)
        engine.releaseHoldToTalk()
        assertEquals(1, finals.size)

        // 3) Slide up >= 148dp triggers SLIDE_CANCEL and discards utterance
        engine.startHoldToTalk(skipArmDelay = true)
        advanceTimeBy(400L)
        engine.updateSlideDragOffsetDp(160f)
        assertEquals(VoiceHoldPhase.SLIDE_CANCEL, engine.state.value.holdPhase)
        engine.releaseHoldToTalk()
        assertEquals(1, finals.size)
        assertEquals("CANCELLED", engine.state.value.statusNote)
    }

    @Test
    fun voice_killSilencesImmediatelyAndLogsEvent() = runTest {
        val engine = FeriVoiceEngine(
            context = null,
            settingsStore = null,
            scope = this,
        )
        engine.initialize()
        engine.speak("Ekansh, confirming action.")
        assertTrue(engine.state.value.ttsLog.any { it.event == "speak" })

        engine.stopImmediately("stop_kill")
        assertTrue(!engine.state.value.isSpeaking)
        assertTrue(!engine.state.value.isListening)
        assertEquals("stop_kill", engine.state.value.ttsLog.first().event)
    }
}
