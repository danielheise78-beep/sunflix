package com.example.sunflix.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow

/**
 * Fernseher-Startseite: oben groß Bild und Infos zum gerade gewählten Cover (wie bei Emby/Netflix auf dem TV).
 * Rechts oben die Knöpfe (Sprache, Favoriten, Profil).
 */
@Composable
fun TvSpotlightHeader(client: EmbyClient, fallback: EmbyItem?, actions: @Composable () -> Unit) {
    val target = TvSpotlight.item ?: fallback
    // Kurz warten, damit beim schnellen Durchblättern nicht jedes Bild geladen wird
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target?.id) {
        kotlinx.coroutines.delay(if (shown == null) 0 else 250)
        shown = target
    }
    val (_, screenH) = windowSizeDp()
    Box(Modifier.fillMaxWidth().height(screenH * 0.44f)) {
        Crossfade(shown, animationSpec = tween(350), label = "spotlight") { it ->
            if (it != null) SpotlightContent(client, it)
        }
        // Oben links: Logo mit Datum und Uhrzeit
        Row(Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SunflixWordmark()
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 14.dp))
            ClockText()
        }
        Row(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 24.dp)) { actions() }
    }
}

@Composable
private fun SpotlightContent(client: EmbyClient, item: EmbyItem) {
    val bg = Night
    val widthPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    val maxH = if (widthPx >= 2400) 1440 else 1080
    val backdrop = item.backdropImage?.let { (type, id, tag) -> client.imageUrl(id, tag, type, maxH) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(0.72f).align(Alignment.TopEnd)) {
            if (backdrop != null) AsyncImage(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to bg, 0.28f to bg.copy(alpha = 0.72f), 0.65f to bg.copy(alpha = 0.2f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.85f to bg.copy(alpha = 0.75f), 1f to bg)))
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 10.dp).widthIn(max = 620.dp)
        ) {
            if (item.type == "Episode" && item.seriesName != null) {
                Text(item.seriesName!!, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            HeroTitle(client, item)
            Spacer(Modifier.height(6.dp))
            val meta = listOfNotNull(
                if (item.type == "Episode") item.parentIndexNumber?.let { s -> item.indexNumber?.let { "S$s E$it" } } else item.year?.toString(),
                item.officialRating,
                item.runtimeMinutes?.let { "$it Min." },
                item.communityRating?.let { "★ %.1f".format(java.util.Locale.GERMANY, it) },
                item.genres.take(3).joinToString(" · ").ifBlank { null },
            ).joinToString("  ·  ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (item.played) Text("✓ Gesehen", style = MaterialTheme.typography.labelMedium, color = SunYellow)
            item.overview?.let {
                Text(
                    it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = 0.9f)
                )
            }
        }
    }
}
