package com.example.sunflix.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.example.sunflix.ui.theme.Effect
import com.example.sunflix.ui.theme.Skin
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

/**
 * Einhorn-Disco: Die Farben wandern langsam durch den Regenbogen.
 * Aktualisierung nur alle 400 ms und gecacht, damit die MaterialTheme-Farbwechsel flüssig bleiben.
 */
@Composable
fun rememberAnimatedSkin(skin: Skin): Skin {
    if (skin.effect != Effect.Party) return skin
    var hue by remember { mutableFloatStateOf(300f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(400)
            hue = (hue + 4f) % 360f
        }
    }
    return remember(skin, hue) {
        fun hsv(h: Float, s: Float, v: Float) = Color.hsv(((h % 360f) + 360f) % 360f, s, v)
        skin.copy(
            primary = hsv(hue, 0.70f, 1f),
            highlight = hsv(hue + 140f, 0.55f, 1f),
            secondary = hsv(hue + 240f, 0.65f, 1f),
            background = hsv(hue + 20f, 0.65f, 0.13f),
            surface = hsv(hue + 20f, 0.60f, 0.22f),
            surfaceHigh = hsv(hue + 20f, 0.55f, 0.30f),
        )
    }
}

private class Floater(
    var x: Float, var y: Float,
    val speed: Float, val wobble: Float, val phase: Float,
    val spin: Float, val sizeIdx: Int, var emojiIdx: Int,
)

private val PARTY_EMOJIS = listOf("🦄", "🌈", "✨", "🍕", "🪩", "👾", "🐙", "🍩", "🚀", "🎉", "🦖", "🌮", "🛸", "🐸")
private val FLOATER_SIZES = listOf(18f, 22f, 26f, 32f)

/** Emojis schweben langsam nach oben, wackeln und drehen sich (Text-Layouts vorab gemessen). */
@Composable
fun PartyFloaters(modifier: Modifier = Modifier, count: Int = 14) {
    val measurer = rememberTextMeasurer(cacheSize = PARTY_EMOJIS.size * FLOATER_SIZES.size)
    val density = LocalDensity.current
    val cachedLayouts = remember(measurer, density.density, density.fontScale) {
        val color = Color.White.copy(alpha = 0.55f)
        FLOATER_SIZES.map { sz ->
            val style = TextStyle(fontSize = sz.sp, color = color)
            PARTY_EMOJIS.map { emoji -> measurer.measure(emoji, style) }
        }
    }
    val floaters = remember {
        List(count) {
            Floater(
                x = Random.nextFloat(),
                y = Random.nextFloat() * 1.2f,
                speed = 0.025f + Random.nextFloat() * 0.04f,
                wobble = 0.02f + Random.nextFloat() * 0.04f,
                phase = Random.nextFloat() * 6.28f,
                spin = -40f + Random.nextFloat() * 80f,
                sizeIdx = Random.nextInt(FLOATER_SIZES.size),
                emojiIdx = Random.nextInt(PARTY_EMOJIS.size),
            )
        }
    }
    var frame by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                floaters.forEach { f ->
                    f.y -= f.speed * dt
                    if (f.y < -0.1f) {
                        f.y = 1.1f
                        f.x = Random.nextFloat()
                        f.emojiIdx = Random.nextInt(PARTY_EMOJIS.size)
                    }
                }
                frame = now
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        val t = frame / 1_000_000_000f
        floaters.forEach { f ->
            val x = (f.x + sin(t * 0.8f + f.phase) * f.wobble) * size.width
            val y = f.y * size.height
            val layout = cachedLayouts[f.sizeIdx][f.emojiIdx]
            rotate(degrees = t * f.spin, pivot = Offset(x, y)) {
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(x, y),
                )
            }
        }
    }
}
