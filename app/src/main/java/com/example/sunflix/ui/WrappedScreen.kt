package com.example.sunflix.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import com.example.sunflix.data.Wrapped
import com.example.sunflix.data.WrappedStats
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MONTHS = listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez")
private val Gold = Color(0xFFFFC93C)

/** Farbverläufe der einzelnen Seiten */
private val PAGE_COLORS = listOf(
    listOf(Color(0xFF1B0F3A), Color(0xFF5B1E8C), Color(0xFFE0457B)),
    listOf(Color(0xFF0B2A4A), Color(0xFF0E6BA8), Color(0xFF2EC4B6)),
    listOf(Color(0xFF3A0F0F), Color(0xFFB23A48), Color(0xFFFF9F1C)),
    listOf(Color(0xFF102A12), Color(0xFF2D6A4F), Color(0xFFB7E4C7)),
    listOf(Color(0xFF2B1A00), Color(0xFF9C6644), Color(0xFFFFC93C)),
    listOf(Color(0xFF14002B), Color(0xFF3A0CA3), Color(0xFF4CC9F0)),
    listOf(Color(0xFF1F0A1F), Color(0xFF7B2CBF), Color(0xFFFF6D00)),
    listOf(Color(0xFF001219), Color(0xFF005F73), Color(0xFFEE9B00)),
    listOf(Color(0xFF0D0D0D), Color(0xFF3D3D3D), Color(0xFFFFC93C)),
    listOf(Color(0xFF240046), Color(0xFF9D4EDD), Color(0xFFFFD6FF)),
    listOf(Color(0xFF0E0F13), Color(0xFF1F2933), Color(0xFFFFC93C)),
)

/** „Dein Jahr in Sunflix“ – Rückblick im Story-Stil. */
@Composable
fun WrappedScreen(client: EmbyClient, onBack: () -> Unit) {
    val context = LocalContext.current
    val now = LocalDate.now()
    // Im Januar standardmäßig auf das letzte Jahr schauen
    var year by remember { mutableIntStateOf(if (now.monthValue == 1) now.year - 1 else now.year) }
    val state by rememberLoad(client, year) { Wrapped.compute(client, year) }
    var persona by remember(year) { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(state) {
        val s = state.valueOrNull ?: return@LaunchedEffect
        val settings = Settings(context)
        if (s.isEmpty || settings.aiKey.isBlank()) return@LaunchedEffect
        persona = runCatching {
            AiClient.from(settings).wrappedPersona(
                "Jahr ${s.year}: ${s.hours} Stunden, ${s.movies} Filme, ${s.episodes} Serienfolgen. " +
                    "Top-Genres: ${s.topGenres.joinToString { "${it.first} (${it.second})" }}. " +
                    "Top-Serien: ${s.topSeries.joinToString { "${it.first} (${it.third} Folgen)" }}. " +
                    "Top-Schauspieler: ${s.topActors.joinToString { it.first.name }}. " +
                    "${s.nightShare}% nach 22 Uhr, ${s.weekendShare}% am Wochenende. " +
                    "Lieblingsjahrzehnt: ${s.decade?.first ?: "?"}er. Rekordtag: ${s.busiestDay?.second ?: 0} Titel an einem Tag."
            )
        }.getOrNull()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val st = state) {
            is Load.Ok -> {
                if (st.value.isEmpty) EmptyYear(year, onBack, onPrevious = { year-- })
                else Story(client, st.value, persona, onBack, onYear = { year = it })
            }
            is Load.Err -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Rückblick konnte nicht geladen werden:\n${st.message}", color = Color.White, textAlign = TextAlign.Center)
                TextButton(onClick = onBack) { Text("Zurück") }
            }
            else -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Gold)
                Spacer(Modifier.height(16.dp))
                Text("Dein Jahr $year wird zusammengestellt …", color = Color.White)
            }
        }
    }
}

@Composable
private fun EmptyYear(year: Int, onBack: () -> Unit, onPrevious: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("☀", fontSize = 64.sp, color = Gold)
        Text("$year hast du noch nichts geschaut.", color = Color.White, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onPrevious) { Text("Jahr ${year - 1} ansehen", color = Color.White) }
        TextButton(onClick = onBack) { Text("Zurück", color = Color.White) }
    }
}

@Composable
private fun Story(client: EmbyClient, s: WrappedStats, persona: Pair<String, String>?, onBack: () -> Unit, onYear: (Int) -> Unit) {
    // Seiten zusammenstellen (nur, wofür es Daten gibt)
    val pages = remember(s, persona) {
        buildList<@Composable () -> Unit> {
            add { IntroPage(s) }
            add { TimePage(s) }
            add { CountPage(s) }
            if (s.topGenres.isNotEmpty()) add { GenrePage(s) }
            if (s.topSeries.isNotEmpty()) add { SeriesPage(client, s) }
            if (s.topActors.isNotEmpty()) add { ActorPage(client, s) }
            add { RhythmPage(s) }
            if (s.decade != null) add { DecadePage(client, s) }
            if (s.first != null && s.last != null) add { FirstLastPage(client, s) }
            if (persona != null) add { PersonaPage(persona) }
            add { SummaryPage(s, persona, onBack, onYear) }
        }
    }
    var index by remember(s) { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val progress = remember(index) { Animatable(0f) }
    val last = index == pages.lastIndex

    LaunchedEffect(index, paused, pages.size) {
        if (paused || last) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * 8000).toInt().coerceAtLeast(1), easing = LinearEasing))
        index = (index + 1).coerceAtMost(pages.lastIndex)
    }

    val bgBrush = remember(index) { Brush.linearGradient(PAGE_COLORS[index % PAGE_COLORS.size]) }
    Box(
        Modifier.fillMaxSize()
            .background(bgBrush)
            .pointerInput(pages.size, last) {
                detectTapGestures(
                    onPress = {
                        paused = true
                        tryAwaitRelease()
                        paused = false
                    },
                    onTap = { pos ->
                        if (last) return@detectTapGestures
                        if (pos.x < size.width / 3) index = (index - 1).coerceAtLeast(0)
                        else index = (index + 1).coerceAtMost(pages.lastIndex)
                    }
                )
            }
    ) {
        Confetti()
        AnimatedContent(
            targetState = index,
            transitionSpec = { (fadeIn(tween(500)) + scaleIn(tween(500), initialScale = 0.9f)) togetherWith fadeOut(tween(250)) },
            label = "wrapped",
            modifier = Modifier.fillMaxSize()
        ) { i ->
            Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 40.dp, start = 28.dp, end = 28.dp, bottom = 28.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 640.dp)) { pages[i]() }
            }
        }
        // Fortschrittsbalken oben (wie bei Stories) – liest progress.value erst in der Draw/Layer-Phase
        StoryProgressBar(
            count = pages.size,
            index = index,
            last = last,
            progress = { progress.value },
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)
        )
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 14.dp)) {
            Text("✕", color = Color.White, fontSize = 20.sp)
        }
    }
}

// ---------- Bausteine ----------

@Composable
private fun CountUp(target: Long, suffix: String = "", size: Int = 84) {
    val anim = remember(target) { Animatable(0f) }
    LaunchedEffect(target) { anim.animateTo(target.toFloat(), tween(1800, easing = FastOutSlowInEasing)) }
    Text(
        "%,d".format(Locale.GERMANY, anim.value.toLong()) + suffix,
        color = Color.White, fontSize = size.sp, fontWeight = FontWeight.Black, lineHeight = (size + 4).sp
    )
}

@Composable
private fun Kicker(text: String) = Text(text.uppercase(), color = Gold, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 13.sp)

@Composable
private fun Big(text: String) = Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)

@Composable
private fun Small(text: String) = Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp, lineHeight = 24.sp)

@Composable
private fun Poster(client: EmbyClient, item: EmbyItem?, width: Int = 120) {
    val img = item?.coverImage
    Box(Modifier.width(width.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.1f))) {
        if (img != null) AsyncImage(client.imageUrl(img.first, img.second, maxHeight = 450), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun StoryProgressBar(count: Int, index: Int, last: Boolean, progress: () -> Float, modifier: Modifier = Modifier) {
    val trackColor = remember { Color.White.copy(alpha = 0.3f) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 0 until count) {
            Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(trackColor)) {
                when {
                    i < index || (i == index && last) -> Box(Modifier.fillMaxSize().background(Color.White))
                    i == index -> Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = progress().coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }.background(Color.White)
                    )
                }
            }
        }
    }
}

/** Langsam fallendes Konfetti im Hintergrund */
@Composable
private fun Confetti() {
    val t by rememberInfiniteTransition(label = "confetti").animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart), label = "c")
    val dots = remember { List(40) { Triple(Math.random().toFloat(), Math.random().toFloat(), (2 + Math.random() * 5).toFloat()) } }
    val colors = remember { List(4) { i -> Color.White.copy(alpha = 0.12f + i * 0.05f) } }
    Canvas(Modifier.fillMaxSize()) {
        dots.forEachIndexed { i, (x, y0, r) ->
            val y = ((y0 + t * (0.5f + (i % 5) * 0.12f)) % 1f) * size.height
            drawCircle(colors[i % 4], r * density, Offset(x * size.width, y))
        }
    }
}

// ---------- Seiten ----------

@Composable
private fun IntroPage(s: WrappedStats) {
    val spin by rememberInfiniteTransition(label = "sun").animateFloat(0f, 360f, infiniteRepeatable(tween(20000, easing = LinearEasing)), label = "r")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text("☀", fontSize = 110.sp, color = Gold, modifier = Modifier.graphicsLayer { rotationZ = spin })
        Spacer(Modifier.height(20.dp))
        Kicker("Sunflix Rückblick")
        Text("Dein Jahr\n${s.year}", color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Black, lineHeight = 60.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Small("Tippe rechts für weiter, links für zurück. Gedrückt halten pausiert.")
    }
}

@Composable
private fun TimePage(s: WrappedStats) {
    Column {
        Kicker("Bildschirmzeit")
        Big("Du hast dieses Jahr")
        CountUp(s.hours, " Std.")
        Big("geschaut.")
        Spacer(Modifier.height(20.dp))
        val days = s.minutes / 60.0 / 24
        Small("Das sind %.1f Tage am Stück – oder %d Flüge nach New York.".format(Locale.GERMANY, days, (s.minutes / 60 / 8).coerceAtLeast(0)))
        val avg = s.minutes / 365
        Small("Im Schnitt $avg Minuten pro Tag.")
    }
}

@Composable
private fun CountPage(s: WrappedStats) {
    Column {
        Kicker("Deine Sammlung")
        Row(verticalAlignment = Alignment.Bottom) {
            CountUp(s.movies.toLong(), size = 72)
            Text("  Filme", color = Color.White, fontSize = 26.sp, modifier = Modifier.padding(bottom = 12.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            CountUp(s.episodes.toLong(), size = 72)
            Text("  Serienfolgen", color = Color.White, fontSize = 26.sp, modifier = Modifier.padding(bottom = 12.dp))
        }
        Spacer(Modifier.height(16.dp))
        if (s.rewatches > 0) Small("🔁 ${s.rewatches} Titel hast du mehr als einmal gesehen.")
        s.longest?.let { Small("⏳ Längster Film: ${it.name} (${it.runtimeMinutes ?: "?"} Min.)") }
    }
}

@Composable
private fun GenrePage(s: WrappedStats) {
    Column {
        Kicker("Dein Geschmack")
        Big("Deine Top-Genres")
        Spacer(Modifier.height(18.dp))
        val max = s.topGenres.maxOf { it.second }.toFloat()
        s.topGenres.forEachIndexed { i, (genre, count) ->
            val anim = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(i * 180L); anim.animateTo(count / max, tween(900, easing = FastOutSlowInEasing)) }
            Text("${i + 1}. $genre", color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (i == 0) 24.sp else 18.sp)
            Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(if (i == 0) 18.dp else 12.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.15f))) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = anim.value.coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }.background(if (i == 0) Gold else Color.White.copy(alpha = 0.8f))
                )
            }
        }
    }
}

@Composable
private fun SeriesPage(client: EmbyClient, s: WrappedStats) {
    val top = s.topSeries.first()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Kicker("Deine Lieblingsserie")
        Spacer(Modifier.height(12.dp))
        Box(Modifier.width(170.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.1f))) {
            s.topSeriesImage?.let { (id, tag) -> AsyncImage(client.imageUrl(id, tag, maxHeight = 500), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Spacer(Modifier.height(14.dp))
        Big(top.first)
        Small("${top.third} Folgen – du warst nicht zu stoppen.")
        Spacer(Modifier.height(14.dp))
        s.topSeries.drop(1).forEachIndexed { i, (name, _, n) ->
            Text("${i + 2}. $name · $n Folgen", color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ActorPage(client: EmbyClient, s: WrappedStats) {
    Column {
        Kicker("Deine Stars")
        Big("Diese Gesichter hast du am öftesten gesehen")
        Spacer(Modifier.height(18.dp))
        s.topActors.forEachIndexed { i, (p, n) ->
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(if (i == 0) 72.dp else 52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Text(p.name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                    if (p.imageTag != null) AsyncImage(client.imageUrl(p.id, p.imageTag, maxHeight = 200), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(p.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (i == 0) 22.sp else 17.sp)
                    Text("in $n ${if (n == 1) "Titel" else "Titeln"}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun RhythmPage(s: WrappedStats) {
    Column {
        Kicker("Dein Rhythmus")
        val best = s.monthMinutes.indices.maxByOrNull { s.monthMinutes[it] } ?: 0
        Big("${MONTHS[best]} war dein Kino-Monat.")
        Spacer(Modifier.height(16.dp))
        val max = (s.monthMinutes.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
        Row(Modifier.fillMaxWidth().height(150.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            s.monthMinutes.forEachIndexed { i, m ->
                val anim = remember { Animatable(0f) }
                LaunchedEffect(Unit) { delay(i * 60L); anim.animateTo(m / max, tween(700)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                scaleY = anim.value.coerceIn(0.015f, 1f)
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            }.clip(RoundedCornerShape(4.dp))
                                .background(if (i == best) Gold else Color.White.copy(alpha = 0.6f))
                        )
                    }
                    Text(MONTHS[i].take(1), color = Color.White, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        s.busiestDay?.let { (day, n) ->
            Small("🏆 Rekord: $n Titel am ${day.format(DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY))}.")
        }
        Small(
            when {
                s.nightShare >= 40 -> "🦉 Nachteule: ${s.nightShare} % nach 22 Uhr."
                s.weekendShare >= 50 -> "🛋 Wochenend-Genießer: ${s.weekendShare} % am Wochenende."
                else -> "🌙 ${s.nightShare} % nach 22 Uhr · 🛋 ${s.weekendShare} % am Wochenende."
            }
        )
    }
}

@Composable
private fun DecadePage(client: EmbyClient, s: WrappedStats) {
    val (decade, n) = s.decade ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Kicker("Zeitreise")
        Text("${decade}er", color = Gold, fontSize = 88.sp, fontWeight = FontWeight.Black)
        Big("sind dein Jahrzehnt.")
        Small("$n deiner Filme stammen daraus.")
        s.oldest?.let {
            Spacer(Modifier.height(18.dp))
            Poster(client, it, 110)
            Spacer(Modifier.height(8.dp))
            Small("Ältester Film: ${it.name} (${it.year})")
        }
    }
}

@Composable
private fun FirstLastPage(client: EmbyClient, s: WrappedStats) {
    val f = s.first ?: return
    val l = s.last ?: return
    val fmt = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Kicker("Anfang und Ende")
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            listOf("Erster Titel" to f, "Zuletzt" to l).forEach { (label, e) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(140.dp)) {
                    Text(label, color = Gold, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Poster(client, e.item, 130)
                    Text(if (e.item.type == "Episode") e.item.seriesName ?: e.item.name else e.item.name,
                        color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
                    Text(e.at.format(fmt), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PersonaPage(persona: Pair<String, String>) {
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(0.95f, 1.05f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "s")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Kicker("Deine Film-Persönlichkeit")
        Text("🔮", fontSize = 80.sp, modifier = Modifier.graphicsLayer { scaleX = pulse; scaleY = pulse })
        Text(persona.first, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, lineHeight = 40.sp)
        Spacer(Modifier.height(16.dp))
        Text(persona.second, color = Color.White.copy(alpha = 0.9f), fontSize = 18.sp, textAlign = TextAlign.Center, lineHeight = 26.sp)
    }
}

@Composable
private fun SummaryPage(s: WrappedStats, persona: Pair<String, String>?, onBack: () -> Unit, onYear: (Int) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(22.dp)
        ) {
            Text("☀ SUNFLIX ${s.year}", color = Gold, fontWeight = FontWeight.Black, fontSize = 22.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(12.dp))
            Row {
                Stat("${s.hours}", "Stunden", Modifier.weight(1f))
                Stat("${s.movies}", "Filme", Modifier.weight(1f))
                Stat("${s.episodes}", "Folgen", Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
            s.topGenres.firstOrNull()?.let { Line("❤ Genre", it.first) }
            s.topSeries.firstOrNull()?.let { Line("📺 Serie", it.first) }
            s.topActors.firstOrNull()?.let { Line("⭐ Star", it.first.name) }
            s.decade?.let { Line("⏳ Jahrzehnt", "${it.first}er") }
            persona?.let { Line("🔮 Typ", it.first) }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = {
            clipboard.setText(AnnotatedString(Wrapped.shareText(s, persona?.first)))
            android.widget.Toast.makeText(context, "Rückblick kopiert – zum Teilen einfügen", android.widget.Toast.LENGTH_SHORT).show()
        }) { Text("📋 Zum Teilen kopieren", fontWeight = FontWeight.Bold) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onYear(s.year - 1) }) { Text("◀ ${s.year - 1}", color = Color.White) }
            if (s.year < LocalDate.now().year) TextButton(onClick = { onYear(s.year + 1) }) { Text("${s.year + 1} ▶", color = Color.White) }
            TextButton(onClick = onBack) { Text("Fertig", color = Color.White) }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
        Text(label, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.width(110.dp))
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Banner auf der Startseite im Dezember und Januar. */
@Composable
fun WrappedTeaser(onOpen: () -> Unit) {
    val month = LocalDate.now().monthValue
    if (month != 12 && month != 1) return
    val year = if (month == 1) LocalDate.now().year - 1 else LocalDate.now().year
    val teaserBrush = remember { Brush.horizontalGradient(PAGE_COLORS[0]) }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(teaserBrush).tvFocus(RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("🎁", fontSize = 30.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Dein Jahr $year in Sunflix", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Dein persönlicher Rückblick ist da – jetzt ansehen", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
        }
        Text("▶", color = Gold, fontSize = 22.sp)
    }
}
