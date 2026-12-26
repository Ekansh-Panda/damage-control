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

/**
 * 60fps kinetic text reveal: smooth crossfade + micro vertical slide without layout thrashing.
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
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(tween(170, easing = FastOutSlowInEasing)) +
                slideInVertically(tween(190, easing = FastOutSlowInEasing)) { it / 3 })
                .togetherWith(
                    fadeOut(tween(110, easing = FastOutSlowInEasing)) +
                        slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { -it / 4 },
                )
        },
        label = "kinetic_text",
        modifier = modifier,
    ) { value ->
        Text(
            text = value,
            color = color,
            style = style,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}

/**
 * Snappy odometer rolling counter for round counts, latency, timers, and stats.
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
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 540f),
            ) { it / 2 } + fadeIn(tween(140, easing = FastOutSlowInEasing)))
                .togetherWith(
                    slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { -it / 2 } +
                        fadeOut(tween(100)),
                )
        },
        label = "rolling_value",
        modifier = modifier,
    ) { v ->
        Text(text = v, color = color, style = style, maxLines = 1)
    }
}

/**
 * GPU-composited staggered entrance + scroll-linked micro depth (deferred in graphicsLayer for 60fps).
 */
@Composable
fun Modifier.iglooCardMotion(
    index: Int = 0,
    scrollFraction: Float = 0f,
): Modifier = iglooCardMotion(index = index, scrollFractionProvider = { scrollFraction })

@Composable
fun Modifier.iglooCardMotion(
    index: Int = 0,
    scrollFractionProvider: () -> Float,
): Modifier {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (index > 0) {
            delay((index * 32L).coerceAtMost(96L))
        }
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "card_alpha",
    )
    val transY by animateFloatAsState(
        targetValue = if (visible) 0f else 24f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "card_ty",
    )
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.97f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "card_scale",
    )

    return this.graphicsLayer {
        this.alpha = alpha
        this.translationY = transY
        this.scaleX = scale
        this.scaleY = scale
        val frac = scrollFractionProvider()
        if (frac != 0f) {
            this.cameraDistance = 18f * density
            this.rotationX = (frac - 0.15f).coerceIn(-0.25f, 0.5f) * 2.0f
        }
    }
}

/**
 * Lightweight GPU-composited pulsing status halo radiating around the active Feri phase dot.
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
            animation = tween(durationMillis = if (isActive) 1300 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "halo_progress",
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    val s = 0.48f + pulse * 0.65f
                    scaleX = s
                    scaleY = s
                    alpha = (1f - pulse) * 0.55f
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
 * Smooth GPU-composited progress bar (no per-frame Brush allocation).
 */
@Composable
fun ShimmerProgressBar(
    progress: Float,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val clamped by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
        label = "progress_val",
    )
    val inf = rememberInfiniteTransition(label = "bar_shimmer")
    val shift by inf.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "bar_shift",
    )
    val fillBrush = remember(accent) {
        Brush.horizontalGradient(
            colors = listOf(accent.copy(alpha = 0.78f), Color.White.copy(alpha = 0.90f), accent),
        )
    }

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
                .background(fillBrush),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.32f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = shift * 320f
                        alpha = 0.42f
                    }
                    .background(Color.White),
            )
        }
    }
}
