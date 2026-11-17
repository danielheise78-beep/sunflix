package sunflix

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** Lädt Daten und zeigt Laden/Fehler an. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Err(val msg: String) : Load<Nothing>
}

@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): State<Load<T>> =
    produceState<Load<T>>(Load.Loading, *keys) {
        value = runCatching { Load.Ok(block()) }.getOrElse { Load.Err(it.message ?: "Fehler") }
    }

@Composable
fun <T> LoadView(state: Load<T>, content: @Composable (T) -> Unit) {
    when (state) {
        Load.Loading -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Sun)
        }
        is Load.Err -> Text("⚠ ${state.msg}", Modifier.padding(24.dp), color = Color(0xFFFF7A7A))
        is Load.Ok -> content(state.value)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, Modifier.padding(start = 40.dp, top = 22.dp, bottom = 10.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
}

/** Cover mit Hover-Zoom, Fortschrittsbalken und „gesehen“-Haken. */
@Composable
fun PosterCard(client: Client, item: Item, width: Dp, wide: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.06f else 1f)
    Column(Modifier.width(width).hoverable(src).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(10.dp))
                .background(NightHigh)
                .then(if (hovered) Modifier.border(2.dp, Sun, RoundedCornerShape(10.dp)) else Modifier)
        ) {
            Text(item.name, Modifier.align(Alignment.Center).padding(8.dp), color = Muted, fontSize = 12.sp, maxLines = 3)
            AsyncImage(
                model = if (wide) client.wide(item) else client.poster(item),
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (item.played) Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(Sun, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) { Text("✓", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            if (item.isDisc) Text(
                "DISC", Modifier.align(Alignment.TopStart).padding(6.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp), color = Sun, fontSize = 10.sp, fontWeight = FontWeight.Bold
            )
            val pct = item.playedPercent
            if (!item.played && pct != null && pct > 0) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.6f))
            ) { Box(Modifier.fillMaxHeight().fillMaxWidth((pct / 100).toFloat().coerceIn(0f, 1f)).background(Sun)) }
        }
        Text(
            if (item.type == "Episode") item.seriesName ?: item.name else item.name,
            Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
            color = if (hovered) Sun else Color.White, fontWeight = FontWeight.Medium
        )
        Text(
            (if (item.type == "Episode") listOfNotNull(item.subtitle?.substringAfter(" · ", ""), item.name).joinToString(" · ") else item.subtitle) ?: " ",
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = Muted
        )
    }
}

/** Waagrechte Reihe mit Pfeilen zum Blättern (Mausrad + Umschalt geht auch). */
@Composable
fun PosterRow(client: Client, items: List<Item>, nav: Nav, wide: Boolean = items.any { it.type == "Episode" }) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth()) {
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 40.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(items, key = { it.id }) { PosterCard(client, it, if (wide) 290.dp else 160.dp, wide) { nav.open(it) } }
        }
        if (state.canScrollBackward) RowArrow("‹", Modifier.align(Alignment.CenterStart)) {
            scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex - 5).coerceAtLeast(0)) }
        }
        if (state.canScrollForward) RowArrow("›", Modifier.align(Alignment.CenterEnd)) {
            scope.launch { state.animateScrollToItem(state.firstVisibleItemIndex + 5) }
        }
    }
}

@Composable
private fun RowArrow(symbol: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.padding(horizontal = 4.dp).size(width = 34.dp, height = 90.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(symbol, fontSize = 30.sp, color = Color.White) }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) Sun else NightHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        color = if (selected) Color.Black else Color.White,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
    )
}

/** Großer Hintergrund mit Verlauf (Hero und Detailseite). */
@Composable
fun Backdrop(url: String?, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(height)) {
        if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Night.copy(alpha = 0.6f), Night))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Night.copy(alpha = 0.85f), Color.Transparent), endX = 1400f)))
    }
}

fun fmtMin(ms: Long): String {
    val m = ms / 60_000
    return if (m >= 60) "${m / 60} Std. ${m % 60} Min." else "$m Min."
}
