package com.example.sunflix.ui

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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** Sonnenaufgang beim Start: Strahlen fahren aus, Schriftzug erscheint, dazu ein kurzer Klang. Antippen überspringt. */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val context = LocalContext.current
    val rise = remember { Animatable(0f) }
    val rays = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        val player = if (Settings(context).startSound) runCatching {
            val stream = javax.sound.sampled.AudioSystem.getAudioInputStream(
                java.io.BufferedInputStream(Thread.currentThread().contextClassLoader.getResourceAsStream("sunflix_intro.wav")!!)
            )
            javax.sound.sampled.AudioSystem.getClip().apply { open(stream); start() }
        }.getOrNull() else null
        launch { rise.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
        delay(300)
        rays.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        delay(500)
        fade.animateTo(0f, tween(450))
        onDone()
        if (player != null) runCatching { if (!player.isRunning) player.close() }
    }

    val sun = SunYellow
    Box(
        Modifier.fillMaxSize().alpha(fade.value).background(Night).clickable { onDone() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(170.dp).scale(0.6f + 0.4f * rise.value)) {
                val c = center
                val r = size.minDimension * 0.22f
                // Strahlen
                for (i in 0 until 12) {
                    val a = Math.toRadians(i * 30.0 - 90)
                    val inner = r * 1.35f
                    val outer = inner + r * 0.9f * rays.value
                    drawLine(
                        sun.copy(alpha = rays.value),
                        Offset(c.x + inner * cos(a).toFloat(), c.y + inner * sin(a).toFloat()),
                        Offset(c.x + outer * cos(a).toFloat(), c.y + outer * sin(a).toFloat()),
                        strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round
                    )
                }
                // Leuchten + Sonne
                drawCircle(Brush.radialGradient(listOf(sun.copy(alpha = 0.35f * rise.value), Color.Transparent), c, r * 3f), r * 3f, c)
                drawCircle(sun, r * rise.value.coerceAtLeast(0.05f), c)
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.alpha(rays.value)) { SunflixWordmark() }
        }
    }
}
