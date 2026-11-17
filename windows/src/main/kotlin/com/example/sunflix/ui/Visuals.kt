package com.example.sunflix.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import com.example.sunflix.player.VideoFrames
import com.example.sunflix.player.VlcEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Leuchtende Hauptfarbe eines Bildes (Windows: eigene kleine Farbanalyse). */
@Composable
fun rememberCoverColor(url: String?): Color? {
    val color by produceState<Color?>(null, url) {
        if (url == null) return@produceState
        value = runCatching {
            val ctx = PlatformContext.INSTANCE
            val result = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).size(96).build())
            val bmp = (result as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
            withContext(Dispatchers.Default) {
                // Farben nach Farbton bündeln, kräftige und helle Töne bevorzugen
                val buckets = HashMap<Int, FloatArray>()
                val hsv = FloatArray(3)
                for (y in 0 until bmp.height step 2) for (x in 0 until bmp.width step 2) {
                    val c = bmp.getColor(x, y)
                    val r = (c shr 16) and 0xff; val g = (c shr 8) and 0xff; val b = c and 0xff
                    java.awt.Color.RGBtoHSB(r, g, b, hsv)
                    if (hsv[1] < 0.35f || hsv[2] < 0.35f) continue
                    val key = (hsv[0] * 18).toInt()
                    val w = hsv[1] * hsv[2]
                    val acc = buckets.getOrPut(key) { FloatArray(4) }
                    acc[0] += r * w; acc[1] += g * w; acc[2] += b * w; acc[3] += w
                }
                val best = buckets.values.maxByOrNull { it[3] } ?: return@withContext null
                Color(best[0] / best[3] / 255f, best[1] / best[3] / 255f, best[2] / best[3] / 255f)
            }
        }.getOrNull()
    }
    return color
}

/** Wendet die Cover-Farbe als Akzentfarbe auf den Inhalt an (Knöpfe, Hervorhebungen). */
@Composable
fun CoverTinted(color: Color?, content: @Composable () -> Unit) {
    if (color == null) { content(); return }
    val scheme = MaterialTheme.colorScheme.copy(
        primary = color,
        onPrimary = if (color.luminance() > 0.5f) Color.Black else Color.White,
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, content = content)
}


/** Stummer Trailer im Hintergrund der Detailseite (eingebaute VLC-Engine). Klick schaltet den Ton ein. */
@Composable
fun TrailerBackdrop(client: EmbyClient, item: EmbyItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!Settings(context).autoTrailer) return
    val trailers by rememberLoad(item.id) { client.localTrailers(item.id) }
    val trailer = trailers.valueOrNull?.firstOrNull() ?: return
    val player = remember(trailer.id) { VlcEngine.newPlayer() } ?: return
    val frames = remember(trailer.id) { VideoFrames() }
    var visible by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(true) }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(1200), label = "trailer")

    DisposableEffect(player) {
        player.videoSurface().set(frames.surface)
        onDispose { Thread { runCatching { player.controls().stop(); player.release() } }.start() }
    }
    LaunchedEffect(player) {
        delay(2_000)
        player.media().play(client.directStreamUrl(trailer), ":input-repeat=65535", ":no-sub-autodetect-file")
        delay(400)
        player.audio().setMute(true)
        delay(800)
        visible = true
    }
    Box(modifier.alpha(alpha).clickable { muted = !muted; player.audio().setMute(muted) }) {
        frames.frame?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Text(
            if (muted) "🔇 Trailer" else "🔊",
            Modifier.align(Alignment.TopEnd).padding(10.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
