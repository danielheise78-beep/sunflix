package com.example.sunflix.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.FilmPlace
import com.example.sunflix.data.FilmPlaces
import com.example.sunflix.data.Settings
import com.example.sunflix.data.WorldMapData
import kotlinx.coroutines.CancellationException

private val STORY = Color(0xFFFFC83D)
private val FILMING = Color(0xFF5CC8FF)
private val SEA = Color(0xFF0C1622)
private val LAND = Color(0xFF2B3A4B)
private val BORDER = Color(0xFF50647A)

/** Fertige Zeichenpfade der Länder – einmal je App-Start berechnet. */
private object MapPaths {
    val all by lazy {
        WorldMapData.countries.map { c ->
            c to Path().apply {
                fillType = PathFillType.EvenOdd
                c.rings.forEach { r ->
                    moveTo(r[0], r[1])
                    for (i in 2 until r.size step 2) lineTo(r[i], r[i + 1])
                    close()
                }
            }
        }
    }
}

/**
 * 🌍 Karte mit Schauplätzen und Drehorten, daneben die Liste. [selected] ist der hervorgehobene Ort,
 * bei [zoomed] zeigt die Karte seine Umgebung.
 */
@Composable
fun FilmMapContent(
    client: EmbyClient,
    itemId: String,
    selected: Int,
    zoomed: Boolean,
    onSelect: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    onLoaded: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** false = die Auswahl kommt aus [PlayerSheet] statt aus dem Compose-Fokus */
    focusable: Boolean = true,
) {
    val context = LocalContext.current
    val loaded by rememberUpdatedState(onLoaded)
    val state by produceState<Load<List<FilmPlace>>>(Load.Loading, itemId) {
        value = try { Load.Ok(FilmPlaces(context, client, AiClient.from(Settings(context))).load(itemId)) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { Load.Err(e.message ?: "Fehler") }
        loaded(value.valueOrNull?.size ?: 0)
    }
    val places = state.valueOrNull.orEmpty()
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 560.dp
        val listWidth = if (maxWidth > 800.dp) 290.dp else 230.dp
        val map = @Composable { m: Modifier ->
            Box(m.clip(RoundedCornerShape(14.dp)).background(SEA), contentAlignment = Alignment.Center) {
                PlaceMap(places, selected, zoomed, onOpen, Modifier.fillMaxSize())
                when (val s = state) {
                    is Load.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = STORY, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp)); Text("Suche die Orte …", color = Color.White)
                    }
                    is Load.Err -> MapNote(s.message)
                    is Load.Ok -> when {
                        places.isEmpty() -> MapNote("Zu diesem Titel sind keine Orte bekannt.")
                        places.none { it.onMap } -> MapNote("Diese Orte gibt es auf keiner echten Karte.")
                    }
                }
            }
        }
        val list = @Composable { m: Modifier ->
            Column(m.verticalScroll(rememberScrollState())) {
                PlaceList(places, false, "Spielt hier", STORY, selected, focusable, onSelect, onOpen)
                PlaceList(places, true, "Gedreht hier", FILMING, selected, focusable, onSelect, onOpen)
                if (places.isNotEmpty()) Text(
                    (if (places.any { it.fromAi }) "* laut KI, ohne Gewähr\n" else "") + (if (places.any { !it.fromAi }) "Orte: Wikidata · " else "") + "Karte: Natural Earth",
                    Modifier.padding(8.dp), color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, lineHeight = 15.sp
                )
            }
        }
        if (wide) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp)) {
            map(Modifier.weight(1f).fillMaxHeight())
            if (places.isNotEmpty()) list(Modifier.width(listWidth).fillMaxHeight())
        } else Column(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp)) {
            map(Modifier.fillMaxWidth().weight(1f))
            if (places.isNotEmpty()) list(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
private fun MapNote(text: String) = Text(
    text, Modifier.padding(24.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
    color = Color.White, textAlign = TextAlign.Center, fontSize = 15.sp
)

@Composable
private fun PlaceList(
    places: List<FilmPlace>, filming: Boolean, title: String, color: Color, selected: Int, focusable: Boolean, onSelect: (Int) -> Unit, onOpen: (Int) -> Unit,
) {
    if (places.none { it.filming == filming }) return
    Text(title, Modifier.padding(start = 8.dp, top = if (filming) 10.dp else 0.dp, bottom = 4.dp), color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    places.forEachIndexed { i, p ->
        if (p.filming != filming) return@forEachIndexed
        val on = i == selected
        val view = remember { BringIntoViewRequester() }
        LaunchedEffect(on) { if (on && !focusable) view.bringIntoView() }
        Row(
            Modifier.fillMaxWidth().bringIntoViewRequester(view)
                .then(if (focusable) Modifier.onFocusChanged { if (it.isFocused) onSelect(i) }.tvFocus(RoundedCornerShape(10.dp), grow = 1f) else Modifier)
                .clip(RoundedCornerShape(10.dp)).background(if (on) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                .clickable { onOpen(i) }.padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Box(Modifier.padding(top = 1.dp).size(20.dp).clip(CircleShape).background(if (p.onMap) color else Color.White.copy(alpha = 0.3f)), Alignment.Center) {
                Text("${i + 1}", color = Color.Black, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(9.dp))
            Column {
                Text(p.name + if (p.fromAi) " *" else "", color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                val land = if (!p.onMap) "erfundener oder unbekannter Ort" else p.country?.takeIf { it != p.name }
                land?.let { Text(it, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, lineHeight = 15.sp) }
                p.note?.let { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 17.sp) }
            }
        }
    }
}

@Composable
private fun PlaceMap(places: List<FilmPlace>, selected: Int, zoomed: Boolean, onOpen: (Int) -> Unit, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val open by rememberUpdatedState(onOpen)
    BoxWithConstraints(modifier) {
        val aspect = (maxWidth / maxHeight).takeIf { it.isFinite() && it > 0f } ?: 1.6f
        val focus = places.getOrNull(selected)?.takeIf { zoomed && it.onMap }
        val view = remember(places, focus, aspect) {
            WorldMapData.fit((if (focus != null) listOf(focus) else places.filter { it.onMap }).map { it.lat!! to it.lon!! }, aspect, if (focus != null) 14f else 26f)
        }
        // Markierungen: liegen zwei zu dicht beieinander, rückt die spätere zur Seite
        fun pins(width: Float, height: Float, r: Float): Map<Int, Pair<Offset, Offset>> {
            val k = width / view.width
            val out = LinkedHashMap<Int, Pair<Offset, Offset>>()
            places.forEachIndexed { i, p ->
                if (!p.onMap) return@forEachIndexed
                val at = Offset((p.lon!!.toFloat() - view.x) * k + width / 2, (WorldMapData.y(p.lat!!) - view.y) * k + height / 2)
                var pin = at
                var tries = 0
                while (tries++ < 16 && out.values.any { (it.second - pin).getDistance() < r * 2 }) pin += Offset(r * 2.1f, 0f)
                out[i] = at to pin
            }
            return out
        }
        Canvas(Modifier.fillMaxSize().pointerInput(places, view) {
            detectTapGestures { tap ->
                val r = 11.dp.toPx()
                pins(size.width.toFloat(), size.height.toFloat(), r).minByOrNull { (it.value.second - tap).getDistance() }
                    ?.takeIf { (it.value.second - tap).getDistance() < r * 2.2f }?.let { open(it.key) }
            }
        }) {
            val k = size.width / view.width
            val left = view.x - view.width / 2
            val top = view.y - size.height / k / 2
            val right = left + view.width
            val bottom = top + size.height / k
            withTransform({ scale(k, k, Offset.Zero); translate(-left, -top) }) {
                val line = Stroke(0.7.dp.toPx() / k)
                MapPaths.all.forEach { (c, path) ->
                    if (c.right < left || c.left > right || c.bottom < top || c.top > bottom) return@forEach
                    drawPath(path, LAND)
                    drawPath(path, BORDER, style = line)
                }
            }
            val r = 11.dp.toPx()
            val pins = pins(size.width, size.height, r)
            // Verschobene Markierungen mit ihrem echten Ort verbinden – unter allen Nummern
            pins.forEach { (i, spot) ->
                val color = if (places[i].filming) FILMING else STORY
                if (spot.first != spot.second) { drawLine(color.copy(alpha = 0.7f), spot.first, spot.second, 1.5.dp.toPx()); drawCircle(color, 3.dp.toPx(), spot.first) }
            }
            // Der ausgewählte Ort zuletzt, damit er obenauf liegt
            pins.entries.sortedBy { it.key == selected }.forEach { (i, spot) ->
                val pin = spot.second
                val p = places[i]
                val color = if (p.filming) FILMING else STORY
                val on = i == selected
                drawCircle(if (on) Color.White else Color.Black.copy(alpha = 0.55f), r + (if (on) 3.dp else 1.5.dp).toPx(), pin)
                drawCircle(color, r, pin)
                val number = measurer.measure("${i + 1}", TextStyle(Color.Black, 12.sp, FontWeight.Bold))
                drawText(number, topLeft = pin - Offset(number.size.width / 2f, number.size.height / 2f))
                if (on) {
                    val name = measurer.measure(p.name, TextStyle(Color.White, 14.sp, FontWeight.SemiBold), maxLines = 1)
                    val pad = 6.dp.toPx()
                    val w = name.size.width + pad * 2
                    val x = (pin.x - w / 2).coerceIn(4f, (size.width - w - 4f).coerceAtLeast(4f))
                    val above = pin.y - r - pad * 2 - name.size.height
                    val y = if (above > 4f) above else pin.y + r + pad
                    drawRoundRect(Color.Black.copy(alpha = 0.8f), Offset(x, y), androidx.compose.ui.geometry.Size(w, name.size.height + pad),
                        androidx.compose.ui.geometry.CornerRadius(pad))
                    drawText(name, topLeft = Offset(x + pad, y + pad / 2))
                }
            }
        }
    }
}

/** Karte auf der Film- bzw. Serienseite. */
@Composable
fun FilmMapDialog(client: EmbyClient, itemId: String, title: String, onDismiss: () -> Unit) {
    var selected by remember { mutableIntStateOf(-1) }
    var zoomed by remember { mutableStateOf(false) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } }.padding(if (isTvDevice()) 32.dp else 14.dp), Alignment.Center) {
            Column(
                Modifier.widthIn(max = 1080.dp).heightIn(max = 640.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF12161D))
                    .pointerInput(Unit) { detectTapGestures { } }.padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Schauplätze · $title", Modifier.weight(1f), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (zoomed) { PillButton("Ganze Karte", { zoomed = false }); Spacer(Modifier.width(8.dp)) }
                    PillButton("Schließen", onDismiss)
                }
                Spacer(Modifier.height(12.dp))
                FilmMapContent(client, itemId, selected, zoomed,
                    onSelect = { selected = it },
                    onOpen = { zoomed = !(zoomed && selected == it); selected = it },
                    onLoaded = {}, modifier = Modifier.weight(1f, fill = false).fillMaxWidth())
            }
        }
    }
}
