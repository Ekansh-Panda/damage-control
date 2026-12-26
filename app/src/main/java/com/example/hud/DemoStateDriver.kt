package com.example.hud

import com.example.mind.AgentPhase
import com.example.mind.AgentState
import com.example.mind.Milestone
import com.example.mind.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Optional visual preview driver cycling through all 7 AgentPhase states
 * so the Arc Core and HUD palette distinctions can be inspected directly in the emulator.
 */
class DemoStateDriver(private val scope: CoroutineScope) {

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _previewState = MutableStateFlow(AgentState())
    val previewState: StateFlow<AgentState> = _previewState.asStateFlow()

    private var job: Job? = null

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        job?.cancel()
        if (!on) return
        val phases = listOf(
            AgentPhase.IDLE to 0.18f,
            AgentPhase.LISTENING to 0.78f,
            AgentPhase.THINKING to 0.65f,
            AgentPhase.ACTING to 0.88f,
            AgentPhase.AWAITING_CONFIRM to 0.40f,
            AgentPhase.AWAITING_USER_HANDOVER to 0.34f,
            AgentPhase.KILLED to 0.05f,
        )
        job = scope.launch {
            var idx = 0
            while (true) {
                val (phase, amp) = phases[idx % phases.size]
                _previewState.value = AgentState(
                    phase = phase,
                    taskStatus = when (phase) {
                        AgentPhase.IDLE -> TaskStatus.IDLE
                        AgentPhase.LISTENING -> TaskStatus.RUNNING
                        AgentPhase.THINKING -> TaskStatus.PLANNING
                        AgentPhase.ACTING -> TaskStatus.RUNNING
                        AgentPhase.AWAITING_CONFIRM -> TaskStatus.PAUSED_CONFIRM
                        AgentPhase.AWAITING_USER_HANDOVER -> TaskStatus.PAUSED_HANDOVER
                        AgentPhase.KILLED -> TaskStatus.KILLED
                    },
                    goal = "State preview: ${phase.label}",
                    milestones = listOf(
                        Milestone("p1", "Core ring sweep", idx >= 1),
                        Milestone("p2", "Alert frame transition", idx >= 4),
                        Milestone("p3", "Collapsed kill state", idx >= 6),
                    ),
                    round = idx + 1,
                    maxRounds = 7,
                    activePackage = "com.android.settings",
                    lastThink = "Cycling ${phase.label} visual contract.",
                    lastAction = "preview(${phase.name.lowercase()})",
                    waveformAmplitude = amp,
                    demoModelActive = true,
                )
                idx++
                delay(1800L)
            }
        }
    }
}
