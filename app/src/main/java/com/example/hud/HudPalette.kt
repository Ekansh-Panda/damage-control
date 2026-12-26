package com.example.hud

import androidx.compose.ui.graphics.Color
import com.example.mind.AgentPhase

/**
 * Igloo.inc glacial palette + distinct Apple Liquid Glass phase accents.
 * Calm, translucent, frosted monochrome baseline with crisp semantic tinting.
 */
object HudPalette {
    val VoidBase = Color(0xFF0B0F16)
    val SlateDeep = Color(0xFF121822)
    val SlateMid = Color(0xFF1B212C)
    val Charcoal = Color(0xFF383E4E)
    val FrostGray = Color(0xFFB6BAC5)
    val IceWhite = Color(0xFFEEF3F8)

    val GlassScrim = Color(0x66161C28)
    val GlassScrimDeep = Color(0x9E0E131D)
    val GridLine = Color(0xFF1B2433)

    val TextPrimary = IceWhite
    val TextSecondary = Color(0xFFBAC3D2)
    val TextMuted = Color(0xFF7D8799)

    // 7 distinct AgentPhase accents calibrated for glacial frosted glass
    val GlacialBlue = Color(0xFF94BBD9)
    val ListeningTungsten = Color(0xFFE8C99B)
    val ThinkingWhite = Color(0xFFFFFFFF)
    val ActingMint = Color(0xFF98D4C2)
    val AlertAmber = Color(0xFFE5A970)
    val HandoverRose = Color(0xFFD9959A)
    val KilledAsh = Color(0xFF64748B)
    val KilledHairline = Color(0xFFC96A6A)
    val CrimsonAbort = Color(0xFFDC5B63)

    fun accentFor(phase: AgentPhase): Color = when (phase) {
        AgentPhase.IDLE -> GlacialBlue
        AgentPhase.LISTENING -> ListeningTungsten
        AgentPhase.THINKING -> ThinkingWhite
        AgentPhase.ACTING -> ActingMint
        AgentPhase.AWAITING_CONFIRM -> AlertAmber
        AgentPhase.AWAITING_USER_HANDOVER -> HandoverRose
        AgentPhase.KILLED -> KilledAsh
    }

    fun speedMultiplierFor(phase: AgentPhase): Float = when (phase) {
        AgentPhase.IDLE -> 0.85f
        AgentPhase.LISTENING -> 1.35f
        AgentPhase.THINKING -> 2.85f
        AgentPhase.ACTING -> 2.1f
        AgentPhase.AWAITING_CONFIRM -> 0.9f
        AgentPhase.AWAITING_USER_HANDOVER -> 0.75f
        AgentPhase.KILLED -> 0.0f
    }
}
