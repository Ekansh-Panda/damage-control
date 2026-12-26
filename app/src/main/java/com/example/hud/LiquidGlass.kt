package com.example.hud

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * Apple visionOS / iOS 26 Liquid Glassmorphism v2 — now with:
 * - LIVE animated `uTime` uniform inside the Android 13+ AGSL caustic shader
 * - Smooth `animateColorAsState` morphing across all 7 phase accents
 * - Sweeping diagonal specular sheen + dual-specular Fresnel rim + inner frost bounce
 * - Spring-physics press compression and 48.dp min touch targets
 */

private const val LIQUID_CAUSTIC_AGSL = """
    uniform float2 resolution;
    uniform float4 tint;
    uniform float intensity;
    uniform float uTime;

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(resolution, float2(1.0, 1.0));
        float sweep = fract(uTime * 0.14);
        float band = exp(-pow((uv.x * 0.65 + uv.y * 0.45 - sweep * 1.45 + 0.25) * 4.8, 2.0));
        float diag = smoothstep(0.0, 0.72, 1.0 - (uv.x * 0.62 + uv.y * 0.72));
        float wave = 0.5 + 0.5 * sin((uv.x * 5.0 + uv.y * 3.8 + uTime * 1.1) * 3.14159);
        float rimTop = smoothstep(0.11, 0.0, uv.y) * 0.46;
        float bottomBounce = smoothstep(0.50, 1.0, uv.x * 0.45 + uv.y * 0.85) * 0.30;
        float sheen = (diag * (0.24 + 0.14 * wave) + band * 0.38 + rimTop + bottomBounce) * intensity;
        float3 col = mix(float3(0.95, 0.98, 1.0), tint.rgb, 0.32);
        return half4(col * sheen, sheen * 0.36);
    }
"""

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    accent: Color = HudPalette.GlacialBlue,
    elevation: Dp = 14.dp,
    frostAlpha: Float = 0.36f,
    specularStrength: Float = 1.0f,
    animateSheen: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val smoothAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(durationMillis = 480),
        label = "glass_accent",
    )

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_CAUSTIC_AGSL) }.getOrNull()
        } else {
            null
        }
    }

    val inf = rememberInfiniteTransition(label = "liquid_glass_time")
    val animTime by inf.animateFloat(
        initialValue = 0f,
        targetValue = 100f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "caustic_uTime",
    )

    val coreBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.15f * (0.65f + frostAlpha)),
            HudPalette.SlateDeep.copy(alpha = (frostAlpha + 0.16f).coerceIn(0.26f, 0.78f)),
            smoothAccent.copy(alpha = 0.08f),
            HudPalette.VoidBase.copy(alpha = (frostAlpha + 0.28f).coerceIn(0.36f, 0.86f)),
        ),
        start = Offset(0f, 0f),
        end = Offset(900f, 1100f),
    )

    val fresnelBorderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = (0.60f * specularStrength).coerceIn(0f, 0.88f)),
            smoothAccent.copy(alpha = (0.34f * specularStrength).coerceIn(0f, 0.70f)),
            Color.White.copy(alpha = 0.09f),
            smoothAccent.copy(alpha = 0.18f),
            Color.White.copy(alpha = (0.44f * specularStrength).coerceIn(0f, 0.76f)),
        ),
        start = Offset(0f, 0f),
        end = Offset(720f, 820f),
    )

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.62f),
                spotColor = smoothAccent.copy(alpha = 0.28f),
            )
            .clip(shape)
            .background(coreBrush, shape)
            .drawBehind {
                // Soft inner frosted ambient rim + drifting fallback caustic sweep (all API levels)
                if (animateSheen) {
                    val sweepFrac = (animTime * 0.14f) % 1.0f
                    val sx = size.width * (sweepFrac * 1.8f - 0.4f)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.08f * specularStrength),
                                smoothAccent.copy(alpha = 0.06f * specularStrength),
                                Color.Transparent,
                            ),
                            start = Offset(sx - 180f, 0f),
                            end = Offset(sx + 180f, size.height),
                        ),
                    )
                }
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.10f * specularStrength),
                    topLeft = Offset(1.5f, 1.5f),
                    size = androidx.compose.ui.geometry.Size(
                        (size.width - 3f).coerceAtLeast(0f),
                        (size.height - 3f).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            .border(width = 1.dp, brush = fresnelBorderBrush, shape = shape),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        renderEffect = RenderEffect.createBlurEffect(
                            26f,
                            26f,
                            Shader.TileMode.CLAMP,
                        ).asComposeRenderEffect()
                    }
                    .drawBehind {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader != null &&
                            size.width > 0f && size.height > 0f
                        ) {
                            shader.setFloatUniform("resolution", size.width, size.height)
                            shader.setFloatUniform("tint", smoothAccent.red, smoothAccent.green, smoothAccent.blue, 1f)
                            shader.setFloatUniform("intensity", 0.58f * specularStrength)
                            shader.setFloatUniform("uTime", if (animateSheen) animTime else 0f)
                            drawRect(brush = ShaderBrush(shader))
                        } else {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.09f * specularStrength),
                                        smoothAccent.copy(alpha = 0.10f),
                                        Color.Transparent,
                                    ),
                                    center = Offset(120f + if (animateSheen) ((animTime * 42f) % 240f) else 0f, 40f),
                                    radius = 520f,
                                ),
                            )
                        }
                    },
            )
        }
        // Top-edge liquid specular hairline
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.78f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.62f * specularStrength),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        content()
    }
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    accent: Color = HudPalette.GlacialBlue,
    cornerRadius: Dp = 24.dp,
    frostAlpha: Float = 0.36f,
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
    val smoothAccent by animateColorAsState(accent, tween(420), label = "hdr_accent")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulsingPhaseHalo(color = smoothAccent, size = 12.dp)
                Spacer(Modifier.width(6.dp))
                ScrambleText(
                    text = eyebrow.uppercase(),
                    color = smoothAccent.copy(alpha = 0.94f),
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.4.sp,
                        fontFeatureSettings = "tnum",
                    ),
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
    val smoothAccent by animateColorAsState(accent, tween(380), label = "btn_accent")
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "glass_btn_scale",
    )

    val shape = RoundedCornerShape(16.dp)
    val bgBrush = if (filled) {
        Brush.linearGradient(
            colors = listOf(
                smoothAccent.copy(alpha = if (enabled) 0.96f else 0.35f),
                Color.White.copy(alpha = if (enabled) 0.85f else 0.28f),
            ),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (enabled) 0.16f else 0.05f),
                smoothAccent.copy(alpha = if (enabled) 0.12f else 0.03f),
                HudPalette.SlateDeep.copy(alpha = 0.50f),
            ),
        )
    }

    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (enabled) 0.54f else 0.14f),
            smoothAccent.copy(alpha = if (enabled) 0.34f else 0.08f),
            Color.White.copy(alpha = if (enabled) 0.18f else 0.06f),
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
    val smoothAccent by animateColorAsState(accent, tween(380), label = "chip_accent")
    val bgTopAlpha by animateFloatAsState(if (selected) 0.36f else 0.08f, tween(260), label = "chip_bg")
    val borderAlpha by animateFloatAsState(if (selected) 0.62f else 0.18f, tween(260), label = "chip_bdr")

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else if (selected) 1.03f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "glass_chip_scale",
    )

    val shape = RoundedCornerShape(999.dp)
    val bgBrush = Brush.linearGradient(
        colors = listOf(
            if (selected) smoothAccent.copy(alpha = bgTopAlpha) else Color.White.copy(alpha = bgTopAlpha),
            if (selected) Color.White.copy(alpha = 0.18f) else HudPalette.SlateDeep.copy(alpha = 0.38f),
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
    val smoothAccent by animateColorAsState(accent, tween(380), label = "badge_accent")
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(smoothAccent.copy(alpha = 0.14f), shape)
            .border(1.dp, smoothAccent.copy(alpha = 0.44f), shape)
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
