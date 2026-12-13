package com.example.sunflix.ui

import androidx.compose.ui.unit.sp

import androidx.compose.ui.text.font.FontWeight

import androidx.compose.material3.Text

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sunflix.R
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * Kino-Start (eigener Sunflix-Stil): Schriftzug schlägt mit tiefem Schlag ein, leuchtet auf,
 * dann fliegt die Kamera in die Sonne – farbige Lichtstreifen rasen vorbei. Antippen überspringt.
 */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val context = LocalContext.current
    val impact = remember { Animatable(0f) }   // Schriftzug schlägt ein
    val glow = remember { Animatable(0f) }
    val zoom = remember { Animatable(0f) }     // Flug in die Sonne
    val fade = remember { Animatable(1f) }
    var finished by remember { mutableStateOf(false) }
    val finish = { if (!finished) { finished = true; onDone() } }

    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            player?.let { p ->
                runCatching { if (p.isPlaying) p.stop() }
                runCatching { p.release() }
            }
            player = null
        }
    }

    LaunchedEffect(Unit) {
        if (Settings(context).startSound) {
            player = runCatching {
                MediaPlayer.create(context, R.raw.sunflix_cinema)?.apply {
                    setVolume(0.8f, 0.8f)
                    setOnCompletionListener { runCatching { it.release() }; if (player === it) player = null }
                    start()
                }
            }.getOrNull()
        }
        delay(330)
        launch { impact.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
        delay(150)
        glow.animateTo(1f, tween(600))
        delay(450)
        zoom.animateTo(1f, tween(1250, easing = androidx.compose.animation.core.FastOutLinearInEasing))
        fade.animateTo(0f, tween(380))
        finish()
    }

    val sun = SunYellow
    val streakColors = remember { listOf(sun, Color(0xFFFF8A00), Color(0xFFE63946), Color(0xFFFFE066), Color.White, Color(0xFFFFB627)) }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(Color.Black).clickable { finish() },
        contentAlignment = Alignment.Center
    ) {
        // Lichtstreifen beim Flug in die Sonne
        Canvas(Modifier.fillMaxSize()) {
            val z = zoom.value
            val c = center
            // Leuchten in der Mitte
            drawCircle(
                Brush.radialGradient(listOf(sun.copy(alpha = 0.55f * glow.value), Color.Transparent), c, size.minDimension * (0.25f + z * 1.6f)),
                size.minDimension * (0.25f + z * 1.6f), c
            )
            if (z > 0f) {
                val n = 34
                val spacing = size.width / 60f * (1f + z * 9f)
                for (i in 0 until n) {
                    val k = i - n / 2
                    val x = c.x + k * spacing * (1f + kotlin.math.abs(k) * 0.08f * z)
                    val w = spacing * 0.55f
                    val h = size.height * (0.15f + z * 1.4f) * (0.6f + ((i * 37) % 10) / 20f)
                    val col = streakColors[i % streakColors.size]
                    drawRect(
                        Brush.verticalGradient(listOf(Color.Transparent, col.copy(alpha = (0.9f * z).coerceAtMost(0.9f)), Color.Transparent),
                            c.y - h / 2, c.y + h / 2),
                        topLeft = Offset(x - w / 2, c.y - h / 2),
                        size = androidx.compose.ui.geometry.Size(w, h)
                    )
                }
                // Am Ende: alles wird hell
                drawRect(sun.copy(alpha = (z - 0.75f).coerceAtLeast(0f) * 2.4f))
            }
        }
        // Schriftzug: schlägt groß ein, fliegt dann auf die Kamera zu
        Column(
            Modifier.graphicsLayer {
                val s = (1.9f - 0.9f * impact.value) * (1f + zoom.value * zoom.value * 7f)
                scaleX = s; scaleY = s
                alpha = impact.value * (1f - zoom.value).coerceIn(0f, 1f)
            },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("☀", fontSize = 64.sp, color = sun)
            Text(
                "SUNFLIX", fontSize = 58.sp, fontWeight = FontWeight.Black, color = sun, letterSpacing = 6.sp,
                style = androidx.compose.ui.text.TextStyle(
                    shadow = androidx.compose.ui.graphics.Shadow(sun.copy(alpha = 0.9f * glow.value), Offset.Zero, 40f * glow.value)
                )
            )
        }
    }
}
