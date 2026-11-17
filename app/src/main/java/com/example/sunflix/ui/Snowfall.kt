package com.example.sunflix.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.sin
import kotlin.random.Random

private class Flake(var x: Float, var y: Float, val radius: Float, val speed: Float, val drift: Float, val phase: Float)

/** Leiser Schneefall über der Oberfläche (fängt keine Berührungen ab). */
@Composable
fun Snowfall(modifier: Modifier = Modifier, count: Int = 70) {
    val flakes = remember {
        List(count) {
            Flake(
                x = Random.nextFloat(),
                y = Random.nextFloat(),
                radius = 1.5f + Random.nextFloat() * 3f,
                speed = 0.03f + Random.nextFloat() * 0.06f,   // Bildschirmhöhen pro Sekunde
                drift = 0.01f + Random.nextFloat() * 0.02f,
                phase = Random.nextFloat() * 6.28f,
            )
        }
    }
    var frame by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                flakes.forEach { f ->
                    f.y += f.speed * dt
                    if (f.y > 1.05f) {
                        f.y = -0.05f
                        f.x = Random.nextFloat()
                    }
                }
                frame = now
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        val t = frame / 1_000_000_000f
        flakes.forEach { f ->
            val x = (f.x + sin(t * 0.6f + f.phase) * f.drift) * size.width
            drawCircle(
                color = Color.White.copy(alpha = (0.35f + f.radius / 10f).coerceAtMost(1f)),
                radius = f.radius * density,
                center = Offset(x, f.y * size.height)
            )
        }
    }
}
