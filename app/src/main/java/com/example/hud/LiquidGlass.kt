package com.example.hud

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

/**
 * High-performance 60fps Liquid Glassmorphism v3.
 * Eliminates per-card infinite animations, RenderEffect blur passes, and RuntimeShader allocations
 * over WebGL while preserving crisp Fresnel rims, layered translucency, specular hairlines,
 * and snappy spring-physics press compression.
 */

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    accent: Color = HudPalette.GlacialBlue,
    elevation: Dp = 14.dp,
    frostAlpha: Float = 0.36f,
    specularStrength: Float = 1.0f,
    animateSheen: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val smoothAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "glass_accent",
    )

    val coreBrush = remember(smoothAccent, frostAlpha) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.14f * (0.7f + frostAlpha)),
                HudPalette.SlateDeep.copy(alpha = (frostAlpha + 0.24f).coerceIn(0.36f, 0.84f)),
                smoothAccent.copy(alpha = 0.08f),
                HudPalette.VoidBase.copy(alpha = (frostAlpha + 0.34f).coerceIn(0.46f, 0.90f)),
            ),
            start = Offset(0f, 0f),
            end = Offset(760f, 920f),
        )
    }

    val fresnelBorderBrush = remember(smoothAccent, specularStrength) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.52f * specularStrength).coerceIn(0f, 0.82f)),
                smoothAccent.copy(alpha = (0.30f * specularStrength).coerceIn(0f, 0.64f)),
                Color.White.copy(alpha = 0.09f),
                smoothAccent.copy(alpha = 0.16f),
                Color.White.copy(alpha = (0.36f * specularStrength).coerceIn(0f, 0.68f)),
            ),
            start = Offset(0f, 0f),
            end = Offset(640f, 760f),
        )
    }

    val topHighlightBrush = remember(specularStrength) {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = (0.58f * specularStrength).coerceIn(0f, 0.85f)),
                Color.Transparent,
            ),
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(coreBrush, shape)
            .border(width = 1.dp, brush = fresnelBorderBrush, shape = shape),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.76f)
                .height(1.dp)
                .background(topHighlightBrush),
        )
        content()
    }
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    accent: Color = HudPalette.GlacialBlue,
    cornerRadius: Dp = 24.dp,
    frostAlpha: Float = 0.38f,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        accent = accent,
        frostAlpha = frostAlpha,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun LiquidGlassSectionHeader(
    eyebrow: String,
    title: String,
    accent: Color = HudPalette.GlacialBlue,
    trailing: (@Composable () -> Unit)? = null,
) {
    val smoothAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "hdr_accent",
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(smoothAccent),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = eyebrow.uppercase(),
                    color = smoothAccent.copy(alpha = 0.94f),
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.4.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                color = HudPalette.TextPrimary,
                style = TextStyle(
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun LiquidGlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = HudPalette.GlacialBlue,
    filled: Boolean = false,
    enabled: Boolean = true,
    contentColor: Color = if (filled) HudPalette.VoidBase else HudPalette.IceWhite,
) {
    val smoothAccent by animateColorAsState(accent, tween(200, easing = FastOutSlowInEasing), label = "btn_accent")
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 680f),
        label = "glass_btn_scale",
    )

    val shape = remember { RoundedCornerShape(16.dp) }
    val bgBrush = remember(filled, enabled, smoothAccent) {
        if (filled) {
            Brush.linearGradient(
                colors = listOf(
                    smoothAccent.copy(alpha = if (enabled) 0.96f else 0.35f),
                    Color.White.copy(alpha = if (enabled) 0.86f else 0.28f),
                ),
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (enabled) 0.15f else 0.05f),
                    smoothAccent.copy(alpha = if (enabled) 0.12f else 0.03f),
                    HudPalette.SlateDeep.copy(alpha = 0.56f),
                ),
            )
        }
    }

    val borderBrush = remember(enabled, smoothAccent) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (enabled) 0.48f else 0.14f),
                smoothAccent.copy(alpha = if (enabled) 0.32f else 0.08f),
                Color.White.copy(alpha = if (enabled) 0.16f else 0.06f),
            ),
        )
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgBrush, shape)
            .border(1.dp, borderBrush, shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = smoothAccent),
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) contentColor else HudPalette.TextMuted,
            style = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun LiquidGlassPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = HudPalette.GlacialBlue,
) {
    val smoothAccent by animateColorAsState(accent, tween(200, easing = FastOutSlowInEasing), label = "chip_accent")
    val bgTopAlpha by animateFloatAsState(if (selected) 0.34f else 0.08f, tween(160), label = "chip_bg")
    val borderAlpha by animateFloatAsState(if (selected) 0.58f else 0.18f, tween(160), label = "chip_bdr")

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else if (selected) 1.02f else 1f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 640f),
        label = "glass_chip_scale",
    )

    val shape = remember { RoundedCornerShape(999.dp) }
    val bgBrush = Brush.linearGradient(
        colors = listOf(
            if (selected) smoothAccent.copy(alpha = bgTopAlpha) else Color.White.copy(alpha = bgTopAlpha),
            if (selected) Color.White.copy(alpha = 0.16f) else HudPalette.SlateDeep.copy(alpha = 0.42f),
        ),
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgBrush, shape)
            .border(1.dp, Color.White.copy(alpha = borderAlpha), shape)
            .clickable(
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = ripple(color = smoothAccent),
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) HudPalette.IceWhite else HudPalette.TextSecondary,
            style = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                letterSpacing = 0.7.sp,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun LiquidGlassBadge(
    label: String,
    accent: Color = HudPalette.GlacialBlue,
    modifier: Modifier = Modifier,
) {
    val smoothAccent by animateColorAsState(accent, tween(200, easing = FastOutSlowInEasing), label = "badge_accent")
    val shape = remember { RoundedCornerShape(999.dp) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(smoothAccent.copy(alpha = 0.14f), shape)
            .border(1.dp, smoothAccent.copy(alpha = 0.42f), shape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        RollingValueText(
            value = label,
            color = smoothAccent,
            style = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.8.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}
