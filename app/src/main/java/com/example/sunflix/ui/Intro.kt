package com.example.sunflix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Farbe des ersten Bildes – gleich wie der Fensterhintergrund, damit beim Start nichts aufblitzt. */
val IntroBackground = Color(0xFF08080C)

/** Zeitplan der Start-Animation in Millisekunden. */
internal object IntroTiming {
    const val MOTION = 1250f        // Sonne geht auf, Schriftzug erscheint
    const val EXIT = 420f
    const val MIN_HOLD = 260f       // Standbild, während dahinter die App aufgebaut wird
    const val MAX_HOLD = 1900f
    const val CALM_FRAMES = 6       // so viele flüssige Bilder hintereinander → die App ist fertig aufgebaut
    private const val SMOOTH_MS = 24f

    /** Ein einzelner Hänger darf die Bewegung nicht springen lassen. */
    fun step(deltaMs: Float) = deltaMs.coerceIn(0f, 34f)
    fun calm(count: Int, deltaMs: Float) = if (deltaMs <= SMOOTH_MS) count + 1 else 0
    fun ready(heldMs: Float, calm: Int) = heldMs >= MAX_HOLD || (heldMs >= MIN_HOLD && calm >= CALM_FRAMES)
}

/**
 * Sonnenaufgang beim Start. Die App dahinter wird erst aufgebaut, wenn die Bewegung fertig ist – vorher haben sich
 * beide die Zeit geteilt, und die Animation hat gestottert. Während des Aufbaus steht das Bild still, danach wird übergeblendet.
 * Antippen oder jede Taste überspringt.
 */
@Composable
fun WithIntro(enabled: Boolean, onSound: () -> Unit, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(enabled) }
    var mounted by remember { mutableStateOf(!enabled) }
    var skip by remember { mutableStateOf(false) }
    // Nur in der Zeichenphase gelesen: kein Neuaufbau der Oberfläche pro Bild
    val motion = remember { mutableFloatStateOf(0f) }
    val exit = remember { mutableFloatStateOf(0f) }
    val focus = remember { FocusRequester() }

    if (enabled) LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        // Erste Bilder abwarten: Schrift und Farbverläufe sind dann vorbereitet
        var last = 0L
        repeat(3) { last = withFrameNanos { it } }
        onSound()
        var t = 0f
        while (t < IntroTiming.MOTION && !skip) withFrameNanos { now ->
            t += IntroTiming.step((now - last) / 1e6f); last = now
            motion.floatValue = (t / IntroTiming.MOTION).coerceAtMost(1f)
        }
        motion.floatValue = 1f
        mounted = true
        var held = 0f
        var calm = 0
        while (!IntroTiming.ready(held, calm)) withFrameNanos { now ->
            val d = (now - last) / 1e6f; last = now
            held += d
            calm = IntroTiming.calm(calm, d)
        }
        t = 0f
        while (t < IntroTiming.EXIT) withFrameNanos { now ->
            t += IntroTiming.step((now - last) / 1e6f); last = now
            exit.floatValue = (t / IntroTiming.EXIT).coerceAtMost(1f)
        }
        visible = false
    }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent { if (visible) { skip = true; true } else false }) {
        if (mounted) content()
        if (visible) IntroPicture(
            { motion.floatValue }, { exit.floatValue },
            Modifier.focusRequester(focus).focusable().clickable(remember { MutableInteractionSource() }, null) { skip = true }
        )
    }
}

private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
private fun out(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x) * (1f - x)          // schnell los, weich ankommen
private fun inOut(x: Float) = x * x * (3f - 2f * x)

/** Ein Bild der Animation: Horizont, aufgehende Sonne, Schriftzug mit Lichtstreif. Alles Teure wird nur einmal vorbereitet. */
@Composable
internal fun IntroPicture(motion: () -> Float, exit: () -> Float, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer(4)
    Box(
        modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - inOut(exit()) }
            .drawWithCache {
                val unit = (size.minDimension / 1.dp.toPx()).coerceIn(320f, 900f)      // Größe passt sich Handy und Fernseher an
                val word = measurer.measure(
                    "SUNFLIX",
                    TextStyle(fontSize = (unit * 0.105f).sp / fontScale, fontWeight = FontWeight.SemiBold, letterSpacing = (unit * 0.034f).sp / fontScale)
                )
                // Der Buchstabenabstand hängt auch hinter dem X – für die Mitte abziehen
                val trail = (unit * 0.034f).dp.toPx()
                val wordW = word.size.width - trail
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = wordW * 0.17f
                val horizon = c.y + r * 0.15f
                val halfLine = wordW * 0.72f
                val glowR = wordW * 1.15f
                val sky = Brush.radialGradient(
                    0f to Color(0xFFFFB347).copy(alpha = 0.42f), 0.22f to Color(0xFFFF7A2E).copy(alpha = 0.20f),
                    0.55f to Color(0xFFB0305C).copy(alpha = 0.07f), 1f to Color.Transparent,
                    center = Offset.Zero, radius = glowR
                )
                val halo = Brush.radialGradient(
                    0f to Color(0xFFFFD27A).copy(alpha = 0.55f), 0.45f to Color(0xFFFF9A3C).copy(alpha = 0.18f), 1f to Color.Transparent,
                    center = Offset.Zero, radius = r * 2.3f
                )
                val sun = Brush.verticalGradient(
                    0f to Color(0xFFFFF6D6), 0.45f to Color(0xFFFFD25E), 1f to Color(0xFFFF8A2B), startY = -r, endY = r
                )
                val line = Brush.horizontalGradient(
                    0f to Color.Transparent, 0.5f to Color(0xFFFFE9B8), 1f to Color.Transparent, startX = -halfLine, endX = halfLine
                )
                val sweepW = wordW * 0.34f
                val sweep = listOf(Color.Transparent, Color(0xFFFFC75A), Color.Transparent)
                val wordTop = horizon + r * 0.42f
                val wordX = c.x - wordW / 2f
                val lineH = 1.5.dp.toPx()
                val white = Color(0xFFF7F4EE)

                onDrawBehind {
                    val t = motion()
                    val e = exit()
                    drawRect(IntroBackground)
                    val dawn = inOut(part(t, 0.05f, 0.75f))
                    val rise = out(part(t, 0.14f, 0.86f))
                    val open = out(part(t, 0f, 0.42f))
                    val text = out(part(t, 0.34f, 0.86f))
                    scale(1f + 0.05f * inOut(e), c) {
                        // Morgenrot
                        translate(c.x, horizon) { drawRect(sky, Offset(-glowR, -glowR), Size(glowR * 2, glowR * 2), alpha = dawn) }
                        // Sonne steigt hinter dem Horizont auf
                        clipRect(bottom = horizon) {
                            translate(c.x, horizon + r * (1.25f - 1.1f * rise)) {
                                drawCircle(halo, r * 2.3f, Offset.Zero, alpha = dawn)
                                drawCircle(sun, r, Offset.Zero, alpha = part(t, 0.12f, 0.24f))
                            }
                        }
                        // Horizont
                        translate(c.x, horizon) {
                            scale(open.coerceAtLeast(0.001f), 1f, Offset.Zero) {
                                drawRect(line, Offset(-halfLine, -lineH / 2), Size(halfLine * 2, lineH), alpha = part(t, 0f, 0.12f))
                            }
                        }
                        // Schriftzug taucht unter dem Horizont auf
                        if (text > 0f) clipRect(top = horizon + lineH) {
                            drawText(word, white, Offset(wordX, wordTop - r * 0.5f * (1f - text)), alpha = text)
                        }
                    }
                    // Ein Lichtstreif läuft einmal über die Buchstaben
                    val s = part(t, 0.58f, 1f)
                    if (s > 0f && s < 1f && e == 0f) {
                        val x = -sweepW + (wordW + 2 * sweepW) * inOut(s)
                        drawText(word, Brush.horizontalGradient(sweep, x - sweepW, x + sweepW), Offset(wordX, wordTop - r * 0.5f * (1f - text)))
                    }
                }
            }
    )
}
