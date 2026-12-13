package com.example.sunflix.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private class Flake(
    val x0: Float,
    val y0: Float,
    val radius: Float,
    val yCycles: Int,
    val swayCycles: Int,
    val drift: Float,
    val phase: Float,
    val color: Color,
)

/** Butterweicher Schneefall über der Oberfläche (ohne Allokationen pro Frame). */
@Composable
fun Snowfall(modifier: Modifier = Modifier, count: Int = 56) {
    val flakes = remember(count) {
        List(count) {
            val radius = 1.5f + Random.nextFloat() * 2.8f
            Flake(
                x0 = Random.nextFloat(),
                y0 = Random.nextFloat(),
                radius = radius,
                yCycles = 2 + Random.nextInt(3),      // 2..4 Durchläufe pro 60s → nahtloser Übergang
                swayCycles = 4 + Random.nextInt(5),   // 4..8 Schwingungen pro 60s
                drift = 0.008f + Random.nextFloat() * 0.016f,
                phase = Random.nextFloat() * (2f * PI.toFloat()),
                color = Color.White.copy(alpha = (0.32f + radius / 10f).coerceAtMost(0.9f)),
            )
        }
    }
    val progress = rememberInfiniteTransition(label = "snow").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 60_000, easing = LinearEasing), RepeatMode.Restart),
        label = "snowProgress",
    )

    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        val w = size.width
        val h = size.height
        val twoPi = 2f * PI.toFloat()
        for (i in flakes.indices) {
            val f = flakes[i]
            val yFrac = ((f.y0 + f.yCycles * p) % 1f) * 1.10f - 0.05f
            val xFrac = f.x0 + sin(p * f.swayCycles * twoPi + f.phase) * f.drift
            drawCircle(
                color = f.color,
                radius = f.radius * density,
                center = Offset(xFrac * w, yFrac * h),
            )
        }
    }
}
