package com.example.hud

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.demo.DemoScreen
import com.example.mind.ConnectionTestResult
import com.example.mind.FeriSettingsSnapshot
import com.example.mind.MindNote
import com.example.mind.ProviderCatalog
import com.example.tools.AppPacingRecord
import com.example.tools.AppRiskLevel
import com.example.tools.AppRiskRecord
import com.example.tools.ShizukuStatus
import com.example.tools.WakeLockStatus
import com.example.ui.ConsoleUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.voice.VoiceState
import java.util.Locale

private enum class SystemSubTab(val label: String) {
    MIND("MIND"),
    HANDS("HANDS"),
    VOICE("VOICE"),
    BRIDGE("BRIDGE"),
}

private val sysMono = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontFeatureSettings = "tnum",
)

@Composable
fun GlacialSystemPanel(
    uiState: ConsoleUiState,
    settings: FeriSettingsSnapshot,
    voiceState: VoiceState,
    notes: List<MindNote>,
    shizukuStatus: ShizukuStatus,
    wakeLockStatus: WakeLockStatus,
    riskRecords: List<AppRiskRecord>,
    pacingRecords: List<AppPacingRecord>,
    notificationListenerEnabled: Boolean,
    canDrawOverlay: Boolean,
    connectionTestResult: ConnectionTestResult?,
    tapTextInput: String,
    typeInput: String,
    openAppInput: String,
    newPatternInput: String,
    accent: Color,
    onSelectProvider: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelIdChange: (String) -> Unit,
    onVisionModelIdChange: (String) -> Unit,
    onVisionEnabledChange: (Boolean) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onUseDemoModelChange: (Boolean) -> Unit,
    onMaxRoundsChange: (Int) -> Unit,
    onAddNote: (String) -> Unit,
    onClearNotes: () -> Unit,
    onDemoModeChange: (Boolean) -> Unit,
    onJumpDemoScreen: (DemoScreen) -> Unit,
    onDumpScreen: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenNotificationsShade: () -> Unit,
    onLockScreen: () -> Unit,
    onScroll: (Boolean) -> Unit,
    onTapTextInputChange: (String) -> Unit,
    onRunTapText: () -> Unit,
    onTypeInputChange: (String) -> Unit,
    onRunType: () -> Unit,
    onOpenAppInputChange: (String) -> Unit,
    onRunOpenApp: () -> Unit,
    onRunOsAlarm: () -> Unit,
    onRunOsTimer: () -> Unit,
    onWriteClipboard: (String) -> Unit,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onUseDemoVoiceChange: (Boolean) -> Unit,
    onAutoSendOnReleaseChange: (Boolean) -> Unit,
    onTtsPitchChange: (Float) -> Unit,
    onTtsRateChange: (Float) -> Unit,
    onTestSpeak: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onBubbleEnabledChange: (Boolean) -> Unit,
    onShizukuEnabledChange: (Boolean) -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onRunShizukuSelfTest: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    notificationPermissionGranted: Boolean,
    onManageNotificationPermission: () -> Unit,
    onNewPatternInputChange: (String) -> Unit,
    onAddPattern: () -> Unit,
    onRemovePattern: (String) -> Unit,
    onResetPatterns: () -> Unit,
    virtualDisplayLabel: String = "MAIN DISPLAY (0)",
    wakeWordStatusNote: String = "OFF",
    memoryCount: Int = 0,
    tripleCount: Int = 0,
    skillEdgeCount: Int = 0,
    exploreStatus: String = "",
    onCompressedDslChange: (Boolean) -> Unit = {},
    onVirtualDisplayChange: (Boolean) -> Unit = {},
    onWakeWordChange: (Boolean) -> Unit = {},
    onExploreApp: () -> Unit = {},
    onClearMemory: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var activeSubTab by remember { mutableStateOf(SystemSubTab.MIND) }

    LiquidGlassCard(accent = accent, modifier = modifier) {
        LiquidGlassSectionHeader(
            eyebrow = "SYSTEM // CONTROL MATRIX",
            title = "Configuration",
            accent = accent,
            trailing = {
                LiquidGlassBadge(
                    label = if (settings.useDemoModel) "DEMO BRAIN" else settings.providerId.uppercase(),
                    accent = accent,
                )
            },
        )
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SystemSubTab.entries.forEach { tab ->
                LiquidGlassPillChip(
                    label = tab.label,
                    selected = activeSubTab == tab,
                    onClick = { activeSubTab = tab },
                    accent = accent,
                    modifier = Modifier.testTag("sys_tab_${tab.label.lowercase()}"),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            targetState = activeSubTab,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val ease = androidx.compose.animation.core.FastOutSlowInEasing
                (slideInHorizontally(tween(200, easing = ease)) { w ->
                    if (forward) w / 10 else -w / 10
                } + fadeIn(tween(180, easing = ease)) + scaleIn(tween(200, easing = ease), initialScale = 0.985f))
                    .togetherWith(
                        slideOutHorizontally(tween(140, easing = ease)) { w ->
                            if (forward) -w / 12 else w / 12
                        } + fadeOut(tween(120, easing = ease)) + scaleOut(tween(140, easing = ease), targetScale = 0.99f),
                    )
            },
            label = "sys_subtab_anim",
        ) { tab ->
            when (tab) {
                SystemSubTab.MIND -> MindSettingsSection(
                    settings = settings,
                    notes = notes,
                    connectionTestResult = connectionTestResult,
                    accent = accent,
                    onSelectProvider = onSelectProvider,
                    onBaseUrlChange = onBaseUrlChange,
                    onModelIdChange = onModelIdChange,
                    onVisionModelIdChange = onVisionModelIdChange,
                    onVisionEnabledChange = onVisionEnabledChange,
                    onSaveApiKey = onSaveApiKey,
                    onClearApiKey = onClearApiKey,
                    onTestConnection = onTestConnection,
                    onUseDemoModelChange = onUseDemoModelChange,
                    onMaxRoundsChange = onMaxRoundsChange,
                    onAddNote = onAddNote,
                    onClearNotes = onClearNotes,
                    memoryCount = memoryCount,
                    tripleCount = tripleCount,
                    onCompressedDslChange = onCompressedDslChange,
                    onClearMemory = onClearMemory,
                )

                SystemSubTab.HANDS -> HandsSettingsSection(
                    uiState = uiState,
                    tapTextInput = tapTextInput,
                    typeInput = typeInput,
                    openAppInput = openAppInput,
                    accent = accent,
                    onDemoModeChange = onDemoModeChange,
                    onJumpDemoScreen = onJumpDemoScreen,
                    onDumpScreen = onDumpScreen,
                    onBack = onBack,
                    onHome = onHome,
                    onOpenNotificationsShade = onOpenNotificationsShade,
                    onLockScreen = onLockScreen,
                    onScroll = onScroll,
                    onTapTextInputChange = onTapTextInputChange,
                    onRunTapText = onRunTapText,
                    onTypeInputChange = onTypeInputChange,
                    onRunType = onRunType,
                    onOpenAppInputChange = onOpenAppInputChange,
                    onRunOpenApp = onRunOpenApp,
                    onRunOsAlarm = onRunOsAlarm,
                    onRunOsTimer = onRunOsTimer,
                    onWriteClipboard = onWriteClipboard,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                )

                SystemSubTab.VOICE -> VoiceSettingsSection(
                    settings = settings,
                    voiceState = voiceState,
                    accent = accent,
                    onVoiceEnabledChange = onVoiceEnabledChange,
                    onUseDemoVoiceChange = onUseDemoVoiceChange,
                    onAutoSendOnReleaseChange = onAutoSendOnReleaseChange,
                    onTtsPitchChange = onTtsPitchChange,
                    onTtsRateChange = onTtsRateChange,
                    onTestSpeak = onTestSpeak,
                    onRequestMicPermission = onRequestMicPermission,
                    wakeWordStatusNote = wakeWordStatusNote,
                    onWakeWordChange = onWakeWordChange,
                )

                SystemSubTab.BRIDGE -> BridgeSettingsSection(
                    uiState = uiState,
                    settings = settings,
                    shizukuStatus = shizukuStatus,
                    wakeLockStatus = wakeLockStatus,
                    riskRecords = riskRecords,
                    pacingRecords = pacingRecords,
                    notificationListenerEnabled = notificationListenerEnabled,
                    canDrawOverlay = canDrawOverlay,
                    newPatternInput = newPatternInput,
                    accent = accent,
                    onBubbleEnabledChange = onBubbleEnabledChange,
                    onShizukuEnabledChange = onShizukuEnabledChange,
                    onRequestShizukuPermission = onRequestShizukuPermission,
                    onRunShizukuSelfTest = onRunShizukuSelfTest,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onOpenDeveloperSettings = onOpenDeveloperSettings,
                    onOpenBatterySettings = onOpenBatterySettings,
                    notificationPermissionGranted = notificationPermissionGranted,
                    onManageNotificationPermission = onManageNotificationPermission,
                    onNewPatternInputChange = onNewPatternInputChange,
                    onAddPattern = onAddPattern,
                    onRemovePattern = onRemovePattern,
                    onResetPatterns = onResetPatterns,
                    virtualDisplayLabel = virtualDisplayLabel,
                    skillEdgeCount = skillEdgeCount,
                    exploreStatus = exploreStatus,
                    onVirtualDisplayChange = onVirtualDisplayChange,
                    onExploreApp = onExploreApp,
                )
            }
        }
    }
}

@Composable
private fun MindSettingsSection(
    settings: FeriSettingsSnapshot,
    notes: List<MindNote>,
    connectionTestResult: ConnectionTestResult?,
    accent: Color,
    onSelectProvider: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelIdChange: (String) -> Unit,
    onVisionModelIdChange: (String) -> Unit,
    onVisionEnabledChange: (Boolean) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onUseDemoModelChange: (Boolean) -> Unit,
    onMaxRoundsChange: (Int) -> Unit,
    onAddNote: (String) -> Unit,
    onClearNotes: () -> Unit,
    memoryCount: Int = 0,
    tripleCount: Int = 0,
    onCompressedDslChange: (Boolean) -> Unit = {},
    onClearMemory: () -> Unit = {},
) {
    var apiKeyDraft by remember { mutableStateOf("") }
    var noteDraft by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("PROVIDER PRESETS (11)", color = HudPalette.TextMuted, style = sysMono.copy(letterSpacing = 1.sp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProviderCatalog.presets.forEach { preset ->
                LiquidGlassPillChip(
                    label = preset.label,
                    selected = settings.providerId == preset.id,
                    onClick = { onSelectProvider(preset.id) },
                    accent = accent,
                    modifier = Modifier.testTag("provider_chip_${preset.id}"),
                )
            }
        }

        GlassToggleRow(
            title = "Scripted Demo Brain",
            subtitle = "Runs end-to-end with zero API key",
            checked = settings.useDemoModel,
            onCheckedChange = onUseDemoModelChange,
            accent = accent,
        )

        GlassToggleRow(
            title = "Ultra-Compact DSL & Delta Mode",
            subtitle = "Cuts LLM prompt tokens ~85-90% every round",
            checked = settings.compressedDslEnabled,
            onCheckedChange = onCompressedDslChange,
            accent = accent,
        )

        StatusActionRow(
            title = "Pocket-HippoRAG Memory",
            status = "$memoryCount memories • $tripleCount KG triples (local FTS5 + PPR)",
            ok = memoryCount > 0,
            actionLabel = "CLEAR",
            onAction = onClearMemory,
            accent = HudPalette.GlacialBlue,
        )

        OutlinedTextField(
            value = settings.baseUrl,
            onValueChange = onBaseUrlChange,
            label = { Text("Base URL", style = sysMono) },
            singleLine = true,
            colors = glassFieldColors(accent),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = settings.modelId,
            onValueChange = onModelIdChange,
            label = { Text("Text Model ID", style = sysMono) },
            singleLine = true,
            colors = glassFieldColors(accent),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("settings_model_input"),
        )

        GlassToggleRow(
            title = "Allow Vision Fallback",
            subtitle = if (settings.visionEnabled) "Opt-in multimodal enabled" else "Strictly text-only payloads",
            checked = settings.visionEnabled,
            onCheckedChange = onVisionEnabledChange,
            accent = accent,
        )

        if (settings.visionEnabled) {
            OutlinedTextField(
                value = settings.visionModelId,
                onValueChange = onVisionModelIdChange,
                label = { Text("Vision Model ID", style = sysMono) },
                singleLine = true,
                colors = glassFieldColors(accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedTextField(
            value = apiKeyDraft,
            onValueChange = { apiKeyDraft = it },
            label = {
                Text(
                    if (settings.hasApiKey) "API Key stored in Keystore Vault (enter to replace)" else "API Key (encrypted at rest)",
                    style = sysMono,
                )
            },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            colors = glassFieldColors(accent),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("settings_apikey_input"),
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidGlassButton(
                label = "SAVE KEY",
                onClick = {
                    if (apiKeyDraft.isNotBlank()) {
                        onSaveApiKey(apiKeyDraft.trim())
                        apiKeyDraft = ""
                    }
                },
                accent = accent,
                filled = true,
                modifier = Modifier.weight(1f).testTag("settings_save_key"),
            )
            LiquidGlassButton(
                label = "CLEAR",
                onClick = onClearApiKey,
                accent = HudPalette.CrimsonAbort,
                enabled = settings.hasApiKey,
                modifier = Modifier.weight(0.7f),
            )
            LiquidGlassButton(
                label = "TEST",
                onClick = {
                    if (apiKeyDraft.isNotBlank()) {
                        onSaveApiKey(apiKeyDraft.trim())
                        apiKeyDraft = ""
                    } else {
                        onTestConnection()
                    }
                },
                accent = HudPalette.ActingMint,
                modifier = Modifier.weight(0.8f).testTag("settings_test_connection"),
            )
        }

        if (connectionTestResult != null) {
            val resColor = if (connectionTestResult.ok) HudPalette.ActingMint else HudPalette.CrimsonAbort
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(resColor.copy(alpha = 0.12f))
                    .border(1.dp, resColor.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                Text(
                    text = "${connectionTestResult.providerLabel} • ${connectionTestResult.latencyMs}ms — ${connectionTestResult.message}",
                    color = HudPalette.IceWhite,
                    style = sysMono,
                )
            }
        }

        Column {
            Text(
                text = "MAX ROUNDS: ${settings.maxRounds}",
                color = HudPalette.TextSecondary,
                style = sysMono,
            )
            Slider(
                value = settings.maxRounds.toFloat(),
                onValueChange = { onMaxRoundsChange(it.toInt()) },
                valueRange = 5f..80f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("PERSISTENT NOTES (${notes.size})", color = HudPalette.TextMuted, style = sysMono)
            if (notes.isNotEmpty()) {
                LiquidGlassButton(label = "CLEAR NOTES", onClick = onClearNotes, accent = HudPalette.TextMuted)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                label = { Text("Note carried across tasks", style = sysMono) },
                singleLine = true,
                colors = glassFieldColors(accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            LiquidGlassButton(
                label = "ADD",
                onClick = {
                    if (noteDraft.isNotBlank()) {
                        onAddNote(noteDraft)
                        noteDraft = ""
                    }
                },
                accent = accent,
            )
        }
        notes.takeLast(5).forEach { n ->
            Text(
                text = "• ${n.text}",
                color = HudPalette.TextSecondary,
                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 12.sp),
            )
        }
    }
}

@Composable
private fun HandsSettingsSection(
    uiState: ConsoleUiState,
    tapTextInput: String,
    typeInput: String,
    openAppInput: String,
    accent: Color,
    onDemoModeChange: (Boolean) -> Unit,
    onJumpDemoScreen: (DemoScreen) -> Unit,
    onDumpScreen: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenNotificationsShade: () -> Unit,
    onLockScreen: () -> Unit,
    onScroll: (Boolean) -> Unit,
    onTapTextInputChange: (String) -> Unit,
    onRunTapText: () -> Unit,
    onTypeInputChange: (String) -> Unit,
    onRunType: () -> Unit,
    onOpenAppInputChange: (String) -> Unit,
    onRunOpenApp: () -> Unit,
    onRunOsAlarm: () -> Unit,
    onRunOsTimer: () -> Unit,
    onWriteClipboard: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassToggleRow(
            title = "Use In-Memory Demo Device",
            subtitle = if (uiState.demoMode) "Simulated screen and actions; no device changes" else if (uiState.serviceConnected) "Live device control via Accessibility" else if (uiState.accessibilityEnabledInSettings) "Enabled in Settings; waiting for service connection" else "Enable the Accessibility service to control this device",
            checked = uiState.demoMode,
            onCheckedChange = onDemoModeChange,
            accent = accent,
        )

        if (!uiState.serviceConnected) {
            LiquidGlassButton(
                label = "OPEN ACCESSIBILITY SETTINGS",
                onClick = onOpenAccessibilitySettings,
                accent = HudPalette.AlertAmber,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (uiState.demoMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    DemoScreen.SETTINGS_HOME to "SET",
                    DemoScreen.SETTINGS_SECURITY to "PW",
                    DemoScreen.MESSAGES to "MSG",
                    DemoScreen.CLOCK to "CLK",
                ).forEach { (screen, label) ->
                    LiquidGlassPillChip(
                        label = label,
                        selected = uiState.currentDemoScreen == screen,
                        onClick = { onJumpDemoScreen(screen) },
                        accent = accent,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton("DUMP", onDumpScreen, accent = accent, modifier = Modifier.weight(1f))
            LiquidGlassButton("BACK", onBack, accent = accent, modifier = Modifier.weight(1f))
            LiquidGlassButton("HOME", onHome, accent = accent, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton("NOTIFS", onOpenNotificationsShade, accent = accent, modifier = Modifier.weight(1f))
            LiquidGlassButton("SCROLL", { onScroll(true) }, accent = accent, modifier = Modifier.weight(1f))
            LiquidGlassButton("LOCK", onLockScreen, accent = HudPalette.AlertAmber, modifier = Modifier.weight(1f))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = tapTextInput,
                onValueChange = onTapTextInputChange,
                label = { Text("tap_text", style = sysMono) },
                singleLine = true,
                colors = glassFieldColors(accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            LiquidGlassButton("TAP", onRunTapText, accent = accent, filled = true)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = typeInput,
                onValueChange = onTypeInputChange,
                label = { Text("type (refuses password)", style = sysMono) },
                singleLine = true,
                colors = glassFieldColors(accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            LiquidGlassButton("TYPE", onRunType, accent = accent)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = openAppInput,
                onValueChange = onOpenAppInputChange,
                label = { Text("open_app package", style = sysMono) },
                singleLine = true,
                colors = glassFieldColors(accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            LiquidGlassButton("OPEN", onRunOpenApp, accent = accent)
        }

        Text("ZERO-TAP OS INTENTS", color = HudPalette.TextMuted, style = sysMono.copy(letterSpacing = 1.sp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton("ALARM 07:00", onRunOsAlarm, accent = HudPalette.ActingMint, modifier = Modifier.weight(1f))
            LiquidGlassButton("TIMER 5M", onRunOsTimer, accent = HudPalette.ActingMint, modifier = Modifier.weight(1f))
            LiquidGlassButton("CLIP COPY", { onWriteClipboard("Feri ready for Ekansh") }, accent = accent, modifier = Modifier.weight(1f))
        }

        Text(
            text = "SNAPSHOT: ${uiState.snapshot.packageName} (${uiState.snapshot.nodes.size} nodes)",
            color = HudPalette.TextMuted,
            style = sysMono,
        )
        uiState.snapshot.nodes.take(10).forEach { node ->
            val label = node.displayLabel
            Text(
                text = "• $label ${if (node.isPassword) "[PASSWORD]" else if (node.clickable) "[CLICK]" else ""}",
                color = if (node.isPassword) HudPalette.HandoverRose else HudPalette.TextSecondary,
                style = sysMono.copy(fontSize = 10.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VoiceSettingsSection(
    settings: FeriSettingsSnapshot,
    voiceState: VoiceState,
    accent: Color,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onUseDemoVoiceChange: (Boolean) -> Unit,
    onAutoSendOnReleaseChange: (Boolean) -> Unit,
    onTtsPitchChange: (Float) -> Unit,
    onTtsRateChange: (Float) -> Unit,
    onTestSpeak: () -> Unit,
    onRequestMicPermission: () -> Unit,
    wakeWordStatusNote: String = "OFF",
    onWakeWordChange: (Boolean) -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassToggleRow(
            title = "Voice Engine",
            subtitle = "Female device TTS + hold-to-talk STT",
            checked = settings.voiceEnabled,
            onCheckedChange = onVoiceEnabledChange,
            accent = accent,
        )
        GlassToggleRow(
            title = "Wake Word \"Feri\" (Offline)",
            subtitle = "Local EnergyVAD / Sherpa-ONNX slot • $wakeWordStatusNote",
            checked = settings.wakeWordEnabled,
            onCheckedChange = {
                if (it) onRequestMicPermission()
                onWakeWordChange(it)
            },
            accent = accent,
        )
        GlassToggleRow(
            title = "Demo Voice Mode",
            subtitle = "Simulated mic waveform with zero mic hardware",
            checked = settings.useDemoVoice,
            onCheckedChange = {
                onUseDemoVoiceChange(it)
                if (!it) onRequestMicPermission()
            },
            accent = accent,
        )
        GlassToggleRow(
            title = "Auto-Send on Release",
            subtitle = "v0.4.8: release sends immediately unless slid up to cancel",
            checked = settings.autoSendOnRelease,
            onCheckedChange = onAutoSendOnReleaseChange,
            accent = accent,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .padding(10.dp),
        ) {
            Column {
                Text("SELECTED FEMALE VOICE", color = HudPalette.TextMuted, style = sysMono.copy(fontSize = 10.sp))
                Text(voiceState.selectedVoiceName, color = HudPalette.IceWhite, style = sysMono)
            }
        }
        Column {
            Text(String.format(Locale.US, "PITCH: %.2f", settings.ttsPitch), color = HudPalette.TextSecondary, style = sysMono)
            Slider(
                value = settings.ttsPitch,
                onValueChange = onTtsPitchChange,
                valueRange = 0.7f..1.4f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            )
            Text(String.format(Locale.US, "RATE: %.2f", settings.ttsRate), color = HudPalette.TextSecondary, style = sysMono)
            Slider(
                value = settings.ttsRate,
                onValueChange = onTtsRateChange,
                valueRange = 0.7f..1.5f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            )
        }
        LiquidGlassButton(
            label = "TEST FEMALE VOICE",
            onClick = onTestSpeak,
            accent = accent,
            filled = true,
            modifier = Modifier.fillMaxWidth().testTag("voice_test_tts_btn"),
        )
    }
}

@Composable
private fun BridgeSettingsSection(
    uiState: ConsoleUiState,
    settings: FeriSettingsSnapshot,
    shizukuStatus: ShizukuStatus,
    wakeLockStatus: WakeLockStatus,
    riskRecords: List<AppRiskRecord>,
    pacingRecords: List<AppPacingRecord>,
    notificationListenerEnabled: Boolean,
    canDrawOverlay: Boolean,
    newPatternInput: String,
    accent: Color,
    onBubbleEnabledChange: (Boolean) -> Unit,
    onShizukuEnabledChange: (Boolean) -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onRunShizukuSelfTest: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    notificationPermissionGranted: Boolean,
    onManageNotificationPermission: () -> Unit,
    onNewPatternInputChange: (String) -> Unit,
    onAddPattern: () -> Unit,
    onRemovePattern: (String) -> Unit,
    onResetPatterns: () -> Unit,
    virtualDisplayLabel: String = "MAIN DISPLAY (0)",
    skillEdgeCount: Int = 0,
    exploreStatus: String = "",
    onVirtualDisplayChange: (Boolean) -> Unit = {},
    onExploreApp: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusActionRow(
            "Accessibility Service",
            when {
                uiState.serviceConnected -> "CONNECTED"
                uiState.accessibilityEnabledInSettings -> "ENABLED, DISCONNECTED"
                else -> "OFF"
            },
            uiState.serviceConnected,
            "OPEN",
            onOpenAccessibilitySettings,
            accent,
        )
        StatusActionRow("Notification Listener", if (notificationListenerEnabled) "ACTIVE" else "OFF", notificationListenerEnabled, "OPEN", onOpenNotificationListenerSettings, accent)
        StatusActionRow(
            "Foreground Task Notifications",
            if (notificationPermissionGranted) "GRANTED" else "NEED PERM",
            notificationPermissionGranted,
            if (notificationPermissionGranted) "MANAGE" else "ALLOW",
            onManageNotificationPermission,
            accent,
        )
        StatusActionRow("Floating Overlay Bubble", if (canDrawOverlay) "GRANTED" else "NEED PERM", canDrawOverlay, "ALLOW", onOpenOverlaySettings, accent)
        StatusActionRow(
            "Doze Battery Exemption",
            if (wakeLockStatus.ignoringBatteryOptimizations) "EXEMPT (UNDISTURBED)" else "OPTIMIZED (MAY SLEEP)",
            wakeLockStatus.ignoringBatteryOptimizations,
            "EXEMPT",
            onOpenBatterySettings,
            accent,
        )

        GlassToggleRow(
            title = "Virtual Display Mode (Shizuku)",
            subtitle = "Background headless display • $virtualDisplayLabel",
            checked = settings.virtualDisplayEnabled,
            onCheckedChange = onVirtualDisplayChange,
            accent = accent,
        )

        StatusActionRow(
            title = "Auto Skill Graph Explorer",
            status = exploreStatus.ifBlank { "$skillEdgeCount mapped edges (0 LLM tokens)" },
            ok = skillEdgeCount > 0,
            actionLabel = "EXPLORE",
            onAction = onExploreApp,
            accent = HudPalette.ActingMint,
        )

        GlassToggleRow(
            title = "Show Floating Bubble During Tasks",
            subtitle = "Draggable frosted pill with quick return & KILL notification",
            checked = settings.bubbleEnabled,
            onCheckedChange = onBubbleEnabledChange,
            accent = accent,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                .padding(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("SHIZUKU BINDER API 13.1.5", color = accent, style = sysMono.copy(fontWeight = FontWeight.SemiBold))
                Text(
                    text = "${shizukuStatus.modeLabel} • BINDER:${if (shizukuStatus.binderAlive) "ALIVE" else "OFF"} • PERM:${if (shizukuStatus.permissionGranted) "YES" else "NO"} • UID:${shizukuStatus.uid}",
                    color = HudPalette.IceWhite,
                    style = sysMono.copy(fontSize = 10.sp),
                )
                if (shizukuStatus.lastCommandResult.isNotBlank()) {
                    Text(
                        text = shizukuStatus.lastCommandResult,
                        color = HudPalette.ActingMint,
                        style = sysMono.copy(fontSize = 10.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    shizukuStatus.pairingHint,
                    color = HudPalette.TextSecondary,
                    style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 12.sp),
                )
                GlassToggleRow(
                    title = "Enable Shizuku Bridge Mode",
                    subtitle = if (shizukuStatus.installed) "Shizuku package detected (v${shizukuStatus.version})" else "Not installed; shell commands remain unavailable",
                    checked = settings.shizukuEnabled,
                    onCheckedChange = onShizukuEnabledChange,
                    accent = accent,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LiquidGlassButton(
                        label = when {
                            shizukuStatus.running -> "CONNECTED"
                            shizukuStatus.binderAlive && shizukuStatus.permissionGranted -> "ENABLE BRIDGE"
                            shizukuStatus.binderAlive -> "GRANT PERM"
                            shizukuStatus.installed -> "OPEN SHIZUKU"
                            else -> "GET SHIZUKU"
                        },
                        onClick = onRequestShizukuPermission,
                        accent = if (shizukuStatus.permissionGranted) HudPalette.ActingMint else accent,
                        filled = !shizukuStatus.permissionGranted,
                        modifier = Modifier.weight(1f).testTag("shizuku_grant_btn"),
                    )
                    LiquidGlassButton(
                        label = "TEST SHELL",
                        onClick = onRunShizukuSelfTest,
                        accent = HudPalette.ActingMint,
                        modifier = Modifier.weight(1f).testTag("shizuku_test_btn"),
                    )
                }
                LiquidGlassButton(
                    label = "OPEN DEVELOPER OPTIONS",
                    onClick = onOpenDeveloperSettings,
                    accent = accent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // PhoneGo v0.4.9 Atomic Risk & Pacing Store readout
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                .padding(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "RISK & CRAWL PACING (${riskRecords.size} / ${pacingRecords.size})",
                    color = accent,
                    style = sysMono.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp),
                )
                riskRecords.take(5).forEach { rec ->
                    val rc = when (rec.level) {
                        AppRiskLevel.HIGH_RISK -> HudPalette.CrimsonAbort
                        AppRiskLevel.CONFIRM -> HudPalette.AlertAmber
                        AppRiskLevel.SAFE -> HudPalette.ActingMint
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = rec.packageName.substringAfterLast('.'),
                            color = HudPalette.IceWhite,
                            style = sysMono.copy(fontSize = 10.sp),
                        )
                        Text(
                            text = "${rec.level.name} (${rec.strikes}x)",
                            color = rc,
                            style = sysMono.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                pacingRecords.take(3).forEach { pac ->
                    Text(
                        text = "${pac.packageName.substringAfterLast('.')}: min ${pac.minDelayMs}ms • max ${pac.maxActionsPerMinute}/m",
                        color = HudPalette.TextMuted,
                        style = sysMono.copy(fontSize = 10.sp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("SENSITIVE PACKAGE GUARDS", color = HudPalette.TextMuted, style = sysMono)
            LiquidGlassButton("RESET", onResetPatterns, accent = HudPalette.TextMuted)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = newPatternInput,
                onValueChange = onNewPatternInputChange,
                label = { Text("pattern (e.g. bank, upi)", style = sysMono) },
                singleLine = true,
                colors = glassFieldColors(accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onAddPattern,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.22f)),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add guard pattern", tint = HudPalette.IceWhite)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            uiState.sensitivePatterns.forEach { pat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(pat, color = HudPalette.IceWhite, style = sysMono, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onRemovePattern(pat) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove $pat", tint = HudPalette.TextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    accent: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = HudPalette.IceWhite,
                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = subtitle,
                color = HudPalette.TextMuted,
                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 11.sp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = HudPalette.IceWhite,
                checkedTrackColor = accent.copy(alpha = 0.55f),
                uncheckedThumbColor = HudPalette.TextMuted,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
            ),
        )
    }
}

@Composable
private fun StatusActionRow(
    title: String,
    status: String,
    ok: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    accent: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = HudPalette.IceWhite,
                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = status,
                color = if (ok) HudPalette.ActingMint else HudPalette.AlertAmber,
                style = sysMono.copy(fontSize = 10.sp),
            )
        }
        LiquidGlassButton(label = actionLabel, onClick = onAction, accent = accent)
    }
}
