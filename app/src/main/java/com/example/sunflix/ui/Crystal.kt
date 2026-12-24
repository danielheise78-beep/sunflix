package com.example.sunflix.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.LocalSkin
import kotlin.math.cos
import kotlin.math.sin

// ◈ Bausteine des Skins „Kristall“: Milchglas, Liniensymbole, schwebende Reiterleiste, neue Kacheln

/** Ist der Glas-Skin „Kristall“ aktiv? */
val isCrystal: Boolean @Composable get() = LocalSkin.current.crystal

/** Eigene, schlichte Liniensymbole (24er-Raster) – statt Emojis. */
enum class Glyph {
    Home, Search, Compass, Sparkle, Tv, Play, Download, Sliders, Film, Shows, Music, Stack, Camera, Antenna, Folder, Tree,
    Star, Mic, Trophy, Person, Back, Check, PlaySmall,
    Pause, Rewind, Forward, Previous, Next, Subtitles, Audio, Chapters, Speed, Gear, Trash, Down, Up, Ask
}

fun glyphForTab(name: String): Glyph = when (name) {
    "Home" -> Glyph.Home; "Search" -> Glyph.Search; "Discover" -> Glyph.Compass; "Ai" -> Glyph.Sparkle; "Tv" -> Glyph.Antenna
    "YouTube" -> Glyph.Play; "Downloads" -> Glyph.Download; else -> Glyph.Sliders
}

fun glyphForLibrary(lib: EmbyItem): Glyph = when {
    lib.type == "BoxSet" && lib.name == com.example.sunflix.data.Christmas.COLLECTION -> Glyph.Tree
    lib.collectionType == "movies" -> Glyph.Film
    lib.collectionType == "tvshows" -> Glyph.Shows
    lib.collectionType == "music" -> Glyph.Music
    lib.collectionType == "boxsets" -> Glyph.Stack
    lib.collectionType == "homevideos" -> Glyph.Camera
    lib.collectionType == "livetv" -> Glyph.Antenna
    else -> Glyph.Folder
}

/** Knopf-Beschriftung „⬇ Herunterladen“ → Liniensymbol + Text; übrige Emojis entfallen, Zeichen wie „↑“ bleiben. */
internal fun crystalLabel(text: String): Pair<Glyph?, String> {
    val head = text.substringBefore(' ', "")
    val rest = text.substringAfter(' ', "").trim()
    if (head.isEmpty() || rest.isEmpty() || head.any { it.isLetterOrDigit() }) return null to text
    return when (head.replace("\uFE0F", "")) {
        "▶" -> Glyph.PlaySmall to rest
        "⬇" -> Glyph.Download to rest
        "✓" -> Glyph.Check to rest
        "🎬" -> Glyph.Film to rest
        "✨" -> Glyph.Sparkle to rest
        "📑" -> Glyph.Stack to rest
        "📺" -> Glyph.Shows to rest
        "🎙" -> Glyph.Mic to rest
        "🌍" -> Glyph.Compass to rest
        "⭐" -> Glyph.Star to rest
        "🗑" -> Glyph.Trash to rest
        else -> null to if (head.codePointAt(0) >= 0x1F000 || head.first() in "❓❌✨⚙⏭⏮") rest else text
    }
}

@Composable
fun GlyphIcon(glyph: Glyph, tint: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawGlyph(glyph, tint) }
}

private fun DrawScope.drawGlyph(g: Glyph, c: Color) {
    val u = size.minDimension / 24f
    val line = Stroke(1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun l(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(c, p(x1, y1), p(x2, y2), 1.8f * u, StrokeCap.Round)
    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        drawRoundRect(c, p(x, y), Size(w * u, h * u), CornerRadius(r * u), line)
    fun circle(x: Float, y: Float, r: Float, fill: Boolean = false) = drawCircle(c, r * u, p(x, y), style = if (fill) Fill else line)
    fun shape(vararg xy: Float, close: Boolean = true, fill: Boolean = false) {
        val path = Path()
        for (i in xy.indices step 2) if (i == 0) path.moveTo(xy[0] * u, xy[1] * u) else path.lineTo(xy[i] * u, xy[i + 1] * u)
        if (close) path.close()
        if (fill) drawPath(path, c, style = Fill)
        drawPath(path, c, style = line)
    }
    when (g) {
        Glyph.Home -> { shape(3.5f, 11.5f, 12f, 4f, 20.5f, 11.5f, close = false); shape(5.8f, 10f, 5.8f, 19.5f, 18.2f, 19.5f, 18.2f, 10f, close = false); shape(10f, 19f, 10f, 14.5f, 14f, 14.5f, 14f, 19f, close = false) }
        Glyph.Search -> { circle(10.8f, 10.8f, 6.3f); l(15.6f, 15.6f, 20f, 20f) }
        Glyph.Compass -> { circle(12f, 12f, 8.5f); shape(15.6f, 8.4f, 13.4f, 13.4f, 8.4f, 15.6f, 10.6f, 10.6f) }
        Glyph.Sparkle -> {
            val path = Path().apply {
                moveTo(10.5f * u, 4f * u); quadraticTo(11.3f * u, 11.7f * u, 18f * u, 12.5f * u); quadraticTo(11.3f * u, 13.3f * u, 10.5f * u, 21f * u)
                quadraticTo(9.7f * u, 13.3f * u, 3f * u, 12.5f * u); quadraticTo(9.7f * u, 11.7f * u, 10.5f * u, 4f * u); close()
            }
            drawPath(path, c, style = line); l(18.5f, 3.5f, 18.5f, 7.5f); l(16.5f, 5.5f, 20.5f, 5.5f)
        }
        Glyph.Tv, Glyph.Shows -> { rect(3f, 5f, 18f, 12f, 2.6f); l(8.5f, 20f, 15.5f, 20f) }
        Glyph.Play -> { rect(3f, 5.5f, 18f, 13f, 4f); shape(10.4f, 9.4f, 14.6f, 12f, 10.4f, 14.6f, fill = true) }
        Glyph.Download -> { l(12f, 4f, 12f, 14.5f); shape(7.8f, 10.6f, 12f, 14.8f, 16.2f, 10.6f, close = false); shape(4.5f, 16f, 4.5f, 19.5f, 19.5f, 19.5f, 19.5f, 16f, close = false) }
        Glyph.Sliders -> { l(4f, 8f, 11.5f, 8f); circle(14f, 8f, 2.4f); l(16.6f, 8f, 20f, 8f); l(4f, 16f, 7.4f, 16f); circle(10f, 16f, 2.4f); l(12.6f, 16f, 20f, 16f) }
        Glyph.Film -> { rect(3.5f, 5f, 17f, 14f, 2.6f); l(8f, 5f, 8f, 19f); l(16f, 5f, 16f, 19f); l(3.5f, 12f, 8f, 12f); l(16f, 12f, 20.5f, 12f) }
        Glyph.Music -> { circle(7.4f, 17.4f, 2.6f); circle(16.8f, 15.6f, 2.6f); shape(10f, 17.2f, 10f, 6.4f, 19.4f, 4.4f, 19.4f, 15.4f, close = false) }
        Glyph.Stack -> { rect(4f, 9f, 16f, 11f, 2.6f); l(6.5f, 6.2f, 17.5f, 6.2f); l(9f, 3.6f, 15f, 3.6f) }
        Glyph.Camera -> { rect(3f, 7f, 12.5f, 10.5f, 2.6f); shape(15.8f, 11f, 20.8f, 8.2f, 20.8f, 16.2f, 15.8f, 13.4f) }
        Glyph.Antenna -> {
            circle(12f, 12f, 1.7f, fill = true)
            for (r in listOf(4.8f, 8.6f)) for (start in listOf(-45f, 135f))
                drawArc(c, start, 90f, false, p(12f - r, 12f - r), Size(2 * r * u, 2 * r * u), style = line)
        }
        Glyph.Folder -> shape(3.5f, 18.5f, 3.5f, 6f, 9.5f, 6f, 11.5f, 8.4f, 20.5f, 8.4f, 20.5f, 18.5f)
        Glyph.Tree -> { shape(12f, 3.5f, 17f, 10f, 14.6f, 10f, 19f, 17f, 5f, 17f, 9.4f, 10f, 7f, 10f); l(12f, 17f, 12f, 20.8f) }
        Glyph.Star -> {
            val pts = FloatArray(20) { i ->
                val k = i / 2; val r = if (k % 2 == 0) 8.8f else 4f; val a = Math.PI * (k / 5.0) - Math.PI / 2
                if (i % 2 == 0) 12f + r * cos(a).toFloat() else 12.6f + r * sin(a).toFloat()
            }
            shape(*pts)
        }
        Glyph.Mic -> { rect(9f, 3.5f, 6f, 10.5f, 3f); drawArc(c, 0f, 180f, false, p(5.8f, 5f), Size(12.4f * u, 12.4f * u), style = line); l(12f, 17.4f, 12f, 20.5f) }
        Glyph.Trophy -> {
            shape(7.5f, 4.5f, 16.5f, 4.5f, 16f, 10.5f, 12f, 14f, 8f, 10.5f); l(12f, 14f, 12f, 18f); l(8.5f, 19.5f, 15.5f, 19.5f)
            shape(7.6f, 6f, 4.2f, 6f, 5f, 9.6f, 8f, 10.4f, close = false); shape(16.4f, 6f, 19.8f, 6f, 19f, 9.6f, 16f, 10.4f, close = false)
        }
        Glyph.Person -> { circle(12f, 8.2f, 3.9f); drawArc(c, 180f, 180f, false, p(4.8f, 14f), Size(14.4f * u, 13f * u), style = line) }
        Glyph.Back -> shape(14.8f, 5f, 8f, 12f, 14.8f, 19f, close = false)
        Glyph.Check -> shape(5.5f, 12.6f, 10f, 17f, 18.5f, 7.4f, close = false)
        Glyph.PlaySmall -> shape(8f, 5.5f, 18f, 12f, 8f, 18.5f, fill = true)
        Glyph.Pause -> { drawRoundRect(c, p(6.6f, 5f), Size(3.8f * u, 14f * u), CornerRadius(1.2f * u)); drawRoundRect(c, p(13.6f, 5f), Size(3.8f * u, 14f * u), CornerRadius(1.2f * u)) }
        // Kreis mit Pfeil; die Sekundenzahl schreibt der Knopf in die Mitte
        Glyph.Rewind -> { val s = Stroke(1.5f * u, cap = StrokeCap.Round); drawArc(c, -90f, -300f, false, p(3.5f, 4.5f), Size(17f * u, 17f * u), style = s); shape(12f, 1.8f, 8.4f, 4.5f, 12f, 7.2f, fill = true) }
        Glyph.Forward -> { val s = Stroke(1.5f * u, cap = StrokeCap.Round); drawArc(c, -90f, 300f, false, p(3.5f, 4.5f), Size(17f * u, 17f * u), style = s); shape(12f, 1.8f, 15.6f, 4.5f, 12f, 7.2f, fill = true) }
        Glyph.Previous -> { shape(18f, 6f, 9.5f, 12f, 18f, 18f, fill = true); l(6.4f, 6f, 6.4f, 18f) }
        Glyph.Next -> { shape(6f, 6f, 14.5f, 12f, 6f, 18f, fill = true); l(17.6f, 6f, 17.6f, 18f) }
        Glyph.Subtitles -> { rect(3f, 5f, 18f, 14f, 3f); l(6.8f, 11.4f, 10f, 11.4f); l(13f, 11.4f, 17.2f, 11.4f); l(6.8f, 15f, 12.6f, 15f); l(15.6f, 15f, 17.2f, 15f) }
        Glyph.Audio -> { shape(4f, 9.6f, 7.4f, 9.6f, 11.8f, 5.8f, 11.8f, 18.2f, 7.4f, 14.4f, 4f, 14.4f); drawArc(c, -45f, 90f, false, p(9.6f, 8f), Size(8f * u, 8f * u), style = line); drawArc(c, -45f, 90f, false, p(8.2f, 4.6f), Size(14.8f * u, 14.8f * u), style = line) }
        Glyph.Chapters -> for (y in listOf(6.5f, 12f, 17.5f)) { circle(5f, y, 0.9f, fill = true); l(9.2f, y, 19.6f, y) }
        Glyph.Speed -> { drawArc(c, 150f, 240f, false, p(3.6f, 4.6f), Size(16.8f * u, 16.8f * u), style = line); l(12f, 13f, 15.8f, 9.2f); circle(12f, 13f, 1.2f, fill = true) }
        Glyph.Gear -> {
            circle(12f, 12f, 3f); circle(12f, 12f, 6.6f)
            for (k in 0 until 8) { val a = Math.PI * k / 4; val x = cos(a).toFloat(); val y = sin(a).toFloat(); l(12f + 6.8f * x, 12f + 6.8f * y, 12f + 9f * x, 12f + 9f * y) }
        }
        Glyph.Trash -> { l(4.5f, 7f, 19.5f, 7f); shape(9f, 7f, 9.6f, 4.4f, 14.4f, 4.4f, 15f, 7f, close = false); shape(6.4f, 7f, 7.3f, 19.6f, 16.7f, 19.6f, 17.6f, 7f, close = false); l(10.2f, 10.6f, 10.4f, 16f); l(13.8f, 10.6f, 13.6f, 16f) }
        // Sprechblase mit Fragezeichen
        Glyph.Ask -> {
            rect(3.5f, 4f, 17f, 13f, 4.5f); shape(8f, 17f, 8f, 20.8f, 12f, 17f, close = false)
            drawArc(c, 180f, 225f, false, p(9.9f, 6.6f), Size(4.2f * u, 4.2f * u), style = line); l(12f, 10.8f, 12f, 11.8f); circle(12f, 14.2f, 0.85f, fill = true)
        }
        Glyph.Down -> shape(6f, 9.5f, 12f, 15.5f, 18f, 9.5f, close = false)
        Glyph.Up -> shape(6f, 14.5f, 12f, 8.5f, 18f, 14.5f, close = false)
    }
}

/** Milchglas-Fläche mit heller Kante oben. */
fun Modifier.crystalGlass(shape: Shape, strong: Boolean = false): Modifier = this
    .clip(shape)
    .background(if (strong) Color(0xFC1C1C20) else Color(0xB826262B))
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.03f))))
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.07f))), shape)

/** Ein Reiter der schwebenden Leiste. */
class CrystalTab(val glyph: Glyph, val label: String, val selected: Boolean, val onClick: () -> Unit)

/**
 * Schwebende Reiterleiste fürs Handy. Bei mehr als fünf Reitern zeigt nur der aktive seinen Namen,
 * damit nichts abgeschnitten wird.
 */
@Composable
fun CrystalTabBar(tabs: List<CrystalTab>, modifier: Modifier = Modifier) {
    val allLabels = tabs.size <= 5
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            .height(60.dp).crystalGlass(CircleShape).padding(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { t ->
            val pill by androidx.compose.animation.animateColorAsState(Color.White.copy(alpha = if (t.selected) 0.17f else 0f), label = "tab")
            val tint = if (t.selected) Color.White else Color.White.copy(alpha = 0.62f)
            Column(
                Modifier.weight(if (t.selected && !allLabels) 2.1f else 1f).fillMaxHeight()
                    .clip(CircleShape).background(pill).tvFocus(CircleShape)
                    .clickable(onClick = t.onClick)
                    .semantics { contentDescription = t.label },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                GlyphIcon(t.glyph, tint, 22.dp)
                if (allLabels || t.selected) {
                    Spacer(Modifier.height(2.dp))
                    Text(t.label, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        color = tint, fontWeight = if (t.selected) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

/** Eintrag der schwebenden Seitenleiste: Fokus = weiße Kapsel mit schwarzer Schrift, aktiv = helles Glas. */
@Composable
fun CrystalRailEntry(glyph: Glyph, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) Color(0xFF0B0B0D) else Color.White.copy(alpha = if (selected) 1f else 0.78f)
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.clip(shape)
            .background(if (focused) Color.White else if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(glyph, fg, 21.dp)
        Spacer(Modifier.width(13.dp))
        Text(label, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium)
    }
}

/** Runder Glas-Knopf mit Symbol. */
@Composable
fun GlassIconButton(glyph: Glyph, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.size(size).onFocusChanged { focused = it.isFocused }
            .graphicsLayer { val s = if (focused) 1.1f else 1f; scaleX = s; scaleY = s }
            .crystalGlass(CircleShape).background(if (focused) Color.White else Color.Transparent)
            .clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) { GlyphIcon(glyph, if (focused) Color.Black else Color.White, size * 0.52f) }
}

/** Kachel-Auflagen: Bibliotheksname im Bild, „Weiterschauen“-Leiste mit Restzeit, Häkchen, Lichtkante bei Fokus. */
@Composable
fun BoxScope.CrystalTileOverlay(item: EmbyItem, focused: Boolean) {
    val library = item.type == "CollectionFolder" || item.type == "UserView"
    val total = item.runTimeTicks?.div(10_000) ?: 0L
    val resume = item.resumeMs > 0 && total > 0
    if (library || resume) Box(
        Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f)))
    )
    if (library) Row(
        Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(glyphForLibrary(item), Color.White, 20.dp)
        Spacer(Modifier.width(8.dp))
        Text(item.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (resume) Row(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(Glyph.PlaySmall, Color.White, 11.dp)
        Spacer(Modifier.width(7.dp))
        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.32f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((item.resumeMs.toFloat() / total).coerceIn(0.03f, 1f)).clip(CircleShape).background(Color.White))
        }
        val left = ((total - item.resumeMs) / 60_000L).coerceAtLeast(1)
        Text("$left Min.", Modifier.padding(start = 7.dp), color = Color.White, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    if (item.played) Box(
        Modifier.align(Alignment.TopEnd).padding(7.dp).size(20.dp).crystalGlass(CircleShape), contentAlignment = Alignment.Center
    ) { GlyphIcon(Glyph.Check, Color.White, 12.dp) }
    if (focused) Box(
        Modifier.matchParentSize().background(
            Brush.linearGradient(0f to Color.White.copy(alpha = 0.30f), 0.42f to Color.White.copy(alpha = 0.05f), 0.6f to Color.Transparent)
        )
    )
}
