package com.example

import com.example.core.HandCommand
import com.example.core.HandResult
import com.example.core.HandsController
import com.example.core.HandsDriver
import com.example.core.MAX_LOG_ENTRIES
import com.example.core.ScreenSnapshot
import com.example.demo.DemoScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FeriHandsSelfChecksTest {

    private lateinit var controller: HandsController

    private val unusedRealDriver = object : HandsDriver {
        override val modeName: String = "LIVE"
        override fun snapshot(): ScreenSnapshot = ScreenSnapshot.empty("com.example.mock")
        override suspend fun tapText(label: String): HandResult = HandResult.Err("service_unavailable")
        override suspend fun tapXY(x: Float, y: Float): HandResult = HandResult.Err("service_unavailable")
        override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): HandResult =
            HandResult.Err("service_unavailable")
        override suspend fun type(text: String): HandResult = HandResult.Err("service_unavailable")
        override suspend fun back(): HandResult = HandResult.Err("service_unavailable")
        override suspend fun home(): HandResult = HandResult.Err("service_unavailable")
        override suspend fun openApp(packageName: String): HandResult = HandResult.Err("service_unavailable")
    }

    @Before
    fun setUp() {
        controller = HandsController(
            realDriver = unusedRealDriver,
            initialDemoMode = true,
        )
    }

    @Test
    fun check1_dumpReturnsNodes() {
        val snap = controller.dumpScreen()
        assertEquals("com.android.settings", snap.packageName)
        assertTrue("Expected non-empty demo node list", snap.nodes.isNotEmpty())
        assertTrue("Expected Wi-Fi node in Settings", snap.nodes.any { it.text == "Wi-Fi" })
        assertTrue("Expected <= 150 nodes", snap.nodes.size <= 150)
    }

    @Test
    fun check2_tapTextHitsRightNode() = runTest {
        val before = controller.dumpScreen()
        assertTrue(before.nodes.any { it.text == "Connected · HomeNet" })

        val result = controller.execute(HandCommand.TapText("Wi-Fi"))
        assertTrue(result.isSuccess)

        val after = controller.dumpScreen()
        assertTrue(after.nodes.any { it.text == "Off" })
    }

    @Test
    fun check3_unknownLabelReturnsNotFound() = runTest {
        val result = controller.execute(HandCommand.TapText("NonExistentControlXYZ"))
        assertFalse(result.isSuccess)
        assertEquals("not_found", result.code)
    }

    @Test
    fun check4_typeRefusesPasswordNode() = runTest {
        // Navigate to Settings -> Security & Password (focused node isPassword=true)
        val navResult = controller.execute(HandCommand.TapText("Security"))
        assertTrue(navResult.isSuccess)

        val snap = controller.dumpScreen()
        assertTrue(snap.nodes.any { it.isPassword && it.focused })

        val typeResult = controller.execute(HandCommand.TypeText("supersecret123"))
        assertFalse(typeResult.isSuccess)
        assertEquals("password_field", typeResult.code)
    }

    @Test
    fun check5_typeWorksOnNormalEditableField() = runTest {
        controller.jumpDemoScreen(DemoScreen.SETTINGS_HOME)
        val result = controller.execute(HandCommand.TypeText("Bluetooth"))
        assertTrue(result.isSuccess)
        assertTrue(controller.dumpScreen().nodes.any { it.text == "Bluetooth" && it.editable })
    }

    @Test
    fun check6_sensitivePackageAsksConfirm() = runTest {
        val openRes = controller.execute(HandCommand.OpenApp("com.google.android.apps.messaging"))
        assertTrue(openRes.isSuccess)

        val blocked = controller.execute(HandCommand.TypeText("Hello from test"))
        assertFalse(blocked.isSuccess)
        assertEquals("confirm_required", blocked.code)

        val pending = controller.pendingConfirmation.value
        assertNotNull(pending)
        assertEquals("com.google.android.apps.messaging", pending?.packageName)
        assertEquals("type", pending?.command?.actionName)

        // Approving executes the command once
        val approved = controller.approvePendingConfirmation()
        assertNotNull(approved)
        assertTrue(approved!!.isSuccess)
        assertNull(controller.pendingConfirmation.value)

        // Subsequent sensitive tap asks confirm again, and cancel logs "cancelled"
        val tapBlocked = controller.execute(HandCommand.TapText("Send"))
        assertEquals("confirm_required", tapBlocked.code)
        controller.cancelPendingConfirmation()
        assertNull(controller.pendingConfirmation.value)
        assertEquals("cancelled", controller.logs.value.first().resultCode)
    }

    @Test
    fun check7_killBlocksAllHandCommands() = runTest {
        controller.setKilled(true)
        val commands = listOf(
            HandCommand.TapText("Wi-Fi"),
            HandCommand.TapXY(100f, 500f),
            HandCommand.Swipe(100f, 1000f, 100f, 400f, 250L),
            HandCommand.TypeText("blocked"),
            HandCommand.Back,
            HandCommand.Home,
            HandCommand.OpenApp("com.android.deskclock"),
        )
        for (cmd in commands) {
            val res = controller.execute(cmd)
            assertFalse("Expected killed for ${cmd.actionName}", res.isSuccess)
            assertEquals("killed", res.code)
        }
        // Kill also overrides sensitive package confirmation
        controller.jumpDemoScreen(DemoScreen.MESSAGES)
        val msgRes = controller.execute(HandCommand.TypeText("override check"))
        assertEquals("killed", msgRes.code)
        assertNull(controller.pendingConfirmation.value)
    }

    @Test
    fun check8_logRecordsAllAndCapsAt50() = runTest {
        controller.clearLogs()
        repeat(60) { i ->
            controller.execute(HandCommand.TapText("Missing_$i"))
        }
        val logs = controller.logs.value
        assertEquals(MAX_LOG_ENTRIES, logs.size)
        assertEquals("not_found", logs.first().resultCode)
        assertTrue(logs.first().command.contains("Missing_59"))
        assertTrue(logs.first().timestampMs > 0L)
    }

    @Test
    fun check9_backHomeOpenAppAndPatternsWork() = runTest {
        assertTrue(controller.execute(HandCommand.OpenApp("com.google.android.deskclock")).isSuccess)
        assertEquals("com.google.android.deskclock", controller.dumpScreen().packageName)

        assertTrue(controller.execute(HandCommand.Back).isSuccess)
        assertEquals("com.android.settings", controller.dumpScreen().packageName)

        assertTrue(controller.execute(HandCommand.Home).isSuccess)
        assertEquals("com.android.launcher3", controller.dumpScreen().packageName)

        // Editable safety pattern check
        assertTrue(controller.addSensitivePattern("deskclock"))
        assertTrue(controller.execute(HandCommand.OpenApp("com.google.android.deskclock")).isSuccess)
        assertEquals("confirm_required", controller.execute(HandCommand.TapText("Alarm")).code)
        controller.cancelPendingConfirmation()
        controller.removeSensitivePattern("deskclock")
        assertTrue(controller.execute(HandCommand.TapText("Alarm")).isSuccess)
        controller.resetSensitivePatterns()
        assertTrue(controller.sensitivePatterns.value.contains("bank"))
    }
}
