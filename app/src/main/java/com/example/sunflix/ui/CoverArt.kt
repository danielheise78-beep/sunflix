package com.example.sunflix.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.example.sunflix.data.EmbyItem

/**
 * 🖼 Cover-Gestaltung (inspiriert vom Emby-Plugin „CoverArt“, eigene Umsetzung in der App):
 * Hüllen-Look für Cover, TV-Rahmen für Folgen und Info-Plaketten (Auflösung, HDR, Ton, Untertitel, 3D)
 * in einer wählbaren Ecke. Die Original-Bilder bleiben unverändert – alles wird nur beim Anzeigen gezeichnet.
 */
object CoverArt {
    /** off = aus · plain = nur Plaketten · case = Hülle (Disc-Box) · glass = Glas-Kante · slim = schmale Hülle */
    var style by mutableStateOf("plain")
    /** TL, TR, BL, BR */
    var corner by mutableStateOf("BL")
    var showRes by mutableStateOf(true)
    var showHdr by mutableStateOf(true)
    var showAudio by mutableStateOf(true)
    var showSubs by mutableStateOf(false)
    var tvFrame by mutableStateOf(true)

    val STYLES = listOf("off" to "Aus", "plain" to "Nur Plaketten", "case" to "Hülle", "slim" to "Schmale Hülle", "glass" to "Glas")
    val CORNERS = listOf("TL" to "↖ oben links", "TR" to "↗ oben rechts", "BL" to "↙ unten links", "BR" to "↘ unten rechts")

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_coverart", Context.MODE_PRIVATE)

    fun load(c: Context) {
        val p = prefs(c)
        style = p.getString("style", "plain") ?: "plain"
        corner = p.getString("corner", "BL") ?: "BL"
        showRes = p.getBoolean("res", true)
        showHdr = p.getBoolean("hdr", true)
        showAudio = p.getBoolean("audio", true)
        showSubs = p.getBoolean("subs", false)
        tvFrame = p.getBoolean("tvFrame", true)
    }

    fun save(c: Context) = prefs(c).edit {
        putString("style", style); putString("corner", corner)
        putBoolean("res", showRes); putBoolean("hdr", showHdr); putBoolean("audio", showAudio)
        putBoolean("subs", showSubs); putBoolean("tvFrame", tvFrame)
    }

    /** Etikett oben auf der Hülle, je nach Auflösung. */
    fun caseLabel(item: EmbyItem): Pair<String, Color> = when {
        (item.videoHeight ?: 0) >= 1600 || (item.videoWidth ?: 0) >= 3200 -> "4K ULTRA HD" to Color(0xFF111111)
        (item.videoHeight ?: 0) >= 700 || (item.videoWidth ?: 0) >= 1280 -> "HD" to Color(0xFF1565C0)
        item.discLabel != null -> item.discLabel!!.uppercase() to Color(0xFF6A1B9A)
        (item.videoHeight ?: 0) > 0 -> "SD" to Color(0xFF555555)
        else -> "" to Color(0xFF1565C0)
    }

    fun badges(item: EmbyItem): List<String> = buildList {
        if (showRes) item.resLabel?.let { add(it) }
        if (showHdr) item.hdrLabel?.let { add(it) }
        if (showAudio) item.audioLabel?.let { add(it) }
        if (showSubs && item.hasSubtitles) add("UT")
        if (item.is3D) add("3D")
    }
}

/** Zeichnet Hülle/Rahmen und Plaketten über das Cover (innerhalb der Cover-Box). */
@Composable
fun BoxScope.CoverTreatment(item: EmbyItem, wide: Boolean, bottomInset: androidx.compose.ui.unit.Dp = 0.dp) {
    val style = CoverArt.style
    if (style == "off") return
    val video = item.type == "Movie" || item.type == "Episode" || item.type == "Video" || item.type == "MusicVideo"

    // --- Hülle / Rahmen ---
    if (!wide && video && (style == "case" || style == "slim")) {
        val (label, color) = CoverArt.caseLabel(item)
        val band = if (style == "slim") 0.07f else 0.1f
        Column(Modifier.matchParentSize()) {
            // Etikett-Leiste oben (wie bei einer Disc-Box)
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(band)
                    .background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.85f)))),
                contentAlignment = Alignment.Center
            ) {
                if (label.isNotBlank()) Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, maxLines = 1)
            }
        }
        // Rand der Hülle + Schatten am Rücken links
        Box(Modifier.matchParentSize().border(if (style == "slim") 2.dp else 4.dp, color.copy(alpha = 0.95f), RoundedCornerShape(8.dp)))
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxHeight().width(10.dp)
                .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)))
        )
        Gloss()
    } else if (style == "glass") {
        Box(
            Modifier.matchParentSize().border(
                3.dp,
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.7f), Color.White.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.5f))),
                RoundedCornerShape(8.dp)
            )
        )
        Gloss()
    }
    // TV-Rahmen für Folgen-Bilder
    if (wide && item.type == "Episode" && CoverArt.tvFrame && style != "plain") {
        Box(Modifier.matchParentSize().border(5.dp, Color(0xFF1B1B1F), RoundedCornerShape(8.dp)))
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).width(18.dp).height(2.dp)
                .background(Color(0xFFE53935), RoundedCornerShape(1.dp))
        )
    }

    // --- Plaketten ---
    val list = CoverArt.badges(item)
    if (list.isNotEmpty()) {
        val align = when (CoverArt.corner) {
            "TL" -> Alignment.TopStart; "TR" -> Alignment.TopEnd; "BR" -> Alignment.BottomEnd; else -> Alignment.BottomStart
        }
        val bottom = CoverArt.corner.startsWith("B")
        val top = !bottom && !wide && (style == "case" || style == "slim")
        Row(
            Modifier.align(align)
                .padding(start = 5.dp, end = 5.dp, top = if (top) 26.dp else 5.dp, bottom = if (bottom) 9.dp + bottomInset else 5.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val glass = com.example.sunflix.ui.theme.SkinState.current.glass
            list.take(3).forEach { b ->
                if (glass) Text(
                    // „Modern“: Plaketten aus dunklem Glas mit dünnem grauen Rand und fetter weißer Schrift
                    b,
                    Modifier.clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1
                ) else Text(
                    b,
                    Modifier.clip(RoundedCornerShape(3.dp))
                        .background(
                            when (b) {
                                "4K" -> Color(0xFFFFD23F)
                                "HDR", "HDR10", "HDR10+", "DV" -> Color(0xFF7E57C2)
                                "Atmos", "DTS:X", "7.1", "5.1" -> Color(0xFF00897B)
                                else -> Color.Black.copy(alpha = 0.72f)
                            }
                        )
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    color = if (b == "4K") Color(0xFF101013) else Color.White,
                    fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun BoxScope.Gloss() {
    // Leichter Glanz schräg über dem Cover
    Box(
        Modifier.matchParentSize().background(
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.16f),
                0.35f to Color.White.copy(alpha = 0.04f),
                0.36f to Color.Transparent,
                1f to Color.Transparent
            )
        )
    )
}
