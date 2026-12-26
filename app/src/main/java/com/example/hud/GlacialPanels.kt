package com.example.hud

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.ActionLogEntry
import com.example.mind.AgentState
import com.example.mind.FeriSettingsSnapshot
import com.example.mind.MindCheckpoint
import com.example.mind.RoundTranscriptEntry
import com.example.mind.TaskStatus
import com.example.tools.CapturedNotification
import com.example.tools.CompiledSkill
import com.example.tools.FeriRoutine
import com.example.tools.ShizukuStatus
import com.example.tools.WakeLockStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.voice.TtsLogEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val tnumMono = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontFeatureSettings = "tnum",
)

@Composable
internal fun glassFieldColors(accent: Color) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = accent.copy(alpha = 0.85f),
    unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
    focusedTextColor = HudPalette.IceWhite,
    unfocusedTextColor = HudPalette.IceWhite,
    focusedLabelColor = accent,
    unfocusedLabelColor = HudPalette.TextMuted,
    cursorColor = accent,
    focusedContainerColor = Color.White.copy(alpha = 0.06f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
)

@Composable
fun GlacialMissionPanel(
    agentState: AgentState,
    transcript: List<RoundTranscriptEntry>,
    checkpoint: MindCheckpoint?,
    canResume: Boolean,
    goalInput: String,
    onGoalInputChange: (String) -> Unit,
    onSubmitGoal: () -> Unit,
    onResume: () -> Unit,
    onApproveStep: () -> Unit,
    onCancelStep: () -> Unit,
    onContinueHandover: () -> Unit,
    onSaveAsSkill: (String) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    var skillNameDraft by remember { mutableStateOf("") }
    var showSkillInput by remember { mutableStateOf(false) }

    LiquidGlassCard(accent = accent, modifier = modifier) {
        LiquidGlassSectionHeader(
            eyebrow = "MISSION // ${agentState.taskStatus.name}",
            title = if (agentState.goal.isBlank()) "Ready for orders, Ekansh" else agentState.goal,
            accent = accent,
            trailing = {
                LiquidGlassBadge(
                    label = "R${agentState.round}/${agentState.maxRounds}",
                    accent = accent,
                )
            },
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = goalInput,
            onValueChange = onGoalInputChange,
            label = {
                Text(
                    text = if (agentState.taskStatus == TaskStatus.RUNNING) "Queue mid-run message" else "Goal for Feri",
                    style = tnumMono.copy(fontSize = 11.sp),
                )
            },
            singleLine = true,
            colors = glassFieldColors(accent),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mission_goal_input"),
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidGlassButton(
                label = if (agentState.taskStatus == TaskStatus.RUNNING) "QUEUE" else "LAUNCH",
                onClick = onSubmitGoal,
                accent = accent,
                filled = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("mission_launch_button"),
            )
            if (canResume) {
                LiquidGlassButton(
                    label = "RESUME",
                    onClick = onResume,
                    accent = HudPalette.ActingMint,
                    modifier = Modifier.testTag("mission_resume_button"),
                )
            }
            if (transcript.isNotEmpty()) {
                LiquidGlassButton(
                    label = "SAVE MAP",
                    onClick = { showSkillInput = !showSkillInput },
                    accent = HudPalette.GlacialBlue,
                    modifier = Modifier.testTag("mission_save_skill_toggle"),
                )
            }
        }

        if (showSkillInput) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = skillNameDraft,
                    onValueChange = { skillNameDraft = it },
                    label = { Text("Skill name", style = tnumMono) },
                    singleLine = true,
                    colors = glassFieldColors(accent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
                LiquidGlassButton(
                    label = "SAVE",
                    onClick = {
                        val name = skillNameDraft.trim().ifBlank { "Saved Flow" }
                        onSaveAsSkill(name)
                        skillNameDraft = ""
                        showSkillInput = false
                    },
                    accent = accent,
                    filled = true,
                )
            }
        }

        // Confirmation pause banner
        if (agentState.taskStatus == TaskStatus.PAUSED_CONFIRM) {
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HudPalette.AlertAmber.copy(alpha = 0.14f))
                    .border(1.dp, HudPalette.AlertAmber.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
            ) {
                Column {
                    Text(
                        text = "SAFETY CONFIRMATION REQUIRED",
                        color = HudPalette.AlertAmber,
                        style = tnumMono.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = agentState.lastAction.ifBlank { "Sensitive action paused." },
                        color = HudPalette.IceWhite,
                        style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            label = "ALLOW ONCE",
                            onClick = onApproveStep,
                            accent = HudPalette.AlertAmber,
                            filled = true,
                            modifier = Modifier.weight(1f).testTag("mind_confirm_allow"),
                        )
                        LiquidGlassButton(
                            label = "CANCEL",
                            onClick = onCancelStep,
                            accent = HudPalette.CrimsonAbort,
                            modifier = Modifier.weight(1f).testTag("mind_confirm_cancel"),
                        )
                    }
                }
            }
        }

        // Password/CAPTCHA handover banner
        if (agentState.taskStatus == TaskStatus.PAUSED_HANDOVER) {
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HudPalette.HandoverRose.copy(alpha = 0.14f))
                    .border(1.dp, HudPalette.HandoverRose.copy(alpha = 0.52f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
            ) {
                Column {
                    Text(
                        text = "YOUR TURN, EKANSH",
                        color = HudPalette.HandoverRose,
                        style = tnumMono.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = agentState.handoverReason ?: "Complete the protected input manually, then tap Continue.",
                        color = HudPalette.IceWhite,
                        style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidGlassButton(
                        label = "CONTINUE TASK",
                        onClick = onContinueHandover,
                        accent = HudPalette.HandoverRose,
                        filled = true,
                        modifier = Modifier.fillMaxWidth().testTag("mind_handover_continue"),
                    )
                }
            }
        }

        // Live Milestones
        if (agentState.milestones.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            val doneCount = agentState.milestones.count { it.done }
            val totalCount = agentState.milestones.size
            val progress = if (totalCount > 0) doneCount.toFloat() / totalCount.toFloat() else 0f
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "MILESTONES",
                    color = HudPalette.TextMuted,
                    style = tnumMono.copy(fontSize = 10.sp, letterSpacing = 1.1.sp),
                )
                RollingValueText(
                    value = "$doneCount/$totalCount DONE",
                    color = accent,
                    style = tnumMono.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Spacer(Modifier.height(6.dp))
            ShimmerProgressBar(progress = progress, accent = accent)
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                agentState.milestones.forEach { m ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (m.done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = if (m.done) "Done" else "Pending",
                            tint = if (m.done) HudPalette.ActingMint else HudPalette.TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = m.title,
                            color = if (m.done) HudPalette.IceWhite else HudPalette.TextSecondary,
                            style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Last answer
        if (agentState.lastAnswer.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
            ) {
                Text(
                    text = agentState.lastAnswer,
                    color = HudPalette.IceWhite,
                    style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp, lineHeight = 19.sp),
                )
            }
        }

        // Compact Transcript
        if (transcript.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "THINK / ACTION TRACE",
                color = HudPalette.TextMuted,
                style = tnumMono.copy(letterSpacing = 1.2.sp),
            )
            Spacer(Modifier.height(6.dp))
            transcript.takeLast(6).forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = "R${entry.round}",
                        color = accent,
                        style = tnumMono.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.width(28.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${entry.actionSummary} -> ${entry.resultCode}",
                            color = HudPalette.IceWhite,
                            style = tnumMono.copy(fontSize = 11.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (entry.think.isNotBlank()) {
                            Text(
                                text = entry.think,
                                color = HudPalette.TextMuted,
                                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 11.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        } else if (checkpoint != null && checkpoint.status != TaskStatus.IDLE) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Saved checkpoint: ${checkpoint.status.name} (R${checkpoint.round})",
                color = HudPalette.TextMuted,
                style = tnumMono,
            )
        }
    }
}

@Composable
fun GlacialSkillsPanel(
    skills: List<CompiledSkill>,
    lastReplayStatus: String?,
    onReplaySkill: (CompiledSkill) -> Unit,
    onDeleteSkill: (String) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    LiquidGlassCard(accent = accent, modifier = modifier) {
        LiquidGlassSectionHeader(
            eyebrow = "PHONECLI // NAVIGATION MAPS",
            title = "Compiled Skills",
            accent = accent,
            trailing = { LiquidGlassBadge(label = "${skills.size} MAPS", accent = accent) },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Zero-LLM deterministic flows. Falls back to Feri Mind if screen layout changes.",
            color = HudPalette.TextSecondary,
            style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 12.sp),
        )

        if (!lastReplayStatus.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(text = lastReplayStatus, color = HudPalette.IceWhite, style = tnumMono)
            }
        }

        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            skills.forEach { skill ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(12.dp),
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = skill.name,
                                    color = HudPalette.IceWhite,
                                    style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                )
                                Text(
                                    text = "${skill.steps.size} steps • ${skill.runCount} runs • ${skill.targetPackage}",
                                    color = HudPalette.TextMuted,
                                    style = tnumMono.copy(fontSize = 10.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!skill.id.startsWith("sk_")) {
                                IconButton(
                                    onClick = { onDeleteSkill(skill.id) },
                                    modifier = Modifier.testTag("delete_skill_${skill.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete skill",
                                        tint = HudPalette.TextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = skill.description,
                            color = HudPalette.TextSecondary,
                            style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 12.sp),
                        )
                        Spacer(Modifier.height(8.dp))
                        LiquidGlassButton(
                            label = "REPLAY ZERO-LLM",
                            onClick = { onReplaySkill(skill) },
                            accent = accent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("replay_skill_${skill.id}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GlacialRoutinesAndInboxPanel(
    routines: List<FeriRoutine>,
    notifications: List<CapturedNotification>,
    notificationAccessEnabled: Boolean,
    onToggleRoutine: (String, Boolean) -> Unit,
    onRunRoutineNow: (FeriRoutine) -> Unit,
    onReplyNotification: (CapturedNotification, String, Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    var replyingToKey by remember { mutableStateOf<String?>(null) }
    var replyDraft by remember { mutableStateOf("") }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Routines card
        LiquidGlassCard(accent = accent) {
            LiquidGlassSectionHeader(
                eyebrow = "AUTOPILOT // SCHEDULES",
                title = "Routines",
                accent = accent,
                trailing = { LiquidGlassBadge(label = "${routines.count { it.enabled }} ON", accent = accent) },
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                routines.forEach { routine ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = if (routine.enabled) accent else HudPalette.TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = routine.name,
                                color = HudPalette.IceWhite,
                                style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = "${routine.scheduleSpec} • ${routine.lastRunStatus}",
                                color = HudPalette.TextMuted,
                                style = tnumMono.copy(fontSize = 10.sp),
                            )
                        }
                        IconButton(
                            onClick = { onRunRoutineNow(routine) },
                            modifier = Modifier.testTag("run_routine_${routine.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = "Run routine now",
                                tint = accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Switch(
                            checked = routine.enabled,
                            onCheckedChange = { onToggleRoutine(routine.id, it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = HudPalette.IceWhite,
                                checkedTrackColor = accent.copy(alpha = 0.55f),
                                uncheckedThumbColor = HudPalette.TextMuted,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
                            ),
                        )
                    }
                }
            }
        }

        // Notification Listener Inbox card
        LiquidGlassCard(accent = accent) {
            LiquidGlassSectionHeader(
                eyebrow = if (notificationAccessEnabled) "LIVE LISTENER" else "DEMO INBOX",
                title = "Notifications",
                accent = accent,
                trailing = {
                    if (!notificationAccessEnabled) {
                        LiquidGlassButton(
                            label = "ENABLE",
                            onClick = onOpenNotificationSettings,
                            accent = accent,
                            modifier = Modifier.testTag("open_notif_listener_btn"),
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            if (notifications.isEmpty()) {
                Text(
                    text = "Inbox clear.",
                    color = HudPalette.TextMuted,
                    style = tnumMono,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    notifications.take(8).forEach { item ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                .padding(12.dp),
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.NotificationsActive,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = item.title,
                                        color = HudPalette.IceWhite,
                                        style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (item.canReply) {
                                        LiquidGlassBadge(label = "REPLY", accent = HudPalette.ActingMint)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.text,
                                    color = HudPalette.TextSecondary,
                                    style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 12.sp),
                                )
                                Text(
                                    text = item.packageName,
                                    color = HudPalette.TextMuted,
                                    style = tnumMono.copy(fontSize = 10.sp),
                                )
                                if (item.canReply) {
                                    Spacer(Modifier.height(8.dp))
                                    if (replyingToKey == item.key) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            OutlinedTextField(
                                                value = replyDraft,
                                                onValueChange = { replyDraft = it },
                                                label = { Text("Reply", style = tnumMono) },
                                                singleLine = true,
                                                colors = glassFieldColors(accent),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f),
                                            )
                                            LiquidGlassButton(
                                                label = "SEND",
                                                onClick = {
                                                    onReplyNotification(item, replyDraft, true)
                                                    replyDraft = ""
                                                    replyingToKey = null
                                                },
                                                accent = HudPalette.ActingMint,
                                                filled = true,
                                            )
                                            IconButton(onClick = { replyingToKey = null }) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Close,
                                                    contentDescription = "Cancel reply",
                                                    tint = HudPalette.TextMuted,
                                                )
                                            }
                                        }
                                    } else {
                                        LiquidGlassButton(
                                            label = "GUARDED INLINE REPLY",
                                            onClick = {
                                                replyingToKey = item.key
                                                replyDraft = "On my way, Ekansh sent this."
                                            },
                                            accent = accent,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlacialStreamPanel(
    actionLogs: List<ActionLogEntry>,
    ttsLogs: List<TtsLogEntry>,
    onClearLogs: () -> Unit,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    LiquidGlassCard(accent = accent, modifier = modifier) {
        LiquidGlassSectionHeader(
            eyebrow = "TELEMETRY // LIVE LOG",
            title = "Event Stream",
            accent = accent,
            trailing = {
                LiquidGlassButton(
                    label = "CLEAR",
                    onClick = onClearLogs,
                    accent = HudPalette.TextSecondary,
                    modifier = Modifier.testTag("stream_clear_button"),
                )
            },
        )
        Spacer(Modifier.height(10.dp))

        if (actionLogs.isEmpty() && ttsLogs.isEmpty()) {
            Text(text = "No events recorded yet.", color = HudPalette.TextMuted, style = tnumMono)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                actionLogs.take(28).forEach { log ->
                    val statusColor = when (log.resultCode) {
                        "ok" -> HudPalette.ActingMint
                        "killed", "password_field" -> HudPalette.CrimsonAbort
                        "confirm_required" -> HudPalette.AlertAmber
                        else -> HudPalette.TextSecondary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.04f))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = timeFmt.format(Date(log.timestampMs)),
                            color = HudPalette.TextMuted,
                            style = tnumMono.copy(fontSize = 10.sp),
                            modifier = Modifier.width(58.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${log.command}  [${log.resultCode}]",
                                color = statusColor,
                                style = tnumMono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!log.detail.isNullOrBlank()) {
                                Text(
                                    text = log.detail.orEmpty(),
                                    color = HudPalette.TextSecondary,
                                    style = TextStyle(fontFamily = SpaceGroteskFontFamily, fontSize = 11.sp),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (ttsLogs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "VOICE EVENTS",
                        color = HudPalette.TextMuted,
                        style = tnumMono.copy(letterSpacing = 1.2.sp),
                    )
                    ttsLogs.take(8).forEach { tv ->
                        Text(
                            text = "${timeFmt.format(Date(tv.timestampMs))} [${tv.event}] ${tv.text}",
                            color = HudPalette.TextSecondary,
                            style = tnumMono.copy(fontSize = 10.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GlacialVitalsPanel(
    agentState: AgentState,
    settings: FeriSettingsSnapshot,
    shizukuStatus: ShizukuStatus,
    wakeLockStatus: WakeLockStatus,
    demoCycleEnabled: Boolean,
    onToggleLiteMode: () -> Unit,
    onToggleDemoCycle: () -> Unit,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    LiquidGlassCard(accent = accent, modifier = modifier) {
        LiquidGlassSectionHeader(
            eyebrow = "HARDWARE // SECURITY",
            title = "Vitals",
            accent = accent,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = if (settings.keystoreHardwareReady) HudPalette.ActingMint else HudPalette.GlacialBlue,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (settings.keystoreHardwareReady) "KEYSTORE HW" else "AES VAULT",
                        color = HudPalette.IceWhite,
                        style = tnumMono.copy(fontSize = 10.sp),
                    )
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VitalTile("ROUND", "${agentState.round}/${agentState.maxRounds}", accent, Modifier.weight(1f))
            VitalTile("BACKEND", shizukuStatus.modeLabel, accent, Modifier.weight(1f))
            VitalTile("SDK", "API ${Build.VERSION.SDK_INT}", accent, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VitalTile("DEVICE", Build.MODEL.take(12), accent, Modifier.weight(1f))
            VitalTile(
                "BRAIN",
                if (settings.useDemoModel) "DEMO" else settings.providerId.uppercase(),
                accent,
                Modifier.weight(1f),
            )
            VitalTile(
                "VISION",
                if (settings.visionEnabled) "OPT-IN ON" else "TEXT ONLY",
                accent,
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VitalTile(
                "WAKELOCK",
                if (wakeLockStatus.held) "HELD #${wakeLockStatus.renewals}" else "IDLE",
                if (wakeLockStatus.held) HudPalette.ActingMint else accent,
                Modifier.weight(1f),
            )
            VitalTile(
                "DOZE",
                if (wakeLockStatus.ignoringBatteryOptimizations) "EXEMPT" else "LIMITED",
                if (wakeLockStatus.ignoringBatteryOptimizations) HudPalette.ActingMint else HudPalette.AlertAmber,
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidGlassButton(
                label = if (settings.hudLiteMode) "RENDER: LITE" else "RENDER: 3D GL",
                onClick = onToggleLiteMode,
                accent = accent,
                modifier = Modifier.weight(1f).testTag("vitals_lite_toggle"),
            )
            LiquidGlassButton(
                label = if (demoCycleEnabled) "CYCLE: ON" else "PREVIEW 7 STATES",
                onClick = onToggleDemoCycle,
                accent = accent,
                filled = demoCycleEnabled,
                modifier = Modifier.weight(1f).testTag("vitals_cycle_toggle"),
            )
        }
    }
}

@Composable
private fun VitalTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = accent.copy(alpha = 0.85f),
            style = tnumMono.copy(fontSize = 9.sp, letterSpacing = 1.sp),
        )
        Spacer(Modifier.height(2.dp))
        RollingValueText(
            value = value,
            color = HudPalette.IceWhite,
            style = tnumMono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
internal fun PhaseDot(color: Color, modifier: Modifier = Modifier) {
    PulsingPhaseHalo(color = color, size = 12.dp, modifier = modifier)
}
