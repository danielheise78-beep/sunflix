package com.example.sunflix.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.sunflix.ui.theme.Effect
import com.example.sunflix.ui.theme.Skin
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Zeigt den animierten Effekt des aktiven Skins. */
@Composable
fun SkinEffect(skin: Skin) {
    when (skin.effect) {
        Effect.Snow -> Snowfall()
        Effect.Fireworks -> Fireworks()
        Effect.Curtain -> CurtainIntro(skin.id)
        Effect.Party -> PartyFloaters()
        Effect.None -> Unit
    }
}

// ---------------- Silvester: Feuerwerk ----------------

private class Spark(
    var x: Float, var y: Float,
    val vx: Float, var vy: Float,
    var life: Float, val color: Color,
)

private val FIREWORK_COLORS = listOf(
    Color(0xFFFFD54F), Color(0xFFFF4FA3), Color(0xFF4FC3F7),
    Color(0xFF81C784), Color(0xFFFFFFFF), Color(0xFFFF8A65),
)

/** Ab und zu eine Rakete, die oben am Himmel zerplatzt – dezent, damit es nicht stört. */
@Composable
fun Fireworks(modifier: Modifier = Modifier) {
    val sparks = remember { mutableListOf<Spark>() }
    var frame by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        var last = 0L
        var nextBurst = 0f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                nextBurst -= dt
                if (nextBurst <= 0f) {
                    // Neue Explosion im oberen Drittel
                    val cx = 0.15f + Random.nextFloat() * 0.7f
                    val cy = 0.08f + Random.nextFloat() * 0.25f
                    val color = FIREWORK_COLORS.random()
                    val count = 36
                    repeat(count) { i ->
                        val angle = (i.toFloat() / count) * 6.283f
                        val speed = 0.12f + Random.nextFloat() * 0.08f
                        sparks += Spark(cx, cy, cos(angle) * speed, sin(angle) * speed, 1f, color)
                    }
                    nextBurst = 1.8f + Random.nextFloat() * 2.5f
                }
                val iter = sparks.iterator()
                while (iter.hasNext()) {
                    val s = iter.next()
                    s.x += s.vx * dt
                    s.y += s.vy * dt
                    s.vy += 0.12f * dt            // Schwerkraft
                    s.life -= dt * 0.7f
                    if (s.life <= 0f) iter.remove()
                }
                frame = now
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        if (frame < 0) return@Canvas   // liest frame → Neuzeichnen bei jedem Bild
        sparks.forEach { s ->
            drawCircle(
                color = s.color.copy(alpha = (s.life * 0.8f).coerceIn(0f, 1f)),
                radius = 2.2f * density,
                center = Offset(s.x * size.width, s.y * size.height),
            )
        }
    }
}

// ---------------- Kino: Vorhang öffnet sich ----------------

/** Roter Samtvorhang, der sich beim Start (oder beim Wechsel auf den Skin) öffnet. */
@Composable
fun CurtainIntro(key: String, modifier: Modifier = Modifier) {
    val open = remember(key) { Animatable(0f) }
    var done by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        delay(350)
        open.animateTo(1f, tween(durationMillis = 1600, easing = FastOutSlowInEasing))
        done = true
    }
    if (done) return

    val velvetDark = Color(0xFF5A0A10)
    val velvetLight = Color(0xFFB71C1C)
    val gold = Color(0xFFFFC94D)

    Canvas(modifier.fillMaxSize()) {
        val half = size.width / 2f
        val offset = half * open.value
        val folds = 6
        // linke und rechte Hälfte
        listOf(-1f, 1f).forEach { side ->
            val left = if (side < 0) -offset else half + offset
            for (i in 0 until folds) {
                val foldW = half / folds
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(velvetDark, velvetLight, velvetDark),
                        startX = left + i * foldW,
                        endX = left + (i + 1) * foldW,
                    ),
                    topLeft = Offset(left + i * foldW, 0f),
                    size = Size(foldW + 1f, size.height),
                )
            }
        }
        // Goldene Borte oben
        drawRect(
            brush = Brush.verticalGradient(listOf(gold, Color(0xFF8D6E00))),
            topLeft = Offset.Zero,
            size = Size(size.width, 10f * density),
        )
    }
}
