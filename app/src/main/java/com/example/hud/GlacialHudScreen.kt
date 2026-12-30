package com.example.hud

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mind.AgentPhase
import com.example.ui.ConsoleViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.voice.VoiceHoldPhase
import com.example.voice.VoiceState
import java.util.Locale
import kotlin.math.sin

private enum class HudChapter(val label: String) {
    CORE("CORE"),
    MISSION("MISSION"),
    SKILLS("SKILLS"),
    ROUTINES("ROUTINES"),
    STREAM("STREAM"),
    SYSTEM("SYSTEM"),
}

private val hudMono = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontFeatureSettings = "tnum",
)

@Composable
fun GlacialHudScreen(
    viewModel: ConsoleViewModel,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onManageNotificationPermission: () -> Unit,
    onRequestMicPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val agentState by viewModel.activeAgentState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val transcript by viewModel.transcript.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val checkpoint by viewModel.checkpoint.collectAsStateWithLifecycle()
    val demoCycle by viewModel.demoCycleEnabled.collectAsStateWithLifecycle()
    val goalInput by viewModel.goalInput.collectAsStateWithLifecycle()
    val tapTextInput by viewModel.tapTextInput.collectAsStateWithLifecycle()
    val typeInput by viewModel.typeInput.collectAsStateWithLifecycle()
    val openAppInput by viewModel.openAppInput.collectAsStateWithLifecycle()
    val newPatternInput by viewModel.newPatternInput.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val lastReplayStatus by viewModel.lastReplayStatus.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val notificationListenerEnabled by viewModel.notificationListenerEnabled.collectAsStateWithLifecycle()
    val notificationPermissionGranted by viewModel.notificationPermissionGranted.collectAsStateWithLifecycle()
    val canDrawOverlay by viewModel.canDrawOverlay.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val virtualDisplayStatus by viewModel.virtualDisplayStatus.collectAsStateWithLifecycle()
    val wakeWordState by viewModel.wakeWordState.collectAsStateWithLifecycle()
    val memoryCount by viewModel.memoryCount.collectAsStateWithLifecycle()
    val tripleCount by viewModel.tripleCount.collectAsStateWithLifecycle()
    val skillEdgeCount by viewModel.skillEdgeCount.collectAsStateWithLifecycle()
    val exploreStatus by viewModel.exploreStatus.collectAsStateWithLifecycle()
    val wakeLockStatus by viewModel.wakeLockStatus.collectAsStateWithLifecycle()
    val riskRecords by viewModel.riskRecords.collectAsStateWithLifecycle()
    val pacingRecords by viewModel.pacingRecords.collectAsStateWithLifecycle()
    val connectionTestResult by viewModel.connectionTestResult.collectAsStateWithLifecycle()

    var activeChapter by remember { mutableStateOf(HudChapter.CORE) }
    var dragDelta by remember { mutableStateOf(0f to 0f) }
    var dragSeq by remember { mutableLongStateOf(0L) }
    val scrollState = rememberScrollState()

    val effectivePhase = if (uiState.isKilled) AgentPhase.KILLED else agentState.phase
    val targetAccent = HudPalette.accentFor(effectivePhase)
    val accent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = 260, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "hud_global_accent",
    )
    val scrollFractionProvider: () -> Float = remember(scrollState) {
        { (scrollState.value / 560f).coerceIn(0f, 1f) }
    }

    val statusBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(HudPalette.VoidBase)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { _, dragAmount ->
                    dragDelta = dragAmount to 0f
                    dragSeq += 1L
                }
            },
    ) {
        val isExpanded = maxWidth >= 840.dp

        // Layer 1: Full-screen offline Igloo.inc WebGL/GLSL v2 3D crystal background
        if (!settings.hudLiteMode) {
            IglooWebGLView(
                phase = effectivePhase,
                accent = accent,
                amplitude = maxOf(agentState.waveformAmplitude, voiceState.micAmplitude),
                chapterIndex = activeChapter.ordinal,
                scrollFraction = 0f,
                liteMode = false,
                dragDelta = dragDelta,
                dragSeq = dragSeq,
                pulseEvents = viewModel.pulseEvents,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // Ultra-light glacial radial gradient backdrop when LITE mode is toggled
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.16f),
                                HudPalette.SlateDeep,
                                HudPalette.VoidBase,
                            ),
                        ),
                    ),
            )
        }

        // Layer 2: Soft atmospheric vignette for crisp Apple glass readability
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            HudPalette.VoidBase.copy(alpha = 0.34f),
                            Color.Transparent,
                            HudPalette.VoidBase.copy(alpha = 0.56f),
                        ),
                    ),
                ),
        )

        // Layer 3: Scrollable Apple Liquid Glass Chapter Content
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(
                    top = statusBarPad + 80.dp,
                    bottom = navBarPad + 116.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Chapter Switcher Pill Bar
            Row(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HudChapter.entries.forEach { chapter ->
                    LiquidGlassPillChip(
                        label = chapter.label,
                        selected = activeChapter == chapter,
                        onClick = { activeChapter = chapter },
                        accent = accent,
                        modifier = Modifier.testTag("hud_chapter_${chapter.label.lowercase()}"),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            val contentModifier = Modifier
                .widthIn(max = if (isExpanded) 1080.dp else 720.dp)
                .fillMaxWidth()

            AnimatedContent(
                targetState = activeChapter,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val ease = androidx.compose.animation.core.FastOutSlowInEasing
                    (slideInHorizontally(tween(220, easing = ease)) { w ->
                        if (forward) w / 10 else -w / 10
                    } + fadeIn(tween(200, easing = ease)) + scaleIn(tween(220, easing = ease), initialScale = 0.98f))
                        .togetherWith(
                            slideOutHorizontally(tween(160, easing = ease)) { w ->
                                if (forward) -w / 12 else w / 12
                            } + fadeOut(tween(140, easing = ease)) + scaleOut(tween(160, easing = ease), targetScale = 0.99f),
                        )
                },
                label = "hud_chapter_anim",
            ) { chapter ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (chapter) {
                        HudChapter.CORE -> {
                            // Leave airy viewport above so the 3D crystal igloo centerpiece shines
                            Spacer(Modifier.height(if (isExpanded) 160.dp else 210.dp))

                            HeroGlacialStatusCard(
                                phase = effectivePhase,
                                goal = agentState.goal,
                                activePackage = agentState.activePackage,
                                shizukuLabel = shizukuStatus.modeLabel,
                                isDemo = settings.useDemoModel,
                                accent = accent,
                                onQuickLaunch = { activeChapter = HudChapter.MISSION },
                                onOpenSkills = { activeChapter = HudChapter.SKILLS },
                                modifier = contentModifier.iglooCardMotion(0, scrollFractionProvider = scrollFractionProvider),
                            )

                            Spacer(Modifier.height(14.dp))

                            if (isExpanded) {
                                Row(modifier = contentModifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    GlacialMissionPanel(
                                        agentState = agentState,
                                        transcript = transcript,
                                        checkpoint = checkpoint,
                                        canResume = viewModel.canResumeCheckpoint(),
                                        goalInput = goalInput,
                                        onGoalInputChange = viewModel::setGoalInput,
                                        onSubmitGoal = viewModel::submitGoalOrQueueMessage,
                                        onResume = viewModel::resumeMission,
                                        onApproveStep = viewModel::approveMindStep,
                                        onCancelStep = viewModel::cancelMindStep,
                                        onContinueHandover = viewModel::continueAfterHandover,
                                        onSaveAsSkill = viewModel::saveCurrentAsSkill,
                                        accent = accent,
                                        modifier = Modifier.weight(1f).iglooCardMotion(1, scrollFractionProvider = scrollFractionProvider),
                                    )
                                    GlacialVitalsPanel(
                                        agentState = agentState,
                                        settings = settings,
                                        shizukuStatus = shizukuStatus,
                                        wakeLockStatus = wakeLockStatus,
                                        demoCycleEnabled = demoCycle,
                                        onToggleLiteMode = { viewModel.setHudLiteMode(!settings.hudLiteMode) },
                                        onToggleDemoCycle = viewModel::toggleDemoStateCycle,
                                        accent = accent,
                                        modifier = Modifier.weight(1f).iglooCardMotion(2, scrollFractionProvider = scrollFractionProvider),
                                    )
                                }
                            } else {
                                GlacialVitalsPanel(
                                    agentState = agentState,
                                    settings = settings,
                                    shizukuStatus = shizukuStatus,
                                    wakeLockStatus = wakeLockStatus,
                                    demoCycleEnabled = demoCycle,
                                    onToggleLiteMode = { viewModel.setHudLiteMode(!settings.hudLiteMode) },
                                    onToggleDemoCycle = viewModel::toggleDemoStateCycle,
                                    accent = accent,
                                    modifier = contentModifier.iglooCardMotion(1, scrollFractionProvider = scrollFractionProvider),
                                )
                            }
                        }

                        HudChapter.MISSION -> {
                            GlacialMissionPanel(
                                agentState = agentState,
                                transcript = transcript,
                                checkpoint = checkpoint,
                                canResume = viewModel.canResumeCheckpoint(),
                                goalInput = goalInput,
                                onGoalInputChange = viewModel::setGoalInput,
                                onSubmitGoal = viewModel::submitGoalOrQueueMessage,
                                onResume = viewModel::resumeMission,
                                onApproveStep = viewModel::approveMindStep,
                                onCancelStep = viewModel::cancelMindStep,
                                onContinueHandover = viewModel::continueAfterHandover,
                                onSaveAsSkill = viewModel::saveCurrentAsSkill,
                                accent = accent,
                                modifier = contentModifier.iglooCardMotion(0, scrollFractionProvider = scrollFractionProvider),
                            )
                        }

                        HudChapter.SKILLS -> {
                            GlacialSkillsPanel(
                                skills = skills,
                                lastReplayStatus = lastReplayStatus,
                                onReplaySkill = viewModel::replaySkill,
                                onDeleteSkill = viewModel::deleteSkill,
                                accent = accent,
                                modifier = contentModifier.iglooCardMotion(0, scrollFractionProvider = scrollFractionProvider),
                            )
                        }

                        HudChapter.ROUTINES -> {
                            GlacialRoutinesAndInboxPanel(
                                routines = routines,
                                notifications = notifications,
                                notificationAccessEnabled = notificationListenerEnabled,
                                onToggleRoutine = viewModel::toggleRoutine,
                                onRunRoutineNow = viewModel::runRoutineNow,
                                onReplyNotification = viewModel::replyToNotification,
                                onOpenNotificationSettings = onOpenNotificationListenerSettings,
                                accent = accent,
                                modifier = contentModifier.iglooCardMotion(0, scrollFractionProvider = scrollFractionProvider),
                            )
                        }

                        HudChapter.STREAM -> {
                            GlacialStreamPanel(
                                actionLogs = uiState.logs,
                                ttsLogs = voiceState.ttsLog,
                                onClearLogs = viewModel::clearLogs,
                                accent = accent,
                                modifier = contentModifier.iglooCardMotion(0, scrollFractionProvider = scrollFractionProvider),
                            )
                        }

                        HudChapter.SYSTEM -> {
                            GlacialSystemPanel(
                                uiState = uiState,
                                settings = settings,
                                voiceState = voiceState,
                                notes = notes,
                                shizukuStatus = shizukuStatus,
                                wakeLockStatus = wakeLockStatus,
                                riskRecords = riskRecords,
                                pacingRecords = pacingRecords,
                                notificationListenerEnabled = notificationListenerEnabled,
                                canDrawOverlay = canDrawOverlay,
                                connectionTestResult = connectionTestResult,
                                tapTextInput = tapTextInput,
                                typeInput = typeInput,
                                openAppInput = openAppInput,
                                newPatternInput = newPatternInput,
                                accent = accent,
                                onSelectProvider = viewModel::selectProvider,
                                onBaseUrlChange = viewModel::setBaseUrl,
                                onModelIdChange = viewModel::setModelId,
                                onVisionModelIdChange = viewModel::setVisionModelId,
                                onVisionEnabledChange = viewModel::setVisionEnabled,
                                onSaveApiKey = viewModel::saveApiKey,
                                onClearApiKey = viewModel::clearApiKey,
                                onTestConnection = viewModel::testProviderConnection,
                                onUseDemoModelChange = viewModel::setUseDemoModel,
                                onMaxRoundsChange = viewModel::setMaxRounds,
                                onAddNote = viewModel::addNote,
                                onClearNotes = viewModel::clearNotes,
                                onDemoModeChange = viewModel::setDemoMode,
                                onJumpDemoScreen = viewModel::jumpDemoScreen,
                                onDumpScreen = viewModel::dumpScreen,
                                onBack = viewModel::runBack,
                                onHome = viewModel::runHome,
                                onOpenNotificationsShade = viewModel::openNotificationsShade,
                                onLockScreen = viewModel::lockDeviceScreen,
                                onScroll = viewModel::scrollScreen,
                                onTapTextInputChange = viewModel::setTapTextInput,
                                onRunTapText = { viewModel.runTapText() },
                                onTypeInputChange = viewModel::setTypeInput,
                                onRunType = viewModel::runType,
                                onOpenAppInputChange = viewModel::setOpenAppInput,
                                onRunOpenApp = viewModel::runOpenApp,
                                onRunOsAlarm = viewModel::runOsAlarm,
                                onRunOsTimer = viewModel::runOsTimer,
                                onWriteClipboard = viewModel::writeClipboard,
                                onVoiceEnabledChange = viewModel::setVoiceEnabled,
                                onUseDemoVoiceChange = viewModel::setUseDemoVoice,
                                onAutoSendOnReleaseChange = viewModel::setAutoSendOnRelease,
                                onTtsPitchChange = viewModel::setTtsPitch,
                                onTtsRateChange = viewModel::setTtsRate,
                                onTestSpeak = viewModel::testSpeakFemaleVoice,
                                onRequestMicPermission = onRequestMicPermission,
                                onBubbleEnabledChange = viewModel::setBubbleEnabled,
                                onShizukuEnabledChange = viewModel::setShizukuEnabled,
                                onRequestShizukuPermission = viewModel::requestShizukuPermission,
                                onRunShizukuSelfTest = viewModel::runShizukuSelfTest,
                                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                                onOpenOverlaySettings = onOpenOverlaySettings,
                                onOpenDeveloperSettings = onOpenDeveloperSettings,
                                onOpenBatterySettings = onOpenBatterySettings,
                                notificationPermissionGranted = notificationPermissionGranted,
                                onManageNotificationPermission = onManageNotificationPermission,
                                onNewPatternInputChange = viewModel::setNewPatternInput,
                                onAddPattern = viewModel::addSensitivePattern,
                                onRemovePattern = viewModel::removeSensitivePattern,
                                onResetPatterns = viewModel::resetSensitivePatterns,
                                virtualDisplayLabel = virtualDisplayStatus.label,
                                wakeWordStatusNote = wakeWordState.statusNote,
                                memoryCount = memoryCount,
                                tripleCount = tripleCount,
                                skillEdgeCount = skillEdgeCount,
                                exploreStatus = exploreStatus,
                                onCompressedDslChange = viewModel::setCompressedDslEnabled,
                                onVirtualDisplayChange = viewModel::setVirtualDisplayEnabled,
                                onWakeWordChange = { enabled ->
                                    if (enabled) onRequestMicPermission()
                                    viewModel.setWakeWordEnabled(enabled)
                                },
                                onExploreApp = { viewModel.exploreTargetApp() },
                                onClearMemory = viewModel::clearMemory,
                                modifier = contentModifier.iglooCardMotion(0, scrollFractionProvider = scrollFractionProvider),
                            )
                        }
                    }
                }
            }
        }

        // Layer 4: Floating Apple Liquid Glass Top Status Pill
        TopGlassHeaderBar(
            phase = effectivePhase,
            isKilled = uiState.isKilled,
            liteMode = settings.hudLiteMode,
            accent = accent,
            onToggleLite = { viewModel.setHudLiteMode(!settings.hudLiteMode) },
            onToggleKill = viewModel::toggleKillSwitch,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = statusBarPad + 10.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 760.dp)
                .fillMaxWidth(),
        )

        // Layer 5: Floating v0.4.8 Hold-to-Talk Slide-Gesture Overlay
        AnimatedVisibility(
            visible = voiceState.holdPhase != VoiceHoldPhase.IDLE,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navBarPad + 98.dp, start = 20.dp, end = 20.dp),
        ) {
            VoiceHoldGestureOverlay(voiceState = voiceState, accent = accent)
        }

        // Layer 6: Floating Apple Liquid Glass Hold-to-Talk Dock
        HoldToTalkGlassDock(
            voiceState = voiceState,
            accent = accent,
            onPressStart = {
                if (!settings.useDemoVoice) onRequestMicPermission()
                viewModel.startHoldToTalk()
            },
            onDragUpDp = { dp -> viewModel.updateVoiceSlideOffset(dp) },
            onRelease = viewModel::releaseHoldToTalk,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navBarPad + 14.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth(),
        )

        // WP-01 Sensitive Package Confirmation Dialog
        val pending = uiState.pendingConfirmation
        if (pending != null) {
            AlertDialog(
                onDismissRequest = viewModel::cancelConfirmation,
                containerColor = HudPalette.SlateDeep,
                title = {
                    Text(
                        "Confirm Protected Action",
                        color = HudPalette.AlertAmber,
                        style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    )
                },
                text = {
                    Text(
                        "Package \"${pending.packageName}\" matched guard \"${pending.matchedPattern}\".\n" +
                            "Action: ${pending.command.summary}",
                        color = HudPalette.IceWhite,
                        style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = viewModel::approveConfirmation,
                        modifier = Modifier.testTag("confirm_dialog_allow"),
                    ) {
                        Text("ALLOW ONCE", color = HudPalette.AlertAmber, style = hudMono)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::cancelConfirmation,
                        modifier = Modifier.testTag("confirm_dialog_cancel"),
                    ) {
                        Text("CANCEL", color = HudPalette.TextSecondary, style = hudMono)
                    }
                },
            )
        }
    }
}

@Composable
private fun TopGlassHeaderBar(
    phase: AgentPhase,
    isKilled: Boolean,
    liteMode: Boolean,
    accent: Color,
    onToggleLite: () -> Unit,
    onToggleKill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val killAccent = if (isKilled) HudPalette.ActingMint else HudPalette.CrimsonAbort
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        accent = if (isKilled) HudPalette.KilledHairline else accent,
        frostAlpha = 0.44f,
        elevation = 18.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhaseDot(if (isKilled) HudPalette.KilledHairline else accent)
                Spacer(Modifier.width(9.dp))
                Text(
                    text = "FERI",
                    color = HudPalette.IceWhite,
                    style = TextStyle(
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.4.sp,
                    ),
                )
                Spacer(Modifier.width(10.dp))
                ScrambleText(
                    text = phase.name,
                    color = if (isKilled) HudPalette.KilledHairline else accent,
                    style = hudMono.copy(fontSize = 10.sp, letterSpacing = 0.9.sp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiquidGlassPillChip(
                    label = if (liteMode) "LITE" else "3D",
                    selected = !liteMode,
                    onClick = onToggleLite,
                    accent = accent,
                    modifier = Modifier.testTag("hud_top_lite_btn"),
                )
                LiquidGlassButton(
                    label = if (isKilled) "RESET" else "KILL",
                    onClick = onToggleKill,
                    accent = killAccent,
                    filled = !isKilled,
                    contentColor = if (isKilled) HudPalette.IceWhite else HudPalette.VoidBase,
                    modifier = Modifier.testTag("kill_switch_toggle"),
                )
            }
        }
    }
}

@Composable
private fun HeroGlacialStatusCard(
    phase: AgentPhase,
    goal: String,
    activePackage: String,
    shizukuLabel: String,
    isDemo: Boolean,
    accent: Color,
    onQuickLaunch: () -> Unit,
    onOpenSkills: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidGlassCard(
        accent = accent,
        cornerRadius = 28.dp,
        frostAlpha = 0.34f,
        contentPadding = PaddingValues(18.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiquidGlassBadge(label = if (isDemo) "DEMO SANDBOX" else "LIVE AGENT", accent = accent)
            Text(text = shizukuLabel, color = HudPalette.TextMuted, style = hudMono.copy(fontSize = 10.sp))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (goal.isBlank()) "Standing by, Ekansh." else goal,
            color = HudPalette.IceWhite,
            style = TextStyle(
                fontFamily = SpaceGroteskFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 27.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${phase.name} • $activePackage",
            color = HudPalette.TextSecondary,
            style = hudMono,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidGlassButton(
                label = "NEW MISSION",
                onClick = onQuickLaunch,
                accent = accent,
                filled = true,
                modifier = Modifier.weight(1f),
            )
            LiquidGlassButton(
                label = "SKILL MAPS",
                onClick = onOpenSkills,
                accent = HudPalette.GlacialBlue,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HoldToTalkGlassDock(
    voiceState: VoiceState,
    accent: Color,
    onPressStart: () -> Unit,
    onDragUpDp: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dockAccent = when (voiceState.holdPhase) {
        VoiceHoldPhase.SLIDE_SEND -> HudPalette.ActingMint
        VoiceHoldPhase.SLIDE_CANCEL -> HudPalette.CrimsonAbort
        VoiceHoldPhase.RECORDING, VoiceHoldPhase.ARMING_250MS -> HudPalette.ListeningTungsten
        VoiceHoldPhase.IDLE -> accent
    }

    LiquidGlassSurface(
        modifier = modifier
            .testTag("hold_to_talk_button")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startY = down.position.y
                    onPressStart()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val dragUpPx = (startY - change.position.y).coerceAtLeast(0f)
                        val dragUpDp = with(density) { dragUpPx.toDp().value }
                        onDragUpDp(dragUpDp)
                        if (!change.pressed) {
                            onRelease()
                            break
                        }
                    }
                }
            },
        shape = RoundedCornerShape(999.dp),
        accent = dockAccent,
        frostAlpha = 0.48f,
        elevation = 20.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Mic,
                contentDescription = "Hold to talk",
                tint = dockAccent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = when (voiceState.holdPhase) {
                    VoiceHoldPhase.IDLE -> "HOLD TO SPEAK"
                    VoiceHoldPhase.ARMING_250MS -> "HOLDING..."
                    VoiceHoldPhase.RECORDING -> String.format(Locale.US, "REC 00:%02d / 01:00", voiceState.recordingElapsedSec)
                    VoiceHoldPhase.SLIDE_SEND -> "RELEASE TO SEND"
                    VoiceHoldPhase.SLIDE_CANCEL -> "RELEASE TO CANCEL"
                },
                color = HudPalette.IceWhite,
                style = hudMono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp),
            )
        }
    }
}

@Composable
private fun VoiceHoldGestureOverlay(
    voiceState: VoiceState,
    accent: Color,
) {
    val overlayAccent = when (voiceState.holdPhase) {
        VoiceHoldPhase.SLIDE_SEND -> HudPalette.ActingMint
        VoiceHoldPhase.SLIDE_CANCEL -> HudPalette.CrimsonAbort
        else -> HudPalette.ListeningTungsten
    }
    val inf = rememberInfiniteTransition(label = "wave")
    val wavePhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_phase",
    )

    LiquidGlassCard(
        accent = overlayAccent,
        cornerRadius = 24.dp,
        frostAlpha = 0.56f,
        contentPadding = PaddingValues(16.dp),
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when (voiceState.holdPhase) {
                    VoiceHoldPhase.ARMING_250MS -> "ARMING (250MS)"
                    VoiceHoldPhase.RECORDING -> "SLIDE ↑ SEND  •  ↑↑ CANCEL"
                    VoiceHoldPhase.SLIDE_SEND -> "SEND IMMEDIATELY"
                    VoiceHoldPhase.SLIDE_CANCEL -> "DISCARD UTTERANCE"
                    VoiceHoldPhase.IDLE -> ""
                },
                color = overlayAccent,
                style = hudMono.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.9.sp),
            )
            Text(
                text = String.format(Locale.US, "%02d/60s", voiceState.recordingElapsedSec),
                color = HudPalette.IceWhite,
                style = hudMono,
            )
        }
        Spacer(Modifier.height(10.dp))
        // Liquid frosted waveform bars
        Row(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val baseAmp = voiceState.micAmplitude.coerceIn(0.18f, 1f)
            for (i in 0 until 24) {
                val h = (0.22f + 0.78f * baseAmp * (0.5f + 0.5f * sin(wavePhase + i * 0.48f))).coerceIn(0.15f, 1f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height((30f * h).dp)
                        .clip(CircleShape)
                        .background(overlayAccent.copy(alpha = 0.75f)),
                )
            }
        }
        if (voiceState.partialText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "\"${voiceState.partialText}\"",
                color = HudPalette.IceWhite,
                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 14.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (voiceState.autoSendOnRelease) "Auto-send on release: ON" else "Slide up to send",
                color = accent.copy(alpha = 0.8f),
                style = hudMono.copy(fontSize = 10.sp),
            )
        }
    }
}
