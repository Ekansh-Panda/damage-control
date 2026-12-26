package com.example.hud

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.example.mind.ActionPulseEvent
import com.example.mind.AgentPhase
import kotlinx.coroutines.flow.SharedFlow

/**
 * Sandboxed offline WebGL/GLSL host rendering assets/igloo_scene.html v2.
 * Supports 6-chapter 3D camera fly-throughs, scroll-driven dissolve, pulse shockwaves,
 * and inertial drag impulses forwarded from Compose.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun IglooWebGLView(
    phase: AgentPhase,
    accent: Color,
    amplitude: Float,
    chapterIndex: Int,
    scrollFraction: Float,
    liteMode: Boolean,
    dragDelta: Pair<Float, Float>,
    dragSeq: Long,
    pulseEvents: SharedFlow<ActionPulseEvent>,
    modifier: Modifier = Modifier,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }

    val speed = HudPalette.speedMultiplierFor(phase)
    val killedFlag = if (phase == AgentPhase.KILLED) 1f else 0f

    LaunchedEffect(pageLoaded, accent, amplitude, chapterIndex, scrollFraction, speed, killedFlag, liteMode) {
        if (!pageLoaded) return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        val js = String.format(
            java.util.Locale.US,
            "window.igloo && window.igloo.setState({accent:[%.3f,%.3f,%.3f],amp:%.3f,chapter:%d,scrollFrac:%.3f,speed:%.3f,killed:%.1f,lite:%s});",
            accent.red, accent.green, accent.blue,
            amplitude.coerceIn(0f, 1f),
            chapterIndex,
            scrollFraction.coerceIn(0f, 1f),
            speed,
            killedFlag,
            if (liteMode) "true" else "false",
        )
        wv.evaluateJavascript(js, null)
    }

    LaunchedEffect(dragSeq, pageLoaded) {
        if (!pageLoaded || dragSeq == 0L) return@LaunchedEffect
        val js = String.format(
            java.util.Locale.US,
            "window.igloo && window.igloo.drag(%.2f,%.2f);",
            dragDelta.first,
            dragDelta.second,
        )
        webViewRef?.evaluateJavascript(js, null)
    }

    LaunchedEffect(pulseEvents, pageLoaded) {
        if (!pageLoaded) return@LaunchedEffect
        pulseEvents.collect {
            webViewRef?.evaluateJavascript("window.igloo && window.igloo.pulse();", null)
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            webViewRef?.onPause()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                setBackgroundColor(AndroidColor.parseColor("#0B0F16"))
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowContentAccess = false
                    allowFileAccess = true
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    blockNetworkLoads = true
                    mediaPlaybackRequiresUserGesture = true
                }
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        pageLoaded = true
                    }
                }
                loadUrl("file:///android_asset/igloo_scene.html")
                webViewRef = this
            }
        },
        update = { wv -> webViewRef = wv },
    )
}
