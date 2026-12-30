package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.accessibility.FeriAccessibilityService
import com.example.accessibility.RealHandsDriver
import com.example.core.ActionLogEntry
import com.example.core.HandCommand
import com.example.core.HandResult
import com.example.core.HandsController
import com.example.core.PendingConfirmation
import com.example.core.ScreenSnapshot
import com.example.demo.DemoScreen
import com.example.hud.DemoStateDriver
import com.example.mind.ActionPulseEvent
import com.example.mind.AgentState
import com.example.mind.ConnectionTestResult
import com.example.mind.FeriMindEngine
import com.example.mind.FeriSettingsSnapshot
import com.example.mind.FeriSettingsStore
import com.example.mind.FileMindStore
import com.example.mind.MindCheckpoint
import com.example.mind.MindNote
import com.example.mind.MultiProviderMindModel
import com.example.mind.RoundTranscriptEntry
import com.example.mind.TaskStatus
import com.example.tools.AppPacingRecord
import com.example.tools.AppRiskRecord
import com.example.tools.CapturedNotification
import com.example.tools.CompiledSkill
import com.example.tools.FeriAgentService
import com.example.tools.FeriNotificationListener
import com.example.tools.FeriRoutine
import com.example.tools.FeriRoutineWorker
import com.example.tools.OsIntentTools
import com.example.tools.RiskAndPacingStore
import com.example.tools.RoutineScheduler
import com.example.tools.RoutineStore
import com.example.memory.PocketHippoRagStore
import com.example.tools.ShizukuBridge
import com.example.tools.ShizukuStatus
import com.example.tools.SkillGraphEngine
import com.example.tools.SkillMapStore
import com.example.tools.SkillStep
import com.example.tools.TaskWakeLockManager
import com.example.tools.VirtualDisplayController
import com.example.tools.VirtualDisplayStatus
import com.example.tools.WakeLockStatus
import com.example.vision.FeriVisionEngine
import com.example.voice.FeriVoiceEngine
import com.example.voice.FeriWakeWordEngine
import com.example.voice.VoiceState
import com.example.voice.WakeWordState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ConsoleTab {
    CONSOLE,
    NODES,
    LOG,
    SAFETY,
}

data class ConsoleUiState(
    val serviceConnected: Boolean = false,
    val accessibilityEnabledInSettings: Boolean = false,
    val demoMode: Boolean = false,
    val isKilled: Boolean = false,
    val snapshot: ScreenSnapshot = ScreenSnapshot.empty(),
    val logs: List<ActionLogEntry> = emptyList(),
    val sensitivePatterns: List<String> = emptyList(),
    val pendingConfirmation: PendingConfirmation? = null,
    val lastResult: HandResult? = null,
    val currentDemoScreen: DemoScreen = DemoScreen.SETTINGS_HOME,
    val selectedTab: ConsoleTab = ConsoleTab.CONSOLE,
)

class ConsoleViewModel(application: Application) : AndroidViewModel(application) {

    val settingsStore = FeriSettingsStore(application.applicationContext)
    private val mindStore = FileMindStore(application.applicationContext)
    private val realDriver = RealHandsDriver(application.applicationContext)
    private val osIntentTools = OsIntentTools(application.applicationContext)
    private val shizukuBridge = ShizukuBridge(application.applicationContext)
    private val virtualDisplayController = VirtualDisplayController(application.applicationContext, shizukuBridge)
    private val visionEngine = FeriVisionEngine()
    private val memoryStore = PocketHippoRagStore(
        context = application.applicationContext,
        secretRedactor = { settingsStore.redactSecret(PocketHippoRagStore.defaultSecretRedact(it)) },
    )
    private val skillStore = SkillMapStore(application.applicationContext)
    private val skillGraphEngine = SkillGraphEngine(application.applicationContext, skillStore)
    private val routineStore = RoutineStore(application.applicationContext)
    private val riskAndPacingStore = RiskAndPacingStore(application.applicationContext)
    private val wakeLockManager = TaskWakeLockManager(application.applicationContext, viewModelScope)

    val controller = HandsController(
        realDriver = realDriver,
        initialDemoMode = false,
    )

    val demoStateDriver = DemoStateDriver(viewModelScope)

    private val _goalInput = MutableStateFlow("Toggle Wi-Fi and update 07:00 alarm")
    val goalInput: StateFlow<String> = _goalInput.asStateFlow()

    val voiceEngine: FeriVoiceEngine = FeriVoiceEngine(
        context = application.applicationContext,
        settingsStore = settingsStore,
        scope = viewModelScope,
        onPartialText = { partial -> _goalInput.value = partial },
        onFinalUtterance = { text -> handleVoiceUtterance(text) },
        onListeningChanged = { listening, amp ->
            mindEngine.setListeningVisual(listening, amp)
        },
    )

    val wakeWordEngine: FeriWakeWordEngine = FeriWakeWordEngine(
        context = application.applicationContext,
        scope = viewModelScope,
        onWakeDetected = {
            viewModelScope.launch {
                voiceEngine.speak("Yes, Ekansh?")
                voiceEngine.startHoldToTalk(skipArmDelay = true)
            }
        },
        isTtsSpeakingProvider = { voiceEngine.state.value.isSpeaking },
        isHoldTalkActiveProvider = { voiceEngine.state.value.isListening },
    )

    private val multiProviderModel = MultiProviderMindModel(settingsStore)

    val mindEngine: FeriMindEngine = FeriMindEngine(
        handsController = controller,
        store = mindStore,
        settingsStore = settingsStore,
        scope = viewModelScope,
        liveModelProvider = { multiProviderModel },
        onSpeak = { phrase -> voiceEngine.speak(phrase) },
        onKillSilence = {
            voiceEngine.stopImmediately("stop_kill")
            wakeWordEngine.stopOnKill()
            virtualDisplayController.release()
        },
        onRoundHeartbeat = {
            wakeLockManager.pulseRenew()
            refreshRiskAndPacing()
            refreshV1Telemetry()
        },
        riskAndPacingStore = riskAndPacingStore,
        memoryStore = memoryStore,
        skillGraphEngine = skillGraphEngine,
    )

    private val _selectedTab = MutableStateFlow(ConsoleTab.CONSOLE)
    private val _serviceEnabledInSettings = MutableStateFlow(
        FeriAccessibilityService.isEnabledInSettings(application.applicationContext),
    )
    private val _notificationListenerEnabled = MutableStateFlow(
        FeriNotificationListener.isEnabledInSettings(application.applicationContext),
    )
    private val _notificationPermissionGranted = MutableStateFlow(
        hasNotificationPermission(application.applicationContext),
    )
    private val _canDrawOverlay = MutableStateFlow(
        FeriAgentService.canDrawOverlay(application.applicationContext),
    )

    private val _skills = MutableStateFlow(skillStore.loadSkills())
    val skills: StateFlow<List<CompiledSkill>> = _skills.asStateFlow()

    private val _lastReplayStatus = MutableStateFlow<String?>(null)
    val lastReplayStatus: StateFlow<String?> = _lastReplayStatus.asStateFlow()

    private val _routines = MutableStateFlow(routineStore.load())
    val routines: StateFlow<List<FeriRoutine>> = _routines.asStateFlow()

    private val _connectionTestResult = MutableStateFlow<ConnectionTestResult?>(null)
    val connectionTestResult: StateFlow<ConnectionTestResult?> = _connectionTestResult.asStateFlow()

    private val _tapTextInput = MutableStateFlow("Wi-Fi")
    val tapTextInput: StateFlow<String> = _tapTextInput.asStateFlow()

    private val _typeInput = MutableStateFlow("hello FeriHands")
    val typeInput: StateFlow<String> = _typeInput.asStateFlow()

    private val _openAppInput = MutableStateFlow("com.android.settings")
    val openAppInput: StateFlow<String> = _openAppInput.asStateFlow()

    private val _nodeFilter = MutableStateFlow("")
    val nodeFilter: StateFlow<String> = _nodeFilter.asStateFlow()

    private val _newPatternInput = MutableStateFlow("")
    val newPatternInput: StateFlow<String> = _newPatternInput.asStateFlow()

    private val _gesturesExpanded = MutableStateFlow(false)
    val gesturesExpanded: StateFlow<Boolean> = _gesturesExpanded.asStateFlow()

    private val _demoScreen = MutableStateFlow(controller.demoDriver.currentScreen)

    val settingsState: StateFlow<FeriSettingsSnapshot> = settingsStore.state
    val voiceState: StateFlow<VoiceState> = voiceEngine.state
    val transcript: StateFlow<List<RoundTranscriptEntry>> = mindEngine.transcript
    val notes: StateFlow<List<MindNote>> = mindEngine.notes
    val checkpoint: StateFlow<MindCheckpoint?> = mindEngine.checkpoint
    val pulseEvents: SharedFlow<ActionPulseEvent> = mindEngine.pulseEvents
    val demoCycleEnabled: StateFlow<Boolean> = demoStateDriver.enabled
    val notifications: StateFlow<List<CapturedNotification>> = FeriNotificationListener.notifications
    val notificationListenerEnabled: StateFlow<Boolean> = _notificationListenerEnabled.asStateFlow()
    val notificationPermissionGranted: StateFlow<Boolean> = _notificationPermissionGranted.asStateFlow()
    val canDrawOverlay: StateFlow<Boolean> = _canDrawOverlay.asStateFlow()
    val shizukuStatus: StateFlow<ShizukuStatus> = shizukuBridge.status
    val virtualDisplayStatus: StateFlow<VirtualDisplayStatus> = virtualDisplayController.status
    val wakeWordState: StateFlow<WakeWordState> = wakeWordEngine.state
    val wakeLockStatus: StateFlow<WakeLockStatus> = wakeLockManager.status

    private val _memoryCount = MutableStateFlow(memoryStore.memoryCount())
    val memoryCount: StateFlow<Int> = _memoryCount.asStateFlow()

    private val _tripleCount = MutableStateFlow(memoryStore.tripleCount())
    val tripleCount: StateFlow<Int> = _tripleCount.asStateFlow()

    private val _skillEdgeCount = MutableStateFlow(skillGraphEngine.edgeCount())
    val skillEdgeCount: StateFlow<Int> = _skillEdgeCount.asStateFlow()

    private val _exploreStatus = MutableStateFlow("")
    val exploreStatus: StateFlow<String> = _exploreStatus.asStateFlow()

    private val _riskRecords = MutableStateFlow(riskAndPacingStore.loadRisks())
    val riskRecords: StateFlow<List<AppRiskRecord>> = _riskRecords.asStateFlow()

    private val _pacingRecords = MutableStateFlow(riskAndPacingStore.loadPacing())
    val pacingRecords: StateFlow<List<AppPacingRecord>> = _pacingRecords.asStateFlow()

    val activeAgentState: StateFlow<AgentState> = combine(
        mindEngine.agentState,
        demoStateDriver.enabled,
        demoStateDriver.previewState,
    ) { real, cycling, preview ->
        if (cycling) preview else real
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = mindEngine.agentState.value,
    )

    val uiState: StateFlow<ConsoleUiState> = combine(
        FeriAccessibilityService.isConnected,
        _serviceEnabledInSettings,
        controller.demoMode,
        controller.isKilled,
        controller.snapshot,
        controller.logs,
        controller.sensitivePatterns,
        controller.pendingConfirmation,
        controller.lastResult,
        _selectedTab,
        _demoScreen,
    ) { values ->
        val connected = values[0] as Boolean
        val enabledInSettings = values[1] as Boolean
        @Suppress("UNCHECKED_CAST")
        val logs = values[5] as List<ActionLogEntry>
        @Suppress("UNCHECKED_CAST")
        val patterns = values[6] as List<String>

        ConsoleUiState(
            serviceConnected = connected,
            accessibilityEnabledInSettings = enabledInSettings,
            demoMode = values[2] as Boolean,
            isKilled = values[3] as Boolean,
            snapshot = values[4] as ScreenSnapshot,
            logs = logs,
            sensitivePatterns = patterns,
            pendingConfirmation = values[7] as PendingConfirmation?,
            lastResult = values[8] as HandResult?,
            selectedTab = values[9] as ConsoleTab,
            currentDemoScreen = values[10] as DemoScreen,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ConsoleUiState(
            serviceConnected = FeriAccessibilityService.isConnected.value,
            accessibilityEnabledInSettings = _serviceEnabledInSettings.value,
            demoMode = controller.demoMode.value,
            isKilled = controller.isKilled.value,
            snapshot = controller.snapshot.value,
            logs = controller.logs.value,
            sensitivePatterns = controller.sensitivePatterns.value,
            currentDemoScreen = controller.demoDriver.currentScreen,
        ),
    )

    init {
        FeriAgentService.onKillRequested = {
            if (!controller.isKilled.value) {
                mindEngine.abortWithKill()
            }
        }
        FeriRoutineWorker.onBackgroundRoutineFired = { fired ->
            viewModelScope.launch {
                _routines.value = routineStore.load()
                if (fired.isSkillId) {
                    _skills.value.firstOrNull { it.id == fired.targetGoalOrSkill }?.let { replaySkill(it) }
                } else {
                    val cur = mindEngine.agentState.value.taskStatus
                    if (cur != TaskStatus.RUNNING && cur != TaskStatus.PLANNING) {
                        _goalInput.value = fired.targetGoalOrSkill
                        mindEngine.startTask(fired.targetGoalOrSkill)
                    }
                }
            }
        }
        controller.dumpScreen()
        voiceEngine.initialize()
        shizukuBridge.attachListeners()
        shizukuBridge.refresh(settingsStore.state.value.shizukuEnabled)
        RoutineScheduler.syncAll(application.applicationContext, _routines.value)

        // Start/stop foreground survival service, dynamic WakeLock renewal & floating bubble alongside active tasks
        viewModelScope.launch {
            mindEngine.agentState.collect { st ->
                val app = getApplication<Application>()
                val active = st.taskStatus == TaskStatus.RUNNING ||
                    st.taskStatus == TaskStatus.PLANNING ||
                    st.taskStatus == TaskStatus.PAUSED_CONFIRM ||
                    st.taskStatus == TaskStatus.PAUSED_HANDOVER
                if (active) {
                    wakeLockManager.beginActiveTaskLease()
                    runCatching {
                        FeriAgentService.start(
                            app,
                            status = st.goal.ifBlank { st.taskStatus.name }.take(40),
                            showBubble = settingsStore.state.value.bubbleEnabled,
                        )
                    }
                } else {
                    wakeLockManager.releaseTaskLease()
                    FeriAgentService.stop(app)
                }
            }
        }
    }

    override fun onCleared() {
        FeriAgentService.onKillRequested = null
        FeriRoutineWorker.onBackgroundRoutineFired = null
        wakeLockManager.releaseTaskLease()
        wakeWordEngine.stop("CLEARED")
        virtualDisplayController.release()
        shizukuBridge.detachListeners()
        FeriAgentService.stop(getApplication())
        voiceEngine.release()
        super.onCleared()
    }

    fun refreshV1Telemetry() {
        _memoryCount.value = memoryStore.memoryCount()
        _tripleCount.value = memoryStore.tripleCount()
        _skillEdgeCount.value = skillGraphEngine.edgeCount()
    }

    fun setCompressedDslEnabled(enabled: Boolean) {
        settingsStore.setCompressedDslEnabled(enabled)
    }

    fun setVirtualDisplayEnabled(enabled: Boolean) {
        settingsStore.setVirtualDisplayEnabled(enabled)
        if (enabled) {
            virtualDisplayController.createOrReuse()
        } else {
            virtualDisplayController.release()
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        settingsStore.setWakeWordEnabled(enabled)
        if (enabled) {
            wakeWordEngine.start("Feri")
        } else {
            wakeWordEngine.stop("OFF")
        }
    }

    fun exploreTargetApp(packageName: String = _openAppInput.value) {
        viewModelScope.launch {
            _exploreStatus.value = "Exploring $packageName..."
            val report = skillGraphEngine.exploreApp(packageName, controller, maxActions = 18)
            _skills.value = skillStore.loadSkills()
            refreshV1Telemetry()
            _exploreStatus.value = "${report.screensVisited} screens • ${report.edgesDiscovered} edges (${report.stoppedReason})"
        }
    }

    fun clearMemory() {
        memoryStore.clearAll()
        refreshV1Telemetry()
    }

    fun refreshServiceStatus() {
        val ctx = getApplication<Application>()
        _serviceEnabledInSettings.value = FeriAccessibilityService.isEnabledInSettings(ctx)
        _notificationListenerEnabled.value = FeriNotificationListener.isEnabledInSettings(ctx)
        _notificationPermissionGranted.value = hasNotificationPermission(ctx)
        _canDrawOverlay.value = FeriAgentService.canDrawOverlay(ctx)
        wakeLockManager.refreshBatteryStatus()
        refreshRiskAndPacing()
        refreshV1Telemetry()
        shizukuBridge.refresh(settingsStore.state.value.shizukuEnabled)
    }

    private fun hasNotificationPermission(context: android.content.Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun refreshRiskAndPacing() {
        _riskRecords.value = riskAndPacingStore.loadRisks()
        _pacingRecords.value = riskAndPacingStore.loadPacing()
    }

    fun requestShizukuPermission() {
        val ok = shizukuBridge.requestPermission()
        if (ok && shizukuBridge.status.value.permissionGranted) {
            settingsStore.setShizukuEnabled(true)
            shizukuBridge.refresh(true)
        }
    }

    fun openShizukuApp() {
        shizukuBridge.openShizukuApp()
    }

    fun runShizukuSelfTest() {
        viewModelScope.launch {
            shizukuBridge.runSelfTest()
        }
    }

    fun setGoalInput(value: String) {
        _goalInput.value = value
    }

    fun submitGoalOrQueueMessage() {
        val text = _goalInput.value.trim()
        if (text.isEmpty()) return
        val status = mindEngine.agentState.value.taskStatus
        if (status == TaskStatus.RUNNING || status == TaskStatus.PLANNING) {
            mindEngine.enqueueUserMessage(text)
            _goalInput.value = ""
        } else {
            mindEngine.startTask(text)
        }
    }

    private fun handleVoiceUtterance(text: String) {
        val status = mindEngine.agentState.value.taskStatus
        if (status == TaskStatus.RUNNING || status == TaskStatus.PLANNING ||
            status == TaskStatus.PAUSED_CONFIRM || status == TaskStatus.PAUSED_HANDOVER
        ) {
            mindEngine.enqueueUserMessage(text)
        } else {
            _goalInput.value = text
            mindEngine.startTask(text)
        }
    }

    fun startHoldToTalk() {
        voiceEngine.startHoldToTalk()
    }

    fun updateVoiceSlideOffset(dragUpDp: Float) {
        voiceEngine.updateSlideDragOffsetDp(dragUpDp)
    }

    fun releaseHoldToTalk() {
        voiceEngine.releaseHoldToTalk()
    }

    fun canResumeCheckpoint(): Boolean = mindEngine.canResume()

    fun resumeMission() {
        mindEngine.resumeFromCheckpoint()
    }

    fun approveMindStep() {
        mindEngine.approvePendingStep()
    }

    fun cancelMindStep() {
        mindEngine.cancelPendingStep()
    }

    fun continueAfterHandover() {
        mindEngine.continueAfterHandover()
    }

    fun toggleDemoStateCycle() {
        demoStateDriver.setEnabled(!demoStateDriver.enabled.value)
    }

    // Skill Maps (PhoneCLI zero-LLM deterministic replay)
    fun replaySkill(skill: CompiledSkill) {
        viewModelScope.launch {
            _lastReplayStatus.value = "Replaying ${skill.name}..."
            val res = skillStore.replaySkill(skill, controller)
            _skills.value = skillStore.loadSkills()
            _demoScreen.value = controller.demoDriver.currentScreen
            _lastReplayStatus.value = if (res.completed) {
                res.detail
            } else if (res.shouldFallbackToMind) {
                "${res.detail} — UI diverged, hand off to Mind?"
            } else {
                res.detail
            }
        }
    }

    fun saveCurrentAsSkill(name: String) {
        val steps = transcript.value.mapNotNull { entry ->
            val raw = entry.actionSummary
            val action = raw.substringBefore('(').trim().lowercase()
            val arg = raw.substringAfter('(', "").substringBeforeLast(')').trim('"')
            if (action in setOf("open_app", "tap_text", "type", "back", "home")) {
                SkillStep(actionName = action, arg = arg, expectedPackage = mindEngine.agentState.value.activePackage)
            } else {
                null
            }
        }
        if (steps.isEmpty()) return
        val id = "user_${System.currentTimeMillis()}"
        val newSkill = CompiledSkill(
            id = id,
            name = name.trim().ifBlank { "Saved Flow" },
            description = "Compiled from ${mindEngine.agentState.value.goal.ifBlank { "task trace" }}",
            targetPackage = mindEngine.agentState.value.activePackage,
            steps = steps,
        )
        val updated = _skills.value + newSkill
        skillStore.saveSkills(updated)
        _skills.value = updated
        _lastReplayStatus.value = "Saved skill \"${newSkill.name}\" (${steps.size} steps)"
    }

    fun deleteSkill(skillId: String) {
        val updated = _skills.value.filterNot { it.id == skillId }
        skillStore.saveSkills(updated)
        _skills.value = updated
    }

    // Routines & Notification Listener Inbox
    fun toggleRoutine(id: String, enabled: Boolean) {
        val updated = _routines.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        routineStore.save(updated)
        _routines.value = updated
        RoutineScheduler.syncAll(getApplication(), updated)
    }

    fun runRoutineNow(routine: FeriRoutine) {
        val updated = _routines.value.map {
            if (it.id == routine.id) it.copy(lastRunStatus = "RAN NOW") else it
        }
        routineStore.save(updated)
        _routines.value = updated
        if (routine.isSkillId) {
            val skill = _skills.value.firstOrNull { it.id == routine.targetGoalOrSkill }
            if (skill != null) replaySkill(skill)
        } else {
            _goalInput.value = routine.targetGoalOrSkill
            mindEngine.startTask(routine.targetGoalOrSkill)
        }
    }

    fun replyToNotification(
        notification: CapturedNotification,
        replyText: String,
        confirmedByUser: Boolean,
    ) {
        FeriNotificationListener.sendInlineReply(
            context = getApplication(),
            notification = notification,
            replyText = replyText,
            sensitivePatterns = controller.sensitivePatterns.value,
            confirmedByUser = confirmedByUser,
        )
    }

    // Zero-tap OS Intent tools
    fun runOsAlarm() {
        osIntentTools.setAlarm(7, 0, "Feri Wake")
    }

    fun runOsTimer() {
        osIntentTools.startTimer(300, "Feri Timer")
    }

    fun writeClipboard(text: String) {
        osIntentTools.writeClipboard(text)
    }

    // WP-01 Console + Extended Accessibility passthroughs
    fun selectTab(tab: ConsoleTab) {
        _selectedTab.value = tab
    }

    fun setDemoMode(enabled: Boolean) {
        controller.setDemoMode(enabled)
        _demoScreen.value = controller.demoDriver.currentScreen
    }

    fun toggleKillSwitch() {
        if (!controller.isKilled.value) {
            mindEngine.abortWithKill()
        } else {
            mindEngine.resetKill()
        }
    }

    fun setTapTextInput(value: String) {
        _tapTextInput.value = value
    }

    fun setTypeInput(value: String) {
        _typeInput.value = value
    }

    fun setOpenAppInput(value: String) {
        _openAppInput.value = value
    }

    fun setNodeFilter(value: String) {
        _nodeFilter.value = value
    }

    fun setNewPatternInput(value: String) {
        _newPatternInput.value = value
    }

    fun toggleGesturesExpanded() {
        _gesturesExpanded.value = !_gesturesExpanded.value
    }

    fun dumpScreen() {
        controller.dumpScreen()
        _demoScreen.value = controller.demoDriver.currentScreen
    }

    fun jumpDemoScreen(screen: DemoScreen) {
        controller.jumpDemoScreen(screen)
        _demoScreen.value = controller.demoDriver.currentScreen
        _openAppInput.value = screen.packageName
    }

    fun runTapText(labelOverride: String? = null) {
        val label = labelOverride ?: _tapTextInput.value
        runCommand(HandCommand.TapText(label))
    }

    fun runTapXY(x: Float, y: Float) {
        runCommand(HandCommand.TapXY(x, y))
    }

    fun runSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        runCommand(HandCommand.Swipe(x1, y1, x2, y2, durationMs))
    }

    fun runType() {
        runCommand(HandCommand.TypeText(_typeInput.value))
    }

    fun runBack() {
        runCommand(HandCommand.Back)
    }

    fun runHome() {
        runCommand(HandCommand.Home)
    }

    fun runOpenApp() {
        runCommand(HandCommand.OpenApp(_openAppInput.value))
    }

    fun openNotificationsShade() {
        runCommand(HandCommand.OpenNotifications)
    }

    fun lockDeviceScreen() {
        runCommand(HandCommand.LockScreen)
    }

    fun scrollScreen(forward: Boolean) {
        runCommand(HandCommand.Scroll(forward))
    }

    fun approveConfirmation() {
        viewModelScope.launch {
            controller.approvePendingConfirmation()
            _demoScreen.value = controller.demoDriver.currentScreen
        }
    }

    fun cancelConfirmation() {
        controller.cancelPendingConfirmation()
    }

    fun addSensitivePatternRaw(raw: String) {
        controller.addSensitivePattern(raw)
    }

    fun addSensitivePattern() {
        if (controller.addSensitivePattern(_newPatternInput.value)) {
            _newPatternInput.value = ""
        }
    }

    fun removeSensitivePattern(pattern: String) {
        controller.removeSensitivePattern(pattern)
    }

    fun resetSensitivePatterns() {
        controller.resetSensitivePatterns()
    }

    fun clearLogs() {
        controller.clearLogs()
    }

    // Multi-Provider Hub & Keystore Vault Settings
    fun selectProvider(providerId: String) {
        settingsStore.selectProvider(providerId)
        _connectionTestResult.value = null
    }

    fun setBaseUrl(url: String) {
        settingsStore.setBaseUrl(url)
    }

    fun setVisionModelId(modelId: String) {
        settingsStore.setVisionModelId(modelId)
    }

    fun setVisionEnabled(enabled: Boolean) {
        settingsStore.setVisionEnabled(enabled)
    }

    fun testProviderConnection() {
        viewModelScope.launch {
            _connectionTestResult.value = multiProviderModel.testConnection()
        }
    }

    fun saveApiKey(rawKey: String) {
        settingsStore.saveApiKey(rawKey)
    }

    fun clearApiKey() {
        settingsStore.clearApiKey()
    }

    fun setModelId(modelId: String) {
        settingsStore.setModelId(modelId)
    }

    fun setMaxRounds(rounds: Int) {
        settingsStore.setMaxRounds(rounds)
    }

    fun setUseDemoModel(enabled: Boolean) {
        settingsStore.setUseDemoModel(enabled)
    }

    fun setHudLiteMode(enabled: Boolean) {
        settingsStore.setHudLiteMode(enabled)
    }

    fun setBubbleEnabled(enabled: Boolean) {
        settingsStore.setBubbleEnabled(enabled)
    }

    fun setShizukuEnabled(enabled: Boolean) {
        settingsStore.setShizukuEnabled(enabled)
        shizukuBridge.refresh(enabled)
    }

    fun addNote(text: String) {
        mindEngine.addNote(text)
    }

    fun clearNotes() {
        mindEngine.clearNotes()
    }

    // Voice v0.4.8 Settings
    fun setVoiceEnabled(enabled: Boolean) {
        settingsStore.setVoiceEnabled(enabled)
        voiceEngine.syncFromSettings()
    }

    fun setUseDemoVoice(enabled: Boolean) {
        settingsStore.setUseDemoVoice(enabled)
        voiceEngine.syncFromSettings()
    }

    fun setAutoSendOnRelease(enabled: Boolean) {
        settingsStore.setAutoSendOnRelease(enabled)
        voiceEngine.syncFromSettings()
    }

    fun setTtsPitch(pitch: Float) {
        settingsStore.setTtsPitch(pitch)
        voiceEngine.syncFromSettings()
    }

    fun setTtsRate(rate: Float) {
        settingsStore.setTtsRate(rate)
        voiceEngine.syncFromSettings()
    }

    fun testSpeakFemaleVoice() {
        voiceEngine.speak("Ekansh, Feri voice systems are ready.")
    }

    private fun runCommand(command: HandCommand) {
        viewModelScope.launch {
            controller.execute(command)
            _demoScreen.value = controller.demoDriver.currentScreen
        }
    }
}
