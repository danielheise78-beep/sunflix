package com.example.sunflix.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Leuchtende Hauptfarbe eines Bildes (für die Farbstimmung der Detailseite). */
@Composable
fun rememberCoverColor(url: String?): Color? {
    val context = LocalContext.current
    val color by produceState<Color?>(null, url) {
        if (url == null) return@produceState
        value = runCatching {
            val result = SingletonImageLoader.get(context).execute(
                ImageRequest.Builder(context).data(url).allowHardware(false).size(160).build()
            )
            val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
            withContext(Dispatchers.Default) {
                val p = Palette.from(bitmap).maximumColorCount(16).generate()
                val swatch = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch
                swatch?.rgb?.let { Color(it) }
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

/**
 * Stummer Trailer im Hintergrund der Detailseite (wie bei Netflix) – nach 2 Sekunden,
 * nur wenn auf dem Server ein lokaler Trailer liegt. Antippen schaltet den Ton ein.
 */
@OptIn(UnstableApi::class)
@Composable
fun TrailerBackdrop(client: EmbyClient, item: EmbyItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!Settings(context).autoTrailer) return
    val trailers by rememberLoad(item.id) { client.localTrailers(item.id) }
    val trailer = trailers.valueOrNull?.firstOrNull() ?: return
    var visible by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(true) }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(1200), label = "trailer")

    val player = remember(trailer.id) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.fromUri(client.directStreamUrl(trailer)))
            prepare()
        }
    }
    var started by remember(player) { mutableStateOf(false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> player.pause()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> if (started) player.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(player) {
        delay(2_000)
        started = true
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            player.play()
        }
        delay(600)
        visible = true
    }

    Box(modifier.alpha(alpha).clickable { muted = !muted; player.volume = if (muted) 0f else 1f }) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Text(
            if (muted) "🔇 Trailer" else "🔊",
            Modifier.align(Alignment.TopEnd).padding(10.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
