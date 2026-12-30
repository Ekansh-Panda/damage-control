package com.example.mind

import com.example.core.HandCommand
import com.example.core.HandResult
import com.example.core.HandsController
import com.example.core.SafetyPolicy
import com.example.memory.PocketHippoRagStore
import com.example.tools.AppRiskLevel
import com.example.tools.RiskAndPacingStore
import com.example.tools.SkillGraphEngine
import com.example.tools.SkillStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * WP-02 FeriMind v0.2+ engine with P1 compressed DSL, P2 Pocket-HippoRAG memory,
 * and P3 passive skill graph compilation.
 */
class FeriMindEngine(
    private val handsController: HandsController,
    private val store: MindStore,
    private val settingsStore: FeriSettingsStore,
    private val scope: CoroutineScope,
    private val demoModelProvider: () -> MindModel = { ScriptedDemoModel() },
    private val liveModelProvider: () -> MindModel = { GeminiTextModel(settingsStore) },
    private val stepDelayMs: Long = 450L,
    private val onSpeak: (String) -> Unit = {},
    private val onKillSilence: () -> Unit = {},
    private val onRoundHeartbeat: () -> Unit = {},
    private val riskAndPacingStore: RiskAndPacingStore? = null,
    private val memoryStore: PocketHippoRagStore? = null,
    private val skillGraphEngine: SkillGraphEngine? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _agentState = MutableStateFlow(AgentState())
    val agentState: StateFlow<AgentState> = _agentState.asStateFlow()

    private val _transcript = MutableStateFlow<List<RoundTranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<RoundTranscriptEntry>> = _transcript.asStateFlow()

    private val _notes = MutableStateFlow<List<MindNote>>(store.loadNotes())
    val notes: StateFlow<List<MindNote>> = _notes.asStateFlow()

    private val _checkpoint = MutableStateFlow<MindCheckpoint?>(store.loadCheckpoint())
    val checkpoint: StateFlow<MindCheckpoint?> = _checkpoint.asStateFlow()

    private val _pulseEvents = MutableSharedFlow<ActionPulseEvent>(extraBufferCapacity = 32)
    val pulseEvents: SharedFlow<ActionPulseEvent> = _pulseEvents.asSharedFlow()

    private val messageQueue = ArrayDeque<String>()
    private var activeJob: Job? = null
    private var currentModel: MindModel? = null
    private var currentCheckpoint: MindCheckpoint? = _checkpoint.value
    private var recentSignatures = mutableListOf<String>()
    private var forcedReplanUsed = false
    private var pulseId = 1L
    private var noteId = (_notes.value.maxOfOrNull { it.id } ?: 0L) + 1L
    private var runStartMs = 0L
    private var baseElapsedMs = 0L

    private var pausedDecisionAction: MindAction? = null

    init {
        val saved = _checkpoint.value
        if (saved != null && saved.status != TaskStatus.COMPLETED && saved.status != TaskStatus.IDLE) {
            _transcript.value = saved.historyTail
            _agentState.update {
                it.copy(
                    goal = saved.goal,
                    milestones = saved.plan,
                    round = saved.round,
                    elapsedMs = saved.elapsedMs,
                    taskStatus = saved.status,
                    lastAnswer = saved.lastAnswer.orEmpty(),
                    handoverReason = saved.handoverReason,
                    phase = when (saved.status) {
                        TaskStatus.KILLED -> AgentPhase.KILLED
                        TaskStatus.PAUSED_CONFIRM -> AgentPhase.AWAITING_CONFIRM
                        TaskStatus.PAUSED_HANDOVER -> AgentPhase.AWAITING_USER_HANDOVER
                        else -> AgentPhase.IDLE
                    },
                    demoModelActive = settingsStore.state.value.useDemoModel,
                )
            }
        }
    }

    fun canResume(): Boolean {
        val cp = currentCheckpoint ?: return false
        return cp.status in setOf(
            TaskStatus.RUNNING,
            TaskStatus.PLANNING,
            TaskStatus.PAUSED_CONFIRM,
            TaskStatus.PAUSED_HANDOVER,
            TaskStatus.LOOP_ASK_USER,
            TaskStatus.BUDGET_STOPPED,
            TaskStatus.FAILED,
        )
    }

    fun enqueueUserMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        synchronized(messageQueue) {
            messageQueue.addLast(clean)
        }
        _agentState.update { it.copy(queuedMessages = messageQueueSize()) }
        emitPulse(PulseTarget.MISSION, AgentPhase.LISTENING)
    }

    fun addNote(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val next = _notes.value + MindNote(id = noteId++, text = clean, createdAtMs = clockMs())
        _notes.value = next
        store.saveNotes(next)
        emitPulse(PulseTarget.STREAM, AgentPhase.IDLE)
    }

    fun clearNotes() {
        _notes.value = emptyList()
        store.saveNotes(emptyList())
    }

    fun startTask(goal: String, overrideModel: MindModel? = null): Job {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) {
            return scope.launch { }
        }
        activeJob?.cancel()
        handsController.setKilled(false)
        recentSignatures.clear()
        forcedReplanUsed = false
        pausedDecisionAction = null
        synchronized(messageQueue) { messageQueue.clear() }

        val model = overrideModel ?: chooseModel()
        currentModel = model
        runStartMs = clockMs()
        baseElapsedMs = 0L

        val settings = settingsStore.state.value
        val job = scope.launch {
            _transcript.value = emptyList()
            _agentState.update {
                it.copy(
                    phase = AgentPhase.THINKING,
                    taskStatus = TaskStatus.PLANNING,
                    goal = cleanGoal,
                    milestones = emptyList(),
                    round = 0,
                    maxRounds = settings.maxRounds,
                    elapsedMs = 0L,
                    maxDurationMs = settings.maxDurationMinutes * 60_000L,
                    lastThink = "Planning milestones...",
                    lastAction = "",
                    lastAnswer = "",
                    handoverReason = null,
                    queuedMessages = 0,
                    waveformAmplitude = 0.65f,
                    demoModelActive = model.isMock,
                )
            }
            emitPulse(PulseTarget.MISSION, AgentPhase.THINKING)

            val noteStrings = _notes.value.map { it.text }
            val planResult = model.generatePlan(cleanGoal, noteStrings)
            val plan = planResult.fold(
                onSuccess = { raw -> MindJsonParser.parsePlan(raw).getOrElse { fallbackPlan(cleanGoal) } },
                onFailure = { err ->
                    val safe = settingsStore.redactSecret(err.message ?: "plan_error")
                    if (safe.contains("missing_api_key", ignoreCase = true) ||
                        safe.startsWith("Missing API key", ignoreCase = true)
                    ) {
                        failTask(cleanGoal, emptyList(), 0, "Add the selected provider's API key in SYSTEM or explicitly enable Scripted Demo.")
                        return@launch
                    }
                    fallbackPlan(cleanGoal)
                },
            )

            val initialCheckpoint = MindCheckpoint(
                goal = cleanGoal,
                plan = plan.milestones,
                milestoneIdx = 0,
                round = 0,
                notes = noteStrings,
                summary = "",
                historyTail = emptyList(),
                status = TaskStatus.RUNNING,
                updatedAtMs = clockMs(),
                elapsedMs = 0L,
            )
            persistCheckpoint(initialCheckpoint)
            _agentState.update {
                it.copy(
                    milestones = plan.milestones,
                    taskStatus = TaskStatus.RUNNING,
                )
            }
            runLoop(model, initialCheckpoint)
        }
        activeJob = job
        return job
    }

    fun resumeFromCheckpoint(overrideModel: MindModel? = null): Job {
        val loaded = store.loadCheckpoint() ?: currentCheckpoint
            ?: return scope.launch { }
        activeJob?.cancel()
        handsController.setKilled(false)
        val model = overrideModel ?: currentModel ?: chooseModel()
        currentModel = model
        runStartMs = clockMs()
        baseElapsedMs = loaded.elapsedMs
        pausedDecisionAction = null

        val resumed = loaded.copy(status = TaskStatus.RUNNING, handoverReason = null)
        persistCheckpoint(resumed)
        _transcript.value = resumed.historyTail
        _agentState.update {
            it.copy(
                goal = resumed.goal,
                milestones = resumed.plan,
                round = resumed.round,
                elapsedMs = resumed.elapsedMs,
                taskStatus = TaskStatus.RUNNING,
                phase = AgentPhase.THINKING,
                handoverReason = null,
                demoModelActive = model.isMock,
            )
        }
        val job = scope.launch {
            runLoop(model, resumed)
        }
        activeJob = job
        return job
    }

    fun approvePendingStep() {
        val action = pausedDecisionAction ?: return
        pausedDecisionAction = null
        val cp = currentCheckpoint ?: return
        val model = currentModel ?: chooseModel()
        activeJob?.cancel()
        activeJob = scope.launch {
            _agentState.update { it.copy(phase = AgentPhase.ACTING, taskStatus = TaskStatus.RUNNING) }
            val before = handsController.activeDriver().snapshot()
            val cmd = toHandCommand(action)
            val result = if (cmd != null) {
                handsController.execute(cmd, confirmedByUser = true)
            } else {
                HandResult.Err("unknown_action", action.name)
            }
            val after = handsController.activeDriver().snapshot()
            val diff = MindJsonParser.computeScreenDiff(before, after)
            val nextEntry = RoundTranscriptEntry(
                round = cp.round,
                think = "Approved by Ekansh",
                actionSummary = action.signature(),
                resultCode = result.code,
                diffSummary = diff,
                timestampMs = clockMs(),
            )
            val updated = appendHistory(cp, nextEntry, diff, result.code, TaskStatus.RUNNING)
            persistCheckpoint(updated)
            _transcript.value = updated.historyTail
            emitPulse(PulseTarget.STREAM, AgentPhase.ACTING)
            runStartMs = clockMs()
            baseElapsedMs = updated.elapsedMs
            runLoop(model, updated)
        }
    }

    fun cancelPendingStep() {
        pausedDecisionAction = null
        handsController.cancelPendingConfirmation()
        val cp = currentCheckpoint ?: return
        val updated = cp.copy(status = TaskStatus.FAILED, lastResult = "cancelled_by_user", updatedAtMs = clockMs())
        persistCheckpoint(updated)
        _agentState.update {
            it.copy(
                phase = AgentPhase.IDLE,
                taskStatus = TaskStatus.FAILED,
                lastAnswer = "Cancelled at your request, Ekansh.",
                waveformAmplitude = 0.16f,
            )
        }
        onSpeak("Cancelled, Ekansh.")
    }

    fun continueAfterHandover() {
        val cp = currentCheckpoint ?: return
        if (cp.status != TaskStatus.PAUSED_HANDOVER) return
        resumeFromCheckpoint()
    }

    fun abortWithKill() {
        handsController.setKilled(true)
        onKillSilence()
        activeJob?.cancel()
        pausedDecisionAction = null
        val cp = currentCheckpoint
        if (cp != null) {
            val killedCp = cp.copy(
                status = TaskStatus.KILLED,
                lastResult = "killed",
                updatedAtMs = clockMs(),
                elapsedMs = currentElapsed(),
            )
            persistCheckpoint(killedCp)
        }
        _agentState.update {
            it.copy(
                phase = AgentPhase.KILLED,
                taskStatus = TaskStatus.KILLED,
                lastThink = "Killed immediately. All hand commands halted.",
                waveformAmplitude = 0.04f,
            )
        }
        emitPulse(PulseTarget.SYSTEM, AgentPhase.KILLED)
    }

    fun resetKill() {
        handsController.setKilled(false)
        _agentState.update {
            it.copy(
                phase = AgentPhase.IDLE,
                waveformAmplitude = 0.18f,
            )
        }
    }

    fun setListeningVisual(listening: Boolean, micAmplitude: Float = 0f) {
        if (handsController.isKilled.value) return
        _agentState.update { current ->
            if (listening) {
                current.copy(
                    phase = AgentPhase.LISTENING,
                    waveformAmplitude = micAmplitude.coerceIn(0.15f, 1.0f),
                )
            } else {
                val restored = when (current.taskStatus) {
                    TaskStatus.RUNNING, TaskStatus.PLANNING -> AgentPhase.THINKING
                    TaskStatus.PAUSED_CONFIRM -> AgentPhase.AWAITING_CONFIRM
                    TaskStatus.PAUSED_HANDOVER -> AgentPhase.AWAITING_USER_HANDOVER
                    TaskStatus.KILLED -> AgentPhase.KILLED
                    else -> AgentPhase.IDLE
                }
                current.copy(phase = restored, waveformAmplitude = if (restored == AgentPhase.IDLE) 0.18f else 0.5f)
            }
        }
    }

    private suspend fun runLoop(model: MindModel, startingCheckpoint: MindCheckpoint) {
        var cp = startingCheckpoint
        val settings = settingsStore.state.value
        val maxRounds = settings.maxRounds
        val maxDurationMs = settings.maxDurationMinutes * 60_000L

        var previousSnap: com.example.core.ScreenSnapshot? = null
        val executedSkillSteps = mutableListOf<SkillStep>()
        try {
            while (true) {
                // Check KILL switch before every round.
                if (handsController.isKilled.value) {
                    abortWithKill()
                    return
                }
                // Renew WakeLock lease & refresh telemetry on every active round.
                onRoundHeartbeat()

                val elapsed = currentElapsed()
                if (cp.round >= maxRounds || elapsed >= maxDurationMs) {
                    val reason = if (cp.round >= maxRounds) {
                        "Reached round budget ($maxRounds)."
                    } else {
                        "Reached wall-clock budget (${settings.maxDurationMinutes}m)."
                    }
                    val stopped = cp.copy(
                        status = TaskStatus.BUDGET_STOPPED,
                        elapsedMs = elapsed,
                        lastAnswer = "Ekansh, $reason Checkpoint saved so you can resume.",
                        updatedAtMs = clockMs(),
                    )
                    persistCheckpoint(stopped)
                    _agentState.update {
                        it.copy(
                            phase = AgentPhase.IDLE,
                            taskStatus = TaskStatus.BUDGET_STOPPED,
                            elapsedMs = elapsed,
                            lastAnswer = stopped.lastAnswer.orEmpty(),
                            waveformAmplitude = 0.18f,
                        )
                    }
                    onSpeak("Budget reached, Ekansh. I paused and saved a checkpoint.")
                    return
                }

                val nextRoundNum = cp.round + 1
                val beforeSnap = handsController.activeDriver().snapshot()
                val queuedMsgs = drainQueuedMessages()
                val memoryHits = memoryStore?.retrievePromptBullets(
                    "${cp.goal} ${beforeSnap.packageName}",
                    limit = 4,
                ).orEmpty()
                val obsJson = MindJsonParser.buildCompactObservation(
                    goal = cp.goal,
                    milestones = cp.plan,
                    round = nextRoundNum,
                    snapshot = beforeSnap,
                    notes = _notes.value.map { it.text },
                    lastActionResult = cp.lastResult,
                    diffSummary = cp.lastDiff,
                    historyTail = cp.historyTail,
                    runningSummary = cp.summary,
                    userMessages = queuedMsgs,
                    memoryHits = memoryHits,
                    previousSnapshot = previousSnap,
                    useCompressedDsl = settings.compressedDslEnabled && !model.isMock,
                )

                _agentState.update {
                    it.copy(
                        phase = AgentPhase.THINKING,
                        taskStatus = TaskStatus.RUNNING,
                        round = nextRoundNum,
                        elapsedMs = elapsed,
                        activePackage = beforeSnap.packageName,
                        queuedMessages = messageQueueSize(),
                        waveformAmplitude = 0.72f,
                    )
                }
                emitPulse(PulseTarget.MISSION, AgentPhase.THINKING)

                // ONE model call per round (+ at most one repair retry if malformed JSON).
                val decision = requestDecisionWithSingleRepair(model, obsJson)
                if (decision == null) {
                    val entry = RoundTranscriptEntry(
                        round = nextRoundNum,
                        think = "Malformed JSON after repair retry",
                        actionSummary = "round_failed",
                        resultCode = "malformed_json",
                        diffSummary = "",
                        timestampMs = clockMs(),
                    )
                    cp = appendHistory(cp.copy(round = nextRoundNum), entry, cp.lastDiff, "malformed_json", TaskStatus.FAILED)
                    persistCheckpoint(cp)
                    _transcript.value = cp.historyTail
                    _agentState.update {
                        it.copy(
                            phase = AgentPhase.IDLE,
                            taskStatus = TaskStatus.FAILED,
                            lastThink = "Model output stayed malformed after repair retry.",
                            lastAnswer = "Ekansh, I stopped this round safely because the response was invalid JSON.",
                            waveformAmplitude = 0.16f,
                        )
                    }
                    return
                }

                // Persist note if model emitted one.
                if (!decision.note.isNullOrBlank()) {
                    addNote(decision.note)
                }
                // Piggybacked zero-extra-token Pocket-HippoRAG KG triple extraction.
                if (decision.facts.isNotEmpty()) {
                    memoryStore?.remember(
                        content = decision.note ?: "${cp.goal}: ${decision.facts.joinToString("; ") { "${it.first} ${it.second} ${it.third}" }}",
                        source = "mind_round",
                        packageName = beforeSnap.packageName,
                        importance = 0.65f,
                        triples = decision.facts,
                    )
                }

                val updatedMilestones = if (!decision.milestoneDone.isNullOrBlank()) {
                    cp.plan.map { m ->
                        if (m.id == decision.milestoneDone) m.copy(done = true) else m
                    }
                } else {
                    cp.plan
                }
                val milestoneIdx = updatedMilestones.indexOfFirst { !it.done }.let {
                    if (it < 0) updatedMilestones.size else it
                }

                if (decision.finished) {
                    val answer = decision.answer ?: "Done, Ekansh."
                    if (executedSkillSteps.isNotEmpty()) {
                        skillGraphEngine?.compileTraceToSkill(
                            goal = cp.goal,
                            targetPackage = beforeSnap.packageName,
                            rawSteps = executedSkillSteps,
                        )
                    }
                    memoryStore?.remember(
                        content = "Goal completed: ${cp.goal} -> ${answer.take(90)}",
                        source = "episodic",
                        packageName = beforeSnap.packageName,
                        importance = 0.7f,
                    )
                    val entry = RoundTranscriptEntry(
                        round = nextRoundNum,
                        think = decision.think,
                        actionSummary = "finish()",
                        resultCode = "ok",
                        diffSummary = "completed",
                        timestampMs = clockMs(),
                    )
                    cp = appendHistory(
                        cp.copy(
                            plan = updatedMilestones.map { it.copy(done = true) },
                            milestoneIdx = updatedMilestones.size,
                            round = nextRoundNum,
                            notes = _notes.value.map { it.text },
                            lastAnswer = answer,
                            elapsedMs = currentElapsed(),
                        ),
                        entry,
                        "completed",
                        "ok",
                        TaskStatus.COMPLETED,
                    )
                    persistCheckpoint(cp)
                    _transcript.value = cp.historyTail
                    _agentState.update {
                        it.copy(
                            phase = AgentPhase.IDLE,
                            taskStatus = TaskStatus.COMPLETED,
                            milestones = cp.plan,
                            round = nextRoundNum,
                            elapsedMs = cp.elapsedMs,
                            lastThink = decision.think,
                            lastAction = "finish()",
                            lastAnswer = answer,
                            waveformAmplitude = 0.22f,
                        )
                    }
                    emitPulse(PulseTarget.MISSION, AgentPhase.ACTING)
                    onSpeak(answer)
                    return
                }

                val action = decision.action!!
                val sig = action.signature()

                // Loop detector: identical action 3x -> forced replan once -> then ask user.
                recentSignatures.add(sig)
                if (recentSignatures.size > 6) recentSignatures.removeAt(0)
                val lastThreeIdentical = recentSignatures.size >= 3 &&
                    recentSignatures.takeLast(3).all { it == sig }
                if (lastThreeIdentical) {
                    if (!forcedReplanUsed) {
                        forcedReplanUsed = true
                        recentSignatures.clear()
                        val replanned = model.generatePlan(
                            "${cp.goal} (Avoid repeating $sig)",
                            _notes.value.map { it.text },
                        ).getOrNull()?.let { MindJsonParser.parsePlan(it).getOrNull() }
                        if (replanned != null) {
                            cp = cp.copy(
                                plan = replanned.milestones,
                                round = nextRoundNum,
                                lastResult = "loop_forced_replan",
                                updatedAtMs = clockMs(),
                            )
                            persistCheckpoint(cp)
                            _agentState.update {
                                it.copy(
                                    milestones = cp.plan,
                                    lastThink = "Repeated $sig 3x. Forced replan once.",
                                )
                            }
                            emitPulse(PulseTarget.VITALS, AgentPhase.AWAITING_CONFIRM)
                            continue
                        }
                    } else {
                        val loopCp = cp.copy(
                            round = nextRoundNum,
                            status = TaskStatus.LOOP_ASK_USER,
                            lastResult = "loop_detected",
                            lastAnswer = "Ekansh, I repeated $sig three times even after replanning. Tell me how to proceed.",
                            updatedAtMs = clockMs(),
                            elapsedMs = currentElapsed(),
                        )
                        persistCheckpoint(loopCp)
                        _agentState.update {
                            it.copy(
                                phase = AgentPhase.AWAITING_CONFIRM,
                                taskStatus = TaskStatus.LOOP_ASK_USER,
                                lastThink = "Loop guard paused execution.",
                                lastAnswer = loopCp.lastAnswer.orEmpty(),
                                waveformAmplitude = 0.35f,
                            )
                        }
                        onSpeak("Ekansh, I am stuck repeating the same step. Please guide me.")
                        return
                    }
                }

                // Handover check (model flagged password/captcha).
                if (decision.needsHandover) {
                    val reason = decision.handoverReason ?: "Sensitive input required. Your turn, Ekansh."
                    val handoverCp = cp.copy(
                        plan = updatedMilestones,
                        milestoneIdx = milestoneIdx,
                        round = nextRoundNum,
                        status = TaskStatus.PAUSED_HANDOVER,
                        handoverReason = reason,
                        lastResult = "handover_required",
                        updatedAtMs = clockMs(),
                        elapsedMs = currentElapsed(),
                    )
                    persistCheckpoint(handoverCp)
                    _agentState.update {
                        it.copy(
                            phase = AgentPhase.AWAITING_USER_HANDOVER,
                            taskStatus = TaskStatus.PAUSED_HANDOVER,
                            milestones = updatedMilestones,
                            lastThink = decision.think,
                            handoverReason = reason,
                            waveformAmplitude = 0.3f,
                        )
                    }
                    emitPulse(PulseTarget.SYSTEM, AgentPhase.AWAITING_USER_HANDOVER)
                    onSpeak("Your turn, Ekansh. $reason")
                    return
                }

                // Safety check: model flagged sensitive OR WP-01 sensitive package guard.
                val cmd = toHandCommand(action)
                val sensitivePkgMatch = if (cmd != null && cmd.requiresSensitiveConfirmation) {
                    SafetyPolicy.matchSensitivePattern(
                        beforeSnap.packageName,
                        handsController.sensitivePatterns.value,
                    )
                } else null

                val highRiskMatch = if (cmd != null && cmd.requiresSensitiveConfirmation) {
                    riskAndPacingStore?.loadRisks()?.firstOrNull { rec ->
                        rec.level == AppRiskLevel.HIGH_RISK &&
                            beforeSnap.packageName.contains(rec.packageName, ignoreCase = true)
                    }
                } else null

                if (decision.sensitive || sensitivePkgMatch != null || highRiskMatch != null) {
                    pausedDecisionAction = action
                    val confirmCp = cp.copy(
                        plan = updatedMilestones,
                        milestoneIdx = milestoneIdx,
                        round = nextRoundNum,
                        status = TaskStatus.PAUSED_CONFIRM,
                        pendingAction = action,
                        lastResult = "confirm_required",
                        updatedAtMs = clockMs(),
                        elapsedMs = currentElapsed(),
                    )
                    persistCheckpoint(confirmCp)
                    _agentState.update {
                        it.copy(
                            phase = AgentPhase.AWAITING_CONFIRM,
                            taskStatus = TaskStatus.PAUSED_CONFIRM,
                            milestones = updatedMilestones,
                            lastThink = decision.think,
                            lastAction = sig,
                            waveformAmplitude = 0.35f,
                        )
                    }
                    emitPulse(PulseTarget.SYSTEM, AgentPhase.AWAITING_CONFIRM)
                    onSpeak("Ekansh, please confirm ${action.name} inside ${beforeSnap.packageName}.")
                    return
                }

                // Execute through existing WP-01 HandsController (guards & KILL apply unchanged).
                _agentState.update {
                    it.copy(
                        phase = AgentPhase.ACTING,
                        lastThink = decision.think,
                        lastAction = sig,
                        waveformAmplitude = 0.85f,
                    )
                }
                emitPulse(PulseTarget.SYSTEM, AgentPhase.ACTING)

                val pacingDelay = riskAndPacingStore?.requiredDelayBeforeActionMs(
                    beforeSnap.packageName,
                    clockMs(),
                ) ?: 0L
                if (pacingDelay > 0L) {
                    delay(pacingDelay.coerceAtMost(5_000L))
                }

                val execResult = if (cmd != null) {
                    handsController.execute(cmd)
                } else {
                    HandResult.Err("unknown_action", action.name)
                }
                riskAndPacingStore?.markActionTimestamp(beforeSnap.packageName, clockMs())
                if (!execResult.isSuccess &&
                    execResult.code != "killed" &&
                    execResult.code != "password_field" &&
                    execResult.code != "confirm_required"
                ) {
                    riskAndPacingStore?.recordStrike(beforeSnap.packageName, execResult.code)
                }

                if (execResult.code == "killed") {
                    abortWithKill()
                    return
                }

                if (execResult.code == "password_field") {
                    val reason = "Password field refused. Enter it yourself, Ekansh, then tap Continue."
                    val handoverCp = cp.copy(
                        plan = updatedMilestones,
                        milestoneIdx = milestoneIdx,
                        round = nextRoundNum,
                        status = TaskStatus.PAUSED_HANDOVER,
                        handoverReason = reason,
                        lastResult = "password_field",
                        updatedAtMs = clockMs(),
                        elapsedMs = currentElapsed(),
                    )
                    persistCheckpoint(handoverCp)
                    _agentState.update {
                        it.copy(
                            phase = AgentPhase.AWAITING_USER_HANDOVER,
                            taskStatus = TaskStatus.PAUSED_HANDOVER,
                            handoverReason = reason,
                            waveformAmplitude = 0.3f,
                        )
                    }
                    onSpeak("Your turn, Ekansh. I never type into password fields.")
                    return
                }

                val afterSnap = handsController.activeDriver().snapshot()
                val diff = MindJsonParser.computeScreenDiff(beforeSnap, afterSnap)
                val primaryArg = action.args["label"] ?: action.args["package"] ?: action.args["text"].orEmpty()
                skillGraphEngine?.recordTransition(
                    from = beforeSnap,
                    actionName = action.name,
                    arg = primaryArg,
                    to = afterSnap,
                    succeeded = execResult.isSuccess,
                )
                if (execResult.isSuccess) {
                    executedSkillSteps.add(
                        SkillStep(
                            actionName = action.name,
                            arg = primaryArg,
                            expectedPackage = afterSnap.packageName,
                        ),
                    )
                }
                previousSnap = afterSnap

                val entry = RoundTranscriptEntry(
                    round = nextRoundNum,
                    think = decision.think,
                    actionSummary = sig,
                    resultCode = execResult.code,
                    diffSummary = diff,
                    timestampMs = clockMs(),
                )
                cp = appendHistory(
                    cp.copy(
                        plan = updatedMilestones,
                        milestoneIdx = milestoneIdx,
                        round = nextRoundNum,
                        notes = _notes.value.map { it.text },
                        elapsedMs = currentElapsed(),
                    ),
                    entry,
                    diff,
                    execResult.code,
                    TaskStatus.RUNNING,
                )
                persistCheckpoint(cp)
                _transcript.value = cp.historyTail
                _agentState.update {
                    it.copy(
                        milestones = updatedMilestones,
                        activePackage = afterSnap.packageName,
                        elapsedMs = cp.elapsedMs,
                    )
                }
                emitPulse(PulseTarget.STREAM, AgentPhase.ACTING)

                if (stepDelayMs > 0L) {
                    delay(stepDelayMs)
                }
            }
        } catch (_: CancellationException) {
            // Clean cancel on KILL or task replacement.
        } catch (e: Exception) {
            val safe = settingsStore.redactSecret(e.message ?: "engine_error")
            failTask(cp.goal, cp.plan, cp.round, safe)
        }
    }

    private suspend fun requestDecisionWithSingleRepair(
        model: MindModel,
        obsJson: String,
    ): MindDecision? {
        val firstRaw = model.nextRound(FeriPersona.SYSTEM_PROMPT, obsJson).getOrNull() ?: return null
        val firstParsed = MindJsonParser.parseDecision(firstRaw)
        if (firstParsed.isSuccess) return firstParsed.getOrNull()

        // Exactly one repair retry for malformed JSON.
        val repairRaw = model.nextRound(
            systemPrompt = FeriPersona.SYSTEM_PROMPT,
            observationJson = obsJson,
            repairInstruction = "Previous output was invalid JSON (${firstParsed.exceptionOrNull()?.message}). " +
                "Respond with ONLY one valid JSON object matching the schema.",
        ).getOrNull() ?: return null

        return MindJsonParser.parseDecision(repairRaw).getOrNull()
    }

    private fun appendHistory(
        cp: MindCheckpoint,
        entry: RoundTranscriptEntry,
        diff: String,
        resultCode: String,
        status: TaskStatus,
    ): MindCheckpoint {
        val combined = cp.historyTail + entry
        val overflow = if (combined.size > 6) combined.dropLast(6) else emptyList()
        val nextSummary = if (overflow.isEmpty()) {
            cp.summary
        } else {
            val condensed = overflow.joinToString("; ") { "R${it.round}:${it.actionSummary}=${it.resultCode}" }
            (listOf(cp.summary, condensed).filter { it.isNotBlank() }.joinToString(" | ")).takeLast(600)
        }
        return cp.copy(
            summary = nextSummary,
            historyTail = combined.takeLast(6),
            lastDiff = diff,
            lastResult = resultCode,
            status = status,
            updatedAtMs = clockMs(),
        )
    }

    private fun failTask(goal: String, milestones: List<Milestone>, round: Int, reason: String) {
        val cp = MindCheckpoint(
            goal = goal,
            plan = milestones,
            milestoneIdx = 0,
            round = round,
            notes = _notes.value.map { it.text },
            summary = currentCheckpoint?.summary.orEmpty(),
            historyTail = _transcript.value,
            status = TaskStatus.FAILED,
            updatedAtMs = clockMs(),
            elapsedMs = currentElapsed(),
            lastResult = "error",
            lastAnswer = reason,
        )
        persistCheckpoint(cp)
        _agentState.update {
            it.copy(
                phase = AgentPhase.IDLE,
                taskStatus = TaskStatus.FAILED,
                lastAnswer = reason,
                waveformAmplitude = 0.16f,
            )
        }
    }

    private fun persistCheckpoint(cp: MindCheckpoint) {
        currentCheckpoint = cp
        _checkpoint.value = cp
        store.saveCheckpoint(cp)
    }

    private fun toHandCommand(action: MindAction): HandCommand? = when (action.name.lowercase()) {
        "tap_text" -> action.args["label"]?.let { HandCommand.TapText(it) }
        "tap_xy" -> {
            val x = action.args["x"]?.toFloatOrNull() ?: return null
            val y = action.args["y"]?.toFloatOrNull() ?: return null
            HandCommand.TapXY(x, y)
        }
        "swipe" -> {
            val x1 = action.args["x1"]?.toFloatOrNull() ?: return null
            val y1 = action.args["y1"]?.toFloatOrNull() ?: return null
            val x2 = action.args["x2"]?.toFloatOrNull() ?: return null
            val y2 = action.args["y2"]?.toFloatOrNull() ?: return null
            val ms = action.args["ms"]?.toLongOrNull() ?: 300L
            HandCommand.Swipe(x1, y1, x2, y2, ms)
        }
        "type" -> action.args["text"]?.let { HandCommand.TypeText(it) }
        "back" -> HandCommand.Back
        "home" -> HandCommand.Home
        "open_app" -> action.args["package"]?.let { HandCommand.OpenApp(it) }
        "long_click" -> action.args["label"]?.let { HandCommand.LongClickText(it) }
        "scroll" -> {
            val dir = action.args["direction"]?.lowercase() ?: "down"
            HandCommand.Scroll(forward = dir != "up" && dir != "back")
        }
        "open_notifications" -> HandCommand.OpenNotifications
        "lock_screen" -> HandCommand.LockScreen
        else -> null
    }

    private fun fallbackPlan(goal: String): MindPlan = MindPlan(
        milestones = listOf(
            Milestone("m1", "Inspect current screen for \"$goal\""),
            Milestone("m2", "Execute required steps safely"),
            Milestone("m3", "Verify outcome and report to Ekansh"),
        ),
    )

    private fun chooseModel(): MindModel {
        val settings = settingsStore.state.value
        return if (settings.useDemoModel) {
            demoModelProvider()
        } else {
            liveModelProvider()
        }
    }

    private fun drainQueuedMessages(): List<String> = synchronized(messageQueue) {
        val list = messageQueue.toList()
        messageQueue.clear()
        list
    }

    private fun messageQueueSize(): Int = synchronized(messageQueue) { messageQueue.size }

    private fun currentElapsed(): Long = baseElapsedMs + (clockMs() - runStartMs).coerceAtLeast(0L)

    private fun emitPulse(target: PulseTarget, phase: AgentPhase) {
        _pulseEvents.tryEmit(
            ActionPulseEvent(
                id = pulseId++,
                target = target,
                phase = phase,
                timestampMs = clockMs(),
            ),
        )
    }
}
