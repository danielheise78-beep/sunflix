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

/** Edler geraffter Samtvorhang mit Goldborte, der sich beim Start (oder beim Wechsel auf den Skin) öffnet. */
@Composable
fun CurtainIntro(key: String, modifier: Modifier = Modifier) {
    val open = remember(key) { Animatable(0f) }
    var done by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        delay(350)
        open.animateTo(1f, tween(durationMillis = 2100, easing = FastOutSlowInEasing))
        done = true
    }
    if (done) return

    val velvetDeep = Color(0xFF2B0306)
    val velvetDark = Color(0xFF53070D)
    val velvetMid = Color(0xFF8C1018)
    val velvetLight = Color(0xFFBA1E28)
    val goldLight = Color(0xFFFFE082)
    val goldMid = Color(0xFFD4AF37)
    val goldDark = Color(0xFF7C5E10)

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val v = open.value.coerceIn(0f, 1f)
        val half = w / 2f
        val innerGap = half * v
        val folds = 7

        for (side in intArrayOf(-1, 1)) {
            val outerX = if (side < 0) 0f else w
            val innerX = if (side < 0) half - innerGap else half + innerGap
            val span = kotlin.math.abs(innerX - outerX)
            if (span > 1f) {
                val foldW = span / folds
                for (i in 0 until folds) {
                    val left = if (side < 0) outerX + i * foldW else innerX + i * foldW
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(velvetDeep, velvetMid, velvetLight, velvetDark, velvetDeep),
                            startX = left,
                            endX = left + foldW + 1f,
                        ),
                        topLeft = Offset(left, 0f),
                        size = Size(foldW + 1f, h),
                    )
                }
                drawLine(
                    brush = Brush.verticalGradient(listOf(goldDark, goldLight, goldMid, goldDark)),
                    start = Offset(innerX, 0f),
                    end = Offset(innerX, h),
                    strokeWidth = 3f * density,
                )
            }
        }
        // Goldene Blende oben
        val baseDrop = 14f * density
        drawRect(
            brush = Brush.verticalGradient(listOf(velvetDeep, velvetMid, velvetDark)),
            topLeft = Offset.Zero,
            size = Size(w, baseDrop),
        )
        drawLine(
            brush = Brush.horizontalGradient(listOf(goldDark, goldLight, goldMid, goldLight, goldDark)),
            start = Offset(0f, baseDrop),
            end = Offset(w, baseDrop),
            strokeWidth = 2f * density,
        )
    }
}
