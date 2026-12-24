package com.example.sunflix.ui

import androidx.compose.foundation.border

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.ui.focus.onFocusChanged

import androidx.compose.ui.focus.focusRequester

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.Night

/** Fenstergröße in (skalierten) dp. */
@Composable
fun windowSizeDp(): Pair<Dp, Dp> {
    val d = LocalDensity.current
    val s = LocalWindowInfo.current.containerSize
    return with(d) { s.width.toDp() to s.height.toDp() }
}

/** Querformat mit genug Platz → Emby-artiges Layout mit Infos über dem Hintergrundbild. */
@Composable
fun isWideLayout(): Boolean {
    val (w, h) = windowSizeDp()
    return w >= 600.dp && w > h
}

/**
 * Kopfbereich der Detailseiten im Stil von Emby: Hintergrundbild rechts, links weich ausgeblendet,
 * Titel/Infos/Knöpfe davor. Auf dem Handy im Hochformat: Bild oben, Infos darunter.
 */
@Composable
fun DetailHero(client: EmbyClient, item: EmbyItem, content: @Composable ColumnScope.() -> Unit) {
    val (_, screenH) = windowSizeDp()
    val wide = isWideLayout()
    val widthPx = LocalWindowInfo.current.containerSize.width
    val tv = isTvDevice()
    val bg = Night
    val maxH = when {
        tv || widthPx >= 2400 -> 1440
        wide -> 1080
        else -> 720
    }
    val backdrop = item.backdropImage?.let { (type, id, tag) -> client.imageUrl(id, tag, type, maxH) }
    if (wide) {
        Box(Modifier.fillMaxWidth().heightIn(min = screenH * 0.66f)) {
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(0.72f).align(Alignment.TopEnd)) {
                    if (backdrop != null) AsyncImage(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    TrailerBackdrop(client, item, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                        0f to bg, 0.25f to bg.copy(alpha = 0.86f), 0.55f to bg.copy(alpha = 0.35f), 1f to Color.Transparent)))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0.5f to Color.Transparent, 0.85f to bg.copy(alpha = 0.7f), 1f to bg)))
                }
            }
            Column(
                Modifier.align(Alignment.BottomStart)
                    .padding(start = 40.dp, end = 24.dp, top = 64.dp, bottom = 8.dp)
                    .widthIn(max = if (tv) 780.dp else 640.dp),
                content = content
            )
        }
    } else {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                if (backdrop != null) AsyncImage(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                TrailerBackdrop(client, item, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to bg)))
            }
            Column(Modifier.padding(horizontal = 16.dp), content = content)
        }
    }
}

/** Logo (falls vorhanden) oder Titel. */
@Composable
fun HeroTitle(client: EmbyClient, item: EmbyItem, logoOwner: Pair<String, String?>? = null) {
    val tv = isTvDevice()
    val (ownerId, logo) = logoOwner ?: (item.id to item.logoTag)
    if (logo != null) AsyncImage(
        client.imageUrl(ownerId, logo, "Logo", maxHeight = if (tv) 400 else 200), item.name,
        Modifier.height(if (tv) 62.dp else 54.dp).widthIn(max = if (tv) 360.dp else 300.dp),
        contentScale = ContentScale.Fit, alignment = Alignment.CenterStart
    ) else Text(
        item.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        maxLines = 2, overflow = TextOverflow.Ellipsis
    )
}

/** „Mehr“: hält alles außer Abspielen/Fortsetzen zurück, bis man es braucht. */
@Composable
fun MoreButton(open: Boolean, onToggle: () -> Unit) =
    PillButton(if (isCrystal) (if (open) "Weniger" else "Mehr") else if (open) "▲ Weniger" else "▼ Mehr", onToggle, glyph = if (isCrystal) (if (open) Glyph.Up else Glyph.Down) else null)

/** Die Aktionen hinter „Mehr“, klappen unter den Hauptknöpfen auf. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MorePanel(open: Boolean, content: @Composable () -> Unit) {
    if (!open) return
    val shape = RoundedCornerShape(16.dp)
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(top = 10.dp).clip(shape).background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.09f), shape).padding(12.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Kompakter Knopf wie in Emby. Fernbedienung: fokussiert weiß mit dunkler Schrift. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    /** Liniensymbol vor dem Text (nur Skin „Kristall“) */
    glyph: Glyph? = null,
) {
    val crystal = isCrystal
    val (leading, shownText) = if (crystal && glyph == null) crystalLabel(text) else glyph to text
    val shape = if (crystal) CircleShape else RoundedCornerShape(10.dp)
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.06f else 1f, label = "pill")
    val skin = com.example.sunflix.ui.theme.SkinState.current
    // „Modern“: dunkles Glas mit dünnem grauen Rand, Fokus = blauer Rahmen; sonst edles Satin-Glas
    val bg = when {
        crystal -> if (focused || primary) Color.White else Color.White.copy(alpha = 0.14f)
        skin.glass && focused -> if (primary) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.22f)
        focused -> Color.White
        primary -> MaterialTheme.colorScheme.primary
        skin.glass -> Color.Black.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.86f)
    }
    val fg = when {
        crystal -> if (focused || primary) Color(0xFF0B0B0D) else Color.White
        skin.glass -> Color.White
        focused -> Color(0xFF101013)
        primary -> MaterialTheme.colorScheme.onPrimary
        else -> Color.White.copy(alpha = 0.94f)
    }
    val borderColor = when {
        crystal -> if (focused) Color.White else Color.White.copy(alpha = 0.10f)
        skin.glass && focused -> skin.focus ?: Color.White
        focused -> skin.focus ?: Color.White
        primary -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        skin.glass -> Color.White.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    Box(
        modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val label = @Composable {
            Text(
                shownText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (crystal) FontWeight.SemiBold else if (primary || focused || skin.glass) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1
            )
        }
        if (leading != null && crystal) Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(leading, fg, 18.dp)
            Spacer(Modifier.width(8.dp))
            label()
        } else label()
    }
}

/** Kleiner runder Zurück-Knopf über dem Bild. */
@Composable
fun BackOverlay(onBack: () -> Unit) {
    if (isCrystal) {
        GlassIconButton(Glyph.Back, "Zurück", onBack, Modifier.statusBarsPadding().padding(14.dp))
        return
    }
    Box(
        Modifier.statusBarsPadding().padding(12.dp).size(36.dp).clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .tvFocus(CircleShape).clickable(onClick = onBack),
        contentAlignment = Alignment.Center
    ) { Text("←", color = Color.White, style = MaterialTheme.typography.titleMedium) }
}
