package com.example.sunflix.ui

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

import androidx.compose.ui.focus.focusRestorer

import androidx.compose.ui.focus.focusRequester

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunOrange
import com.example.sunflix.ui.theme.SunYellow
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

// ---------- Laden von Daten ----------

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

/**
 * Sichtbarer Fokus für Fernbedienung (Android TV): leicht vergrößert mit gelbem Rahmen.
 * Muss VOR clickable() in der Modifier-Kette stehen.
 */
fun Modifier.tvFocus(shape: Shape = RoundedCornerShape(10.dp), grow: Float = 1.06f): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val skinFocus = com.example.sunflix.ui.theme.SkinState.current.focus
    val color = skinFocus ?: SunYellow
    val width = if (skinFocus != null) 2.dp else 3.dp
    Modifier
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer {
            val scale = if (focused) grow else 1f
            scaleX = scale
            scaleY = scale
        }
        .border(if (focused) width else 0.dp, if (focused) color else androidx.compose.ui.graphics.Color.Transparent, shape)
}

/** Läuft die App auf einem Fernseher (Android TV / Fire TV)? */
@Composable
fun isTvDevice(): Boolean {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    return (cfg.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
}

/** Fernseher: das gerade fokussierte Cover – die Startseite zeigt dazu oben Bild und Infos. */
object TvSpotlight {
    var item by mutableStateOf<EmbyItem?>(null)
}

/**
 * Fernseher: beim Weiterdrücken bleibt das fokussierte Element vorn stehen (wie bei Netflix/Google TV)
 * statt erst am Rand zu scrollen.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun pinnedBringIntoView(leadingPx: Float) = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (size > containerSize) offset else offset - leadingPx
}

/** Startfokus für die Fernbedienung, sobald ein Bildschirm geladen ist. */
@Composable
fun TvInitialFocus(requester: androidx.compose.ui.focus.FocusRequester, key: Any?) {
    if (!isTvDevice()) return
    // Zurück von einem Titel: der Fokus gehört auf das zuletzt gewählte Cover, nicht an den Anfang
    val memory = LocalScreenMemory.current
    val returning = remember { memory?.pending != null }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (returning) {
            kotlinx.coroutines.delay(1_500)
            if (memory?.pending == null) return@LaunchedEffect
            memory.pending = null
        }
        kotlinx.coroutines.delay(250)
        runCatching { requester.requestFocus() }
    }
}

/** Zählt hoch, wenn der Bildschirm wieder sichtbar wird (z. B. nach dem Player) – zum Neuladen. */
@Composable
fun rememberResumeCounter(): Int {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var counter by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(owner) {
        var first = true
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                if (first) first = false else counter++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    // Auch nach Änderungen in der App (z. B. aus Weiterschauen entfernt) neu laden
    return counter + com.example.sunflix.data.DataRefresh.version
}

val <T> Load<T>.valueOrNull: T?
    get() = if (this is Load.Ok) value else null

@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): State<Load<T>> {
    val memory = LocalScreenMemory.current
    val slot = listOf(currentCompositeKeyHash, *keys)
    val known = rememberKnown<T>(memory, slot)
    return produceState(known ?: Load.Loading, *keys) {
        try {
            value = Load.Ok(block()).also { memory?.loads?.put(slot, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Beim Zurückkehren lieber den bekannten Stand behalten als einen Fehler zeigen
            if (known == null || value !== known) value = Load.Err(e.message ?: e.javaClass.simpleName)
        }
    }
}

/** Stand vom letzten Besuch dieser Seite (nur beim ersten Aufbau gelesen). */
@Suppress("UNCHECKED_CAST")
@Composable
private fun <T> rememberKnown(memory: ScreenMemory?, slot: List<Any?>): Load<T>? =
    remember { memory?.loads?.get(slot) as Load<T>? }

/**
 * Zeigt sofort den zuletzt gespeicherten Stand (falls vorhanden) und lädt im Hintergrund frisch.
 */
@Composable
fun <T> rememberCachedLoad(vararg keys: Any?, cached: suspend () -> T, block: suspend () -> T): State<Load<T>> {
    val memory = LocalScreenMemory.current
    val slot = listOf(currentCompositeKeyHash, *keys)
    val known = rememberKnown<T>(memory, slot)
    return produceState(known ?: Load.Loading, *keys) {
        var have = known != null && value === known
        if (!have) runCatching { cached() }.getOrNull()?.let { v ->
            if (!(v is Collection<*> && v.isEmpty())) { value = Load.Ok(v); have = true }
        }
        try {
            value = Load.Ok(block()).also { memory?.loads?.put(slot, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!have) value = Load.Err(e.message ?: e.javaClass.simpleName)
        }
    }
}

/**
 * Wie [rememberCachedLoad], zeigt aber schon Teilergebnisse: [block] meldet sie über seinen Parameter.
 * Ist bereits ein (vollständiger) alter Stand sichtbar, bleibt der stehen, bis der neue komplett ist.
 */
@Composable
fun <T> rememberPagedLoad(vararg keys: Any?, cached: suspend () -> T, block: suspend (suspend (T) -> Unit) -> T): State<Load<T>> {
    val memory = LocalScreenMemory.current
    val slot = listOf(currentCompositeKeyHash, *keys)
    val known = rememberKnown<T>(memory, slot)
    return produceState(known ?: Load.Loading, *keys) {
        var have = known != null && value === known
        if (!have) runCatching { cached() }.getOrNull()?.let { v ->
            if (!(v is Collection<*> && v.isEmpty())) { value = Load.Ok(v); have = true }
        }
        var partial = false
        try {
            value = Load.Ok(block { part -> if (!have) { value = Load.Ok(part); partial = true } }).also { memory?.loads?.put(slot, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!have && !partial) value = Load.Err(e.message ?: e.javaClass.simpleName)
        }
    }
}

@Composable
fun <T> LoadView(state: Load<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    when (state) {
        is Load.Loading -> Box(modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
            CircularProgressIndicator(color = SunYellow)
        }
        is Load.Err -> Text(
            "Fehler: ${state.message}",
            modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.error
        )
        is Load.Ok -> content(state.value)
    }
}

// ---------- Kopfzeile ----------

@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val wide = isWideLayout()
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (wide) 24.dp else 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val crystal = isCrystal
            if (onBack != null && crystal) {
                GlassIconButton(Glyph.Back, "Zurück", onBack)
                Spacer(Modifier.width(12.dp))
            } else if (onBack != null) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f))
                        .border(1.dp, Color0White.copy(alpha = 0.14f), CircleShape)
                        .tvFocus(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Text("←", fontSize = 18.sp, color = Color0White, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(12.dp))
            }
            if (onBack == null && title == "Sunflix" && crystal) Column {
                ClockText()
                SunflixWordmark()
            } else if (onBack == null && title == "Sunflix") {
                SunflixWordmark()
                Spacer(Modifier.width(14.dp))
                ClockText()
            } else Text(
                title,
                style = when {
                    !crystal -> MaterialTheme.typography.titleLarge
                    onBack != null && !wide -> MaterialTheme.typography.headlineSmall
                    else -> MaterialTheme.typography.headlineMedium
                },
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = crystal)
            )
            if (!crystal || (onBack == null && title == "Sunflix")) Spacer(Modifier.weight(1f))
            actions()
        }
        if (!isCrystal) Box(Modifier.fillMaxWidth().height(1.dp).background(Color0White.copy(alpha = 0.06f)))
    }
}

private val Color0White = androidx.compose.ui.graphics.Color.White

/** Datum und Uhrzeit, z. B. „Fr. 20.11. · 05:49“ – aktualisiert sich jede Minute. */
@Composable
fun ClockText(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(java.time.LocalDateTime.now()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            now = java.time.LocalDateTime.now()
            kotlinx.coroutines.delay(((60 - now.second) * 1000L).coerceAtLeast(1000L))
        }
    }
    val fmt = remember { java.time.format.DateTimeFormatter.ofPattern("EE dd.MM. · HH:mm", java.util.Locale.GERMANY) }
    if (isCrystal) {
        Text(now.format(fmt), modifier, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        return
    }
    Text(
        now.format(fmt),
        modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f))
            .border(1.dp, Color0White.copy(alpha = 0.10f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
        maxLines = 1
    )
}

@Composable
fun SunflixWordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val skin = com.example.sunflix.ui.theme.LocalSkin.current
        if (skin.crystal) {
            Text(skin.logoFirst + skin.logoSecond, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.6).sp, fontWeight = FontWeight.Bold, color = Color0White)
            return@Row
        }
        Text(skin.logoSymbol, fontSize = 24.sp, color = SunOrange)
        Spacer(Modifier.width(6.dp))
        Text(skin.logoFirst, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (skin.themed) skin.primary else SunYellow)
        Text(skin.logoSecond, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color0White)
    }
}

@Composable
fun SectionTitle(text: String) {
    val tv = isTvDevice()
    if (isCrystal) {
        // Großer, schlichter Titel ohne Strich und ohne Emoji davor
        Text(
            text.dropWhile { !it.isLetterOrDigit() && it != '„' }.ifEmpty { text },
            Modifier.padding(start = if (tv) 28.dp else 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
            fontSize = 21.sp, lineHeight = 25.sp, letterSpacing = (-0.3).sp, fontWeight = FontWeight.Bold, color = Color0White
        )
        return
    }
    Row(
        Modifier.padding(start = if (tv) 28.dp else 16.dp, end = if (tv) 28.dp else 16.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp,
            color = Color0White
        )
    }
}

// ---------- Cover ----------

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    item: EmbyItem,
    client: EmbyClient,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    /** Kachelformat – von Reihe/Raster einheitlich vorgegeben, damit nichts springt. */
    wide: Boolean = item.isWide,
    /** Eigene zweite Textzeile (z. B. „heute vor 30 Jahren“) */
    subtitle: String? = item.subtitle,
) {
    val sized = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    val back = rememberReturnFocus("cover$currentCompositeKeyHash", item.id)
    val open = { back.mark(); onClick() }
    var menu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val skinFocus = com.example.sunflix.ui.theme.SkinState.current.focus
    var longKey by remember { mutableStateOf(false) }
    var keyDownAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val crystal = isCrystal
    val radius = if (crystal) 16.dp else 10.dp
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed && crystal) 0.96f else if (focused) (if (crystal) 1.1f else 1.08f) else 1f, label = "focus")
    Column(
        sized
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) TvSpotlight.item = item
            }
            // Fernbedienung: OK gedrückt halten oder Menü-Taste (≡) öffnet das Schnellmenü
            .onPreviewKeyEvent { e ->
                val ok = e.key == androidx.compose.ui.input.key.Key.DirectionCenter ||
                    e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter
                val down = e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
                val up = e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp
                when {
                    e.key == androidx.compose.ui.input.key.Key.Menu && up -> { menu = true; true }
                    ok && down -> {
                        val now = System.currentTimeMillis()
                        if (keyDownAt == 0L) { keyDownAt = now; false }   // erster Druck: normal weiter
                        else { if (!longKey && now - keyDownAt > 450) { longKey = true; menu = true }; true }
                    }
                    ok && up -> { keyDownAt = 0L; if (longKey) { longKey = false; true } else false }
                    else -> false
                }
            }
            .then(back.modifier)
            // „Kristall“: Kachel gibt beim Drücken nach, statt einen eckigen Schimmer zu zeigen
            .combinedClickable(
                interactionSource = touch,
                indication = if (crystal) null else androidx.compose.foundation.LocalIndication.current,
                onClick = open, onLongClick = { menu = true }
            )
    ) {
        // Schnellmenü per langem Druck
        QuickMenu(item, client, expanded = menu, onDismiss = { menu = false }, onOpen = open)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    shadowElevation = if (focused) (if (crystal) 40f else 22f) else 6f
                    shape = RoundedCornerShape(radius); clip = true
                }
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    if (focused) (if (skinFocus != null) 2.dp else 3.dp) else 1.dp,
                    if (focused) (skinFocus ?: Color0White) else Color0White.copy(alpha = 0.08f),
                    RoundedCornerShape(radius)
                )
        ) {
            // Name liegt immer darunter – sichtbar, solange kein Bild da ist oder es fehlt
            Text(
                item.name,
                Modifier.align(Alignment.Center).padding(8.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CoverImage(item, client, wide)
            // 🖼 Cover-Gestaltung: Hülle, Rahmen und Plaketten
            val inProgress = item.resumeMs > 0 && (item.runTimeTicks ?: 0L) > 0
            if (crystal) CrystalTileOverlay(item, focused)
            CoverTreatment(CoverTech.withTech(item, client), wide, bottomInset = if (crystal && inProgress) 18.dp else 0.dp)
            if (CoverArt.style == "off" || !(CoverArt.style == "case" || CoverArt.style == "slim"))
                item.discLabel?.let { DiscBadge(it, Modifier.align(Alignment.TopStart).padding(6.dp)) }
            // Gesehen-Häkchen und Weiterschauen-Balken (wie in Emby)
            if (item.played && !crystal) {
                Text(
                    "✓",
                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    color = MaterialTheme.colorScheme.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold
                )
            }
            val total = item.runTimeTicks?.div(10_000) ?: 0L
            if (item.resumeMs > 0 && total > 0 && !crystal) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(12.dp)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, Night.copy(alpha = 0.78f)))))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color0White.copy(alpha = 0.25f))) {
                    Box(
                        Modifier.fillMaxWidth((item.resumeMs.toFloat() / total).coerceIn(0.02f, 1f)).height(4.dp)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
        // Bei „Kristall“ steht der Name der Bibliothek schon im Bild
        if (crystal && wide && (item.type == "CollectionFolder" || item.type == "UserView")) return@Column
        Text(
            item.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) Color0White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp)
        )
        // Zweite Zeile immer reservieren – sonst sind Kacheln unterschiedlich hoch
        Text(
            subtitle ?: " ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Lädt das Cover; schlägt es fehl, wird der nächste Kandidat (z. B. Serien-Cover) versucht. */
@Composable
fun CoverImage(item: EmbyItem, client: EmbyClient, wide: Boolean = item.isWide) {
    val tv = isTvDevice()
    val candidates = remember(item.id, item.primaryTag, item.thumbTag, item.backdropTag, wide) { item.imageCandidates(wide) }
    var index by remember(item.id, item.primaryTag, item.thumbTag, item.backdropTag, wide) { mutableIntStateOf(0) }
    val (type, imageId, tag) = candidates.getOrNull(index) ?: return
    AsyncImage(
        model = client.imageUrl(imageId, tag, type, maxHeight = if (wide) (if (tv) 540 else 360) else (if (tv) 720 else 480)),
        contentDescription = item.name,
        contentScale = ContentScale.Crop,
        onError = { index++ },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
fun DiscBadge(label: String, modifier: Modifier = Modifier) {
    Text(
        "💿 $label",
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SunYellow)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = Night,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PosterRow(
    items: List<EmbyItem>,
    client: EmbyClient,
    onOpen: (EmbyItem) -> Unit,
    subtitleOf: (EmbyItem) -> String? = { it.subtitle },
    /** Fernseher: Startfokus auf diese Reihe */
    firstFocus: androidx.compose.ui.focus.FocusRequester? = null,
) {
    if (items.isEmpty()) {
        Text(
            "Nichts vorhanden",
            Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    // Eine Reihe hat immer EIN Format: sobald etwas Querformatiges dabei ist (z. B. Folgen
    // in „Weiterschauen“), werden alle Kacheln quer – Filme bekommen dann ihr Hintergrundbild.
    val wide = items.any { it.isWide }
    val tv = isTvDevice()
    val crystal = isCrystal
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pin = remember(density) { pinnedBringIntoView(with(density) { 24.dp.toPx() }) }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides
            (if (tv) pin else androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current)
    ) {
        LazyRow(
            // Fernseher: beim Zurückkehren in die Reihe wieder auf dem zuletzt gewählten Cover landen
            modifier = (if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                .then(if (tv) Modifier.focusRestorer() else Modifier),
            // Etwas Luft, damit das vergrößerte Cover nicht abgeschnitten wird (auf 4K-TV größer)
            contentPadding = PaddingValues(horizontal = if (tv) 28.dp else if (crystal) 20.dp else 16.dp, vertical = if (tv) (if (crystal) 18.dp else 14.dp) else 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) (if (crystal) 24.dp else 20.dp) else if (crystal) 14.dp else 12.dp)
        ) {
            items(items, key = { it.id }) {
                PosterCard(
                    it,
                    client,
                    onClick = { onOpen(it) },
                    width = when {
                        crystal -> if (tv) (if (wide) 264.dp else 154.dp) else (if (wide) 232.dp else 128.dp)
                        tv -> if (wide) 232.dp else 142.dp
                        else -> if (wide) 200.dp else 120.dp
                    },
                    wide = wide,
                    subtitle = subtitleOf(it)
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

/** Schnellmenü für Cover: Abspielen, gesehen, Merkliste, Herunterladen, Details. */
@Composable
fun QuickMenu(item: EmbyItem, client: EmbyClient, expanded: Boolean, onDismiss: () -> Unit, onOpen: () -> Unit) {
    if (!expanded) return
    val context = androidx.compose.ui.platform.LocalContext.current
    // Eigener, langlebiger Bereich: das Menü schließt sich sofort, die Aktion soll trotzdem zu Ende laufen
    val scope = QuickMenuScope
    fun toast(t: String) = android.widget.Toast.makeText(context, t, android.widget.Toast.LENGTH_SHORT).show()
    // Fernbedienung: Das Loslassen der lang gedrückten OK-Taste darf nicht gleich den ersten Menüpunkt auslösen
    val openedAt = remember { System.currentTimeMillis() }
    fun guard(action: () -> Unit): () -> Unit = { if (System.currentTimeMillis() - openedAt > 700) action() }
    var armed by remember { mutableStateOf(false) }
    var lastOkKey by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.material3.DropdownMenu(
        expanded = true, onDismissRequest = onDismiss,
        // Fernbedienung: Die noch gehaltene OK-Taste (Wiederholungen + Loslassen) darf keinen Menüpunkt auslösen
        modifier = Modifier.onPreviewKeyEvent { e ->
            val ok = e.key == androidx.compose.ui.input.key.Key.DirectionCenter || e.key == androidx.compose.ui.input.key.Key.Enter ||
                e.key == androidx.compose.ui.input.key.Key.NumPadEnter
            if (!ok) false
            else {
                val now = System.currentTimeMillis()
                val gap = now - lastOkKey
                lastOkKey = now
                // Erst ein neuer Tastendruck (nach einer Pause) macht das Menü „scharf“ – Wiederholungen der gehaltenen Taste nicht
                if (!armed && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && gap > 300) armed = true
                !armed
            }
        }
    ) {
        Text(item.name, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, maxLines = 1)
        if (!item.isFolder) androidx.compose.material3.DropdownMenuItem(
            text = { Text("▶ Abspielen") },
            onClick = guard { onDismiss(); com.example.sunflix.player.Playback.play(context, client, item, if (item.resumeMs > 60_000) item.resumeMs else 0L) }
        )
        androidx.compose.material3.DropdownMenuItem(
            text = { Text(if (item.favorite) "★ Von meiner Liste entfernen" else "☆ Auf meine Liste") },
            onClick = guard {
                onDismiss()
                scope.launch { runCatching { client.setFavorite(item.id, !item.favorite) }.onSuccess { com.example.sunflix.data.DataRefresh.bump() }
                    .onSuccess { toast(if (item.favorite) "Von der Liste entfernt" else "Auf deiner Liste") } }
            }
        )
        if (item.resumeMs > 0 && !item.isFolder) androidx.compose.material3.DropdownMenuItem(
            text = { Text("✕ Aus „Weiterschauen“ entfernen") },
            onClick = guard {
                onDismiss()
                scope.launch {
                    runCatching { client.removeFromResume(item.id) }
                        .onSuccess { com.example.sunflix.data.DataRefresh.bump(); toast("Aus Weiterschauen entfernt") }
                        .onFailure { toast("Fehler: ${it.message}") }
                }
            }
        )
        if (item.type != "CollectionFolder" && item.type != "UserView") androidx.compose.material3.DropdownMenuItem(
            text = { Text(if (item.played) "○ Als ungesehen markieren" else "✓ Als gesehen markieren") },
            onClick = guard {
                onDismiss()
                scope.launch { runCatching { client.setPlayed(item.id, !item.played) }.onSuccess { com.example.sunflix.data.DataRefresh.bump(); toast("Gespeichert") } }
            }
        )
        if (!item.isFolder && !item.isDiscFolder) androidx.compose.material3.DropdownMenuItem(
            text = { Text("⬇ Herunterladen") },
            onClick = guard {
                onDismiss()
                scope.launch {
                    runCatching { com.example.sunflix.data.Downloads.start(context, client, item, compact = false) }
                        .onSuccess { toast("Download gestartet") }.onFailure { toast("Fehler: ${it.message}") }
                }
            }
        )
        if (DeletePrompt.possible(item)) {
            val allowed by rememberLoad(item.id) { client.canDelete(item.id) }
            if (allowed.valueOrNull == true) androidx.compose.material3.DropdownMenuItem(
                text = { Text("🗑 Löschen …", color = MaterialTheme.colorScheme.error) },
                onClick = guard { onDismiss(); DeletePrompt.ask(client, item) }
            )
        }
        androidx.compose.material3.DropdownMenuItem(text = { Text("ℹ Details") }, onClick = guard { onDismiss(); onOpen() })
    }
}

/** Läuft unabhängig von der Oberfläche weiter (Schnellmenü-Aktionen). */
private val QuickMenuScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

/** Kompakter Wiedergabelisten-Streifen für Suchergebnisse (Alle abspielen, Zufällig, Leeren). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SearchPlaylistRow(
    items: List<EmbyItem>,
    client: EmbyClient,
    onClear: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val playable = remember(items) { items.filter { !it.isFolder && it.type != "Series" } }
    if (playable.isEmpty() && items.isEmpty()) return
    val tv = isTvDevice()
    val hPad = if (tv || isWideLayout()) 24.dp else 16.dp
    LazyRow(
        modifier = if (tv) Modifier.focusRestorer() else Modifier,
        contentPadding = PaddingValues(horizontal = hPad, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (playable.isNotEmpty()) {
            item(key = "play_all") {
                PillButton(
                    text = "▶ Alle abspielen",
                    primary = true,
                    onClick = {
                        com.example.sunflix.data.PlaybackQueue.set(playable, playable.first().id)
                        com.example.sunflix.player.Playback.play(context, client, playable.first())
                    }
                )
            }
            if (playable.size > 1) {
                item(key = "shuffle") {
                    PillButton(
                        text = "🔀 Zufällig",
                        onClick = {
                            val shuffled = playable.shuffled()
                            com.example.sunflix.data.PlaybackQueue.set(shuffled, shuffled.first().id)
                            com.example.sunflix.player.Playback.play(context, client, shuffled.first())
                        }
                    )
                }
            }
        }
        item(key = "clear") {
            PillButton(text = "✕", onClick = onClear)
        }
    }
}
