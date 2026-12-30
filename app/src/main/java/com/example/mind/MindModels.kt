package com.example.mind

enum class AgentPhase(val label: String) {
    IDLE("IDLE"),
    LISTENING("LISTENING"),
    THINKING("THINKING"),
    ACTING("ACTING"),
    AWAITING_CONFIRM("CRED ALERT"),
    AWAITING_USER_HANDOVER("YOUR TURN"),
    KILLED("KILLED"),
}

enum class TaskStatus(val label: String) {
    IDLE("IDLE"),
    PLANNING("PLANNING"),
    RUNNING("RUNNING"),
    PAUSED_CONFIRM("AWAITING CONFIRM"),
    PAUSED_HANDOVER("YOUR TURN"),
    LOOP_ASK_USER("LOOP DETECTED"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    BUDGET_STOPPED("BUDGET STOP"),
    KILLED("KILLED"),
}

data class Milestone(
    val id: String,
    val title: String,
    val done: Boolean = false,
)

data class MindPlan(
    val milestones: List<Milestone>,
)

data class MindAction(
    val name: String,
    val args: Map<String, String> = emptyMap(),
) {
    fun signature(): String {
        val sortedArgs = args.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
        return "$name($sortedArgs)"
    }
}

data class MindDecision(
    val think: String,
    val action: MindAction? = null,
    val note: String? = null,
    val milestoneDone: String? = null,
    val finished: Boolean = false,
    val answer: String? = null,
    val sensitive: Boolean = false,
    val needsHandover: Boolean = false,
    val handoverReason: String? = null,
    val facts: List<Triple<String, String, String>> = emptyList(),
)

data class RoundTranscriptEntry(
    val round: Int,
    val think: String,
    val actionSummary: String,
    val resultCode: String,
    val diffSummary: String,
    val timestampMs: Long,
)

data class MindCheckpoint(
    val goal: String,
    val plan: List<Milestone>,
    val milestoneIdx: Int,
    val round: Int,
    val notes: List<String>,
    val summary: String,
    val historyTail: List<RoundTranscriptEntry>,
    val status: TaskStatus,
    val updatedAtMs: Long,
    val elapsedMs: Long = 0L,
    val lastDiff: String = "",
    val lastResult: String = "",
    val lastAnswer: String? = null,
    val pendingAction: MindAction? = null,
    val handoverReason: String? = null,
)

data class MindNote(
    val id: Long,
    val text: String,
    val createdAtMs: Long,
)

enum class PulseTarget {
    MISSION,
    STREAM,
    VITALS,
    SYSTEM,
}

data class ActionPulseEvent(
    val id: Long,
    val target: PulseTarget,
    val phase: AgentPhase,
    val timestampMs: Long,
)

data class AgentState(
    val phase: AgentPhase = AgentPhase.IDLE,
    val taskStatus: TaskStatus = TaskStatus.IDLE,
    val goal: String = "",
    val milestones: List<Milestone> = emptyList(),
    val round: Int = 0,
    val maxRounds: Int = DEFAULT_MAX_ROUNDS,
    val elapsedMs: Long = 0L,
    val maxDurationMs: Long = DEFAULT_MAX_MINUTES * 60_000L,
    val activePackage: String = "",
    val lastThink: String = "",
    val lastAction: String = "",
    val lastAnswer: String = "",
    val handoverReason: String? = null,
    val queuedMessages: Int = 0,
    val waveformAmplitude: Float = 0.18f,
    val demoModelActive: Boolean = true,
)

object FeriPersona {
    const val SYSTEM_PROMPT =
        "You are Feri, a female AI companion. Warm, precise, short sentences. " +
            "You call the user Ekansh. You never pretend to be human. " +
            "You report honestly, including failures. Safety rules are non-negotiable. " +
            "TEXT ONLY: you receive compact UI node JSON, never screenshots. " +
            "Reply with EXACTLY one valid JSON object and no markdown."
}
