package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.accessibility.RealHandsDriver
import com.example.core.HandsController
import com.example.core.SafetyPolicy
import com.example.mind.FeriSettingsStore
import com.example.mind.KeystoreVault
import com.example.mind.MindJsonParser
import com.example.mind.MultiProviderMindModel
import com.example.mind.ProviderCatalog
import com.example.tools.AppRiskLevel
import com.example.tools.CapturedNotification
import com.example.tools.CompiledSkill
import com.example.tools.FeriNotificationListener
import com.example.tools.RiskAndPacingStore
import com.example.tools.RoutineScheduler
import com.example.tools.RoutineStore
import com.example.tools.ShizukuCommandAllowlist
import com.example.tools.SkillMapStore
import com.example.tools.SkillStep
import com.example.tools.TaskWakeLockManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneGoParitySelfChecksTest {

    @Test
    fun keystoreVault_encryptsAtRestAndRedacts() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("test_vault_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val vault = KeystoreVault(prefs)
        val secret = "sk-test-super-secret-987654"
        vault.putSecret("openai", secret)

        val storedBlob = vault.storedBlobPreview("openai")
        assertNotNull(storedBlob)
        assertNotEquals(secret, storedBlob)
        assertFalse("Ciphertext must not contain plaintext key", storedBlob!!.contains(secret))
        assertEquals(secret, vault.getSecret("openai"))

        val redacted = vault.redactAllKnownSecrets("Error with key $secret", listOf("openai"))
        assertFalse(redacted.contains(secret))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun providerHub_has11PresetsAndBuildsTextOnlyPayloads() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = FeriSettingsStore(ctx)
        val model = MultiProviderMindModel(settings)

        assertEquals(11, ProviderCatalog.presets.size)

        listOf("gemini", "openai", "anthropic").forEach { id ->
            val preset = ProviderCatalog.byId(id)
            val payload = model.buildPayloadPreview(
                preset = preset,
                modelId = preset.defaultTextModel,
                systemPrompt = "You are Feri.",
                userText = "Toggle Wi-Fi",
            )
            assertTrue("Payload must be text-only for $id", MindJsonParser.assertTextOnlyPayload(payload))
            assertTrue(payload.contains("Toggle Wi-Fi"))
        }
    }

    @Test
    fun skillMaps_deterministicReplayAndFallbackAndKill() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SkillMapStore(ctx)
        val controller = HandsController(RealHandsDriver(ctx), initialDemoMode = true)

        // 1) Default Wi-Fi skill replays deterministically with zero LLM calls
        val wifiSkill = store.loadSkills().first { it.id == "sk_wifi_toggle" }
        val okRes = store.replaySkill(wifiSkill, controller)
        assertTrue("Expected Wi-Fi skill to complete: ${okRes.detail}", okRes.completed)
        assertEquals(2, okRes.executedSteps)
        assertFalse(okRes.shouldFallbackToMind)

        // 2) Divergent skill signals fallback to Feri Mind
        val brokenSkill = CompiledSkill(
            id = "broken_1",
            name = "Broken UI",
            description = "Tests fallback",
            targetPackage = "com.android.settings",
            steps = listOf(
                SkillStep("open_app", "com.android.settings"),
                SkillStep("tap_text", "Nonexistent Button XYZ"),
            ),
        )
        val divRes = store.replaySkill(brokenSkill, controller)
        assertFalse(divRes.completed)
        assertTrue("Expected fallback flag on missing node", divRes.shouldFallbackToMind)

        // 3) KILL switch immediately halts replay
        controller.setKilled(true)
        val killedRes = store.replaySkill(wifiSkill, controller)
        assertFalse(killedRes.completed)
        assertEquals("killed", killedRes.detail)
        assertFalse(killedRes.shouldFallbackToMind)
    }

    @Test
    fun routines_loadToggleAndPersist() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = RoutineStore(ctx)
        val initial = store.load()
        assertTrue(initial.isNotEmpty())

        val firstId = initial.first().id
        val toggledVal = !initial.first().enabled
        val updated = initial.map { if (it.id == firstId) it.copy(enabled = toggledVal) else it }
        store.save(updated)

        val reloaded = store.load().first { it.id == firstId }
        assertEquals(toggledVal, reloaded.enabled)
    }

    @Test
    fun notificationListener_enforcesSafetyPolicyBeforeReply() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val demoMsg = CapturedNotification(
            key = "t_msg_1",
            packageName = "com.google.android.apps.messaging",
            title = "Maya",
            text = "Dinner?",
            timestampMs = System.currentTimeMillis(),
            canReply = true,
            isDemo = true,
        )

        // Without confirmation, messaging package must be blocked by SafetyPolicy
        val blocked = FeriNotificationListener.sendInlineReply(
            context = ctx,
            notification = demoMsg,
            replyText = "Yes!",
            sensitivePatterns = SafetyPolicy.DEFAULT_SENSITIVE_PATTERNS,
            confirmedByUser = false,
        )
        assertFalse(blocked.isSuccess)
        assertEquals("confirm_required", blocked.code)

        // With explicit user confirmation, demo reply succeeds
        val ok = FeriNotificationListener.sendInlineReply(
            context = ctx,
            notification = demoMsg,
            replyText = "Yes!",
            sensitivePatterns = SafetyPolicy.DEFAULT_SENSITIVE_PATTERNS,
            confirmedByUser = true,
        )
        assertTrue(ok.isSuccess)
        assertEquals("ok", ok.code)
    }

    @Test
    fun shizukuAllowlist_permitsVettedCommandsAndBlocksInjection() {
        val tap = ShizukuCommandAllowlist.buildTap(120f, 340f)
        assertNotNull(tap)
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(tap!!))
        assertEquals(listOf("input", "tap", "120", "340"), tap.toList())

        val swipe = ShizukuCommandAllowlist.buildSwipe(10f, 20f, 300f, 400f, 250L)
        assertNotNull(swipe)
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(swipe!!))

        val pkgs = ShizukuCommandAllowlist.buildListPackages()
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(pkgs))

        val battery = ShizukuCommandAllowlist.buildDevicePowerInfo()
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(battery))

        val launch = ShizukuCommandAllowlist.buildStartOnDisplay(2, "com.android.settings/.Settings")
        assertNotNull(launch)
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(launch!!))

        val displayTap = ShizukuCommandAllowlist.buildTapOnDisplay(3, 250f, 500f)
        assertNotNull(displayTap)
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(displayTap!!))

        val forceStop = ShizukuCommandAllowlist.buildForceStop("com.example.app")
        assertNotNull(forceStop)
        assertTrue(ShizukuCommandAllowlist.isAllowedArgv(forceStop!!))

        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("input", "tap", "1", "2", "; id")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("pm", "install", "package.apk")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("am", "force-stop", "com.app;id")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("dumpsys", "battery", "|", "id")))
        assertNull(ShizukuCommandAllowlist.buildTap(Float.NaN, 10f))
        assertNull(ShizukuCommandAllowlist.buildSwipe(0f, 0f, Float.POSITIVE_INFINITY, 1f, 500L))

        // Block dangerous binaries and shell wrappers
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("sh", "-c", "rm -rf /")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("su", "-c", "id")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("rm", "-rf", "/sdcard")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("dd", "if=/dev/zero")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(arrayOf("chmod", "777", "foo")))
        assertFalse(ShizukuCommandAllowlist.isAllowedArgv(emptyArray()))

        // Reject malformed component/package/keycode args
        assertNull(ShizukuCommandAllowlist.buildLaunchComponent("com.app;rm -rf /"))
        assertNull(ShizukuCommandAllowlist.buildForceStop("com.app && id"))
        assertNull(ShizukuCommandAllowlist.buildKeyEvent(999))
    }

    @Test
    fun riskAndPacingStore_escalatesStrikesPersistsAndEnforcesCooldown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = RiskAndPacingStore(ctx)
        val testPkg = "com.test.dynamic.wallet"

        val s1 = store.recordStrike(testPkg, "unexpected popup")
        assertEquals(1, s1.strikes)
        assertEquals(AppRiskLevel.CONFIRM, s1.level)

        store.recordStrike(testPkg, "timeout")
        val s3 = store.recordStrike(testPkg, "blocked")
        assertEquals(3, s3.strikes)
        assertEquals(AppRiskLevel.HIGH_RISK, s3.level)

        // Reload from disk via a fresh instance to verify atomic persistence
        val reloaded = RiskAndPacingStore(ctx).loadRisks().firstOrNull { it.packageName == testPkg }
        assertNotNull(reloaded)
        assertEquals(AppRiskLevel.HIGH_RISK, reloaded!!.level)
        assertEquals(3, reloaded.strikes)

        // Pacing delay enforcement
        val t0 = 1_000_000L
        store.markActionTimestamp("com.google.android.apps.messaging", nowMs = t0)
        val delayImmediate = store.requiredDelayBeforeActionMs("com.google.android.apps.messaging", nowMs = t0 + 200L)
        assertEquals(700L, delayImmediate)
        val delayLater = store.requiredDelayBeforeActionMs("com.google.android.apps.messaging", nowMs = t0 + 1_500L)
        assertEquals(0L, delayLater)
    }

    @Test
    fun routineScheduler_parsesIntervalsWithMinimumClamp() {
        assertEquals(15L, RoutineScheduler.parseIntervalMinutes("EVERY 15M"))
        assertEquals(30L, RoutineScheduler.parseIntervalMinutes("every 30m"))
        assertEquals(60L, RoutineScheduler.parseIntervalMinutes("EVERY 1H"))
        assertEquals(240L, RoutineScheduler.parseIntervalMinutes("4h check"))
        assertEquals(1440L, RoutineScheduler.parseIntervalMinutes("DAILY 08:00"))
        assertEquals(60L, RoutineScheduler.parseIntervalMinutes("UNKNOWN SPEC"))
    }

    @Test
    fun taskWakeLockManager_acquiresRenewsAndReleasesCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val mgr = TaskWakeLockManager(
                context = ctx,
                scope = scope,
                leaseDurationMs = 10_000L,
                renewIntervalMs = 60_000L,
            )
            assertFalse(mgr.status.value.held)

            mgr.beginActiveTaskLease()
            assertTrue(mgr.status.value.held)
            assertEquals(1, mgr.status.value.renewals)

            mgr.pulseRenew()
            assertTrue(mgr.status.value.held)
            assertEquals(2, mgr.status.value.renewals)

            mgr.releaseTaskLease()
            assertFalse(mgr.status.value.held)
        } finally {
            scope.cancel()
        }
    }
}
