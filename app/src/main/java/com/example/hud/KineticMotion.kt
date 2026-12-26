package com.example.hud

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val SCRAMBLE_GLYPHS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789//_#*"

/**
 * Igloo.inc-style monospace glyph scramble reveal whenever text changes.
 */
@Composable
fun ScrambleText(
    text: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    var displayed by remember { mutableStateOf(text) }

    LaunchedEffect(text) {
        if (text.isBlank()) {
            displayed = text
            return@LaunchedEffect
        }
        val steps = 8
        for (s in 1..steps) {
            val revealedCount = (text.length * s) / steps
            displayed = buildString {
                for (i in text.indices) {
                    val ch = text[i]
                    when {
                        i < revealedCount || ch == ' ' || ch == '\n' -> append(ch)
                        else -> append(SCRAMBLE_GLYPHS[(i * 7 + s * 13 + text.length) % SCRAMBLE_GLYPHS.length])
                    }
                }
            }
            delay(22L)
        }
        displayed = text
    }

    Text(
        text = displayed,
        color = color,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier,
    )
}

/**
 * Vertical odometer rolling counter for round counts, latency, timers, and stats.
 */
@Composable
fun RollingValueText(
    value: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = value,
        transitionSpec = {
            (slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) { it } + fadeIn(tween(180)))
                .togetherWith(
                    slideOutVertically(tween(160)) { -it } + fadeOut(tween(140)),
                )
        },
        label = "rolling_value",
        modifier = modifier,
    ) { v ->
        Text(text = v, color = color, style = style, maxLines = 1)
    }
}

/**
 * Staggered spring entrance + subtle scroll-linked 3D perspective tilt matching igloo.inc depth.
 */
@Composable
fun Modifier.iglooCardMotion(
    index: Int = 0,
    scrollFraction: Float = 0f,
): Modifier {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index * 55L).coerceAtMost(240L))
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "card_alpha",
    )
    val transY by animateFloatAsState(
        targetValue = if (visible) 0f else 48f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "card_ty",
    )
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "card_scale",
    )

    return this.graphicsLayer {
        this.alpha = alpha
        this.translationY = transY
        this.scaleX = scale
        this.scaleY = scale
        this.cameraDistance = 16f * density
        // Subtle living 3D tilt reacting to scroll depth
        this.rotationX = (scrollFraction - 0.15f).coerceIn(-0.4f, 0.85f) * 3.2f
    }
}

/**
 * Multi-ring pulsing status halo radiating around the active Feri phase dot.
 */
@Composable
fun PulsingPhaseHalo(
    color: Color,
    isActive: Boolean = true,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "phase_halo")
    val pulse by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 1500 else 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "halo_progress",
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    val s = 0.45f + pulse * 0.75f
                    scaleX = s
                    scaleY = s
                    alpha = (1f - pulse) * 0.65f
                }
                .clip(CircleShape)
                .background(color),
        )
        Box(
            modifier = Modifier
                .size(size * 0.46f)
                .clip(CircleShape)
                .background(color),
        )
    }
}

/**
 * Flowing liquid glacial shimmer progress bar (for milestones & active task progress).
 */
@Composable
fun ShimmerProgressBar(
    progress: Float,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val clamped by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "progress_val",
    )
    val inf = rememberInfiniteTransition(label = "bar_shimmer")
    val shift by inf.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "bar_shift",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.92f),
                            accent.copy(alpha = 0.68f),
                        ),
                        startX = shift * 300f - 120f,
                        endX = shift * 300f + 120f,
                    ),
                ),
        )
    }
}
