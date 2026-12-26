package com.example.sunflix.player

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.example.sunflix.data.CinemaVoice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 🍿 Kino-Vorfilm: roter Samtvorhang mit Raffung & Goldborte, warmer Bühnenspot, Gong und
 * vollständige Titel-Ansage – danach startet der Film. Jede Taste oder Tippen überspringt.
 */
class CinemaIntroActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_NEXT = "next"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_YEAR = "year"

        fun intent(context: Context, next: Intent, title: String, year: Int?): Intent =
            Intent(context, CinemaIntroActivity::class.java)
                .putExtra(EXTRA_NEXT, next)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_YEAR, year ?: 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private var tts: TextToSpeech? = null
    private val ttsReady = CompletableDeferred<Boolean>()
    private val ttsDone = CompletableDeferred<Unit>()
    private var gong: AudioTrack? = null
    private var clip: android.media.MediaPlayer? = null
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterFullscreen()
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val year = intent.getIntExtra(EXTRA_YEAR, 0).takeIf { it > 0 }
        val voiceEnabled = com.example.sunflix.data.Settings(this).cinemaVoice
        val speech = CinemaVoice.text(title)
        // Kinostimme vom Server schon während des Gongs holen; klappt das nicht, spricht die Systemstimme
        val recording = lifecycleScope.async { if (voiceEnabled) CinemaVoice.file(this@CinemaIntroActivity, speech) else null }

        if (voiceEnabled) {
            tts = TextToSpeech(this) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.let { t ->
                        t.language = Locale.GERMANY
                        runCatching {
                            t.voices?.filter { it.locale.language == "de" && !it.features.contains("notInstalled") }
                                ?.maxByOrNull { it.quality }?.let { t.voice = it }
                        }
                        t.setSpeechRate(0.90f)
                        t.setPitch(0.80f)
                        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) { ttsDone.complete(Unit) }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) { ttsDone.complete(Unit) }
                            override fun onError(utteranceId: String?, errorCode: Int) { ttsDone.complete(Unit) }
                            override fun onStop(utteranceId: String?, interrupted: Boolean) { ttsDone.complete(Unit) }
                        })
                    }
                    ttsReady.complete(true)
                } else {
                    ttsReady.complete(false)
                    ttsDone.complete(Unit)
                }
            }
        } else {
            ttsReady.complete(false)
            ttsDone.complete(Unit)
        }

        setContent {
            val curtain = remember { Animatable(0f) }   // 0 = geschlossen, 1 = gerafft geöffnet
            val spotlight = remember { Animatable(0f) } // Bühnenlicht hinter dem Vorhang
            val textAlpha = remember { Animatable(0f) }

            LaunchedEffect(Unit) {
                delay(450)
                playGong()
                launch { textAlpha.animateTo(1f, tween(1500, easing = FastOutSlowInEasing)) }
                delay(1400)

                val spoke = if (voiceEnabled && withTimeoutOrNull(6000L) { recording.await() }?.let { playRecording(it) } == true) true
                else if (voiceEnabled) {
                    val ready = withTimeoutOrNull(2000L) { ttsReady.await() } == true
                    if (ready) {
                        tts?.speak(speech, TextToSpeech.QUEUE_FLUSH, null, "intro") == TextToSpeech.SUCCESS
                    } else false
                } else false

                // Genug Zeit lassen, damit auch lange Filmtitel vollständig gelesen/ausgesprochen werden
                val minHoldMs = (4800L + title.length * 55L).coerceIn(5200L, 9500L)
                val waitMin = launch { delay(minHoldMs) }
                if (spoke) {
                    withTimeoutOrNull(18_000L) { ttsDone.await() }
                    delay(650)
                }
                waitMin.join()

                launch { textAlpha.animateTo(0f, tween(900, easing = FastOutSlowInEasing)) }
                launch { spotlight.animateTo(1f, tween(1600, easing = FastOutSlowInEasing)) }
                delay(400)
                curtain.animateTo(1f, tween(3000, easing = CubicBezierEasing(0.22f, 0.08f, 0.22f, 1.0f)))
                delay(450)
                startFilm()
            }

            Box(
                Modifier.fillMaxSize().background(Color(0xFF060203))
                    .clickable(remember { MutableInteractionSource() }, null) { startFilm() }
            ) {
                TheaterCurtainCanvas(
                    openProvider = { curtain.value },
                    spotlightProvider = { spotlight.value },
                    modifier = Modifier.fillMaxSize()
                )

                // Edle Titel-Präsentation vor dem Samtvorhang
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .graphicsLayer { alpha = textAlpha.value }
                        .widthIn(max = 860.dp)
                        .padding(horizontal = 40.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "☀  SUNFLIX KINO",
                        color = Color(0xFFFFE082),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 7.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.width(56.dp).height(1.dp).background(Color(0xFFD4AF37).copy(alpha = 0.65f)))
                        Text("✦", color = Color(0xFFD4AF37), fontSize = 14.sp)
                        Box(Modifier.width(56.dp).height(1.dp).background(Color(0xFFD4AF37).copy(alpha = 0.65f)))
                    }
                    Text(
                        "PRÄSENTIERT",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 5.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        title,
                        color = Color.White,
                        fontSize = if (title.length > 36) 36.sp else 46.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        lineHeight = if (title.length > 36) 44.sp else 54.sp,
                        style = TextStyle(
                            shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 4f), 18f)
                        )
                    )
                    year?.let {
                        Text(
                            "—  $it  —",
                            color = Color(0xFFFFE082).copy(alpha = 0.85f),
                            fontSize = 18.sp,
                            letterSpacing = 3.sp
                        )
                    }
                }

                Text(
                    "Tippen oder Taste drücken zum Überspringen",
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 22.dp)
                        .graphicsLayer { alpha = textAlpha.value * 0.45f },
                    color = Color.White,
                    fontSize = 12.sp,
                    letterSpacing = 1.sp
                )
            }
        }
    }

    /**
     * Zeichnet Bühnenlicht, zwei geraffte Samtvorhang-Hälften mit 3D-Falten und Goldborte
     * sowie eine geschwungene Samt-Blende (Pelmet) oben.
     */
    @androidx.compose.runtime.Composable
    private fun TheaterCurtainCanvas(
        openProvider: () -> Float,
        spotlightProvider: () -> Float,
        modifier: Modifier = Modifier,
    ) {
        val goldLight = Color(0xFFFFE082)
        val goldMid = Color(0xFFD4AF37)
        val goldDark = Color(0xFF7C5E10)
        val velvetDeep = Color(0xFF280205)
        val velvetDark = Color(0xFF53070D)
        val velvetMid = Color(0xFF8C1018)
        val velvetBright = Color(0xFFBA1E28)
        val stageBg = Color(0xFF070304)

        Canvas(modifier) {
            val w = size.width
            val h = size.height
            val open = openProvider().coerceIn(0f, 1f)
            val spot = spotlightProvider().coerceIn(0f, 1f)

            // 1. Dunkle Bühne + warmer golden-weißer Scheinwerfer beim Öffnen
            drawRect(stageBg)
            val spotAlpha = 0.14f + 0.42f * spot * (0.35f + 0.65f * open)
            drawRect(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFE599).copy(alpha = spotAlpha),
                        Color(0xFF8C4A12).copy(alpha = spotAlpha * 0.45f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.48f),
                    radius = w * (0.35f + 0.40f * open)
                )
            )
            // Dezente Bühnenboden-Spiegelung unten
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0xFFD4AF37).copy(alpha = 0.08f * open)),
                    startY = h * 0.85f,
                    endY = h
                )
            )

            // 2. Vorhanghälften: ziehen sich seitlich zurück und raffen sich dabei von 50% auf ~15% Breite
            val halfW = w * 0.5f
            val innerGap = halfW * (open * 0.94f)
            val folds = 9

            for (side in intArrayOf(-1, 1)) {
                val outerX = if (side < 0) 0f else w
                val innerTopX = if (side < 0) halfW - innerGap else halfW + innerGap
                val curtainSpan = kotlin.math.abs(innerTopX - outerX)
                // Weicher Faltenwurf: unterer Teil schwingt beim Ziehen leicht nach
                val swing = (1f - open) * open * w * 0.028f * -side
                val innerBotX = innerTopX + swing

                // Jede Falte im gerafften Vorhang zeichnen
                val foldBotW = kotlin.math.abs(innerBotX - outerX) / folds
                for (f in 0 until folds) {
                    val t0 = f.toFloat() / folds
                    val t1 = (f + 1).toFloat() / folds
                    // Äußere Falten zum Rand hin minimal schmaler für natürliche Raffung
                    val xTop0 = if (side < 0) outerX + t0 * curtainSpan else outerX - t0 * curtainSpan
                    val xTop1 = if (side < 0) outerX + t1 * curtainSpan else outerX - t1 * curtainSpan
                    val xBot0 = if (side < 0) outerX + t0 * (folds * foldBotW) else outerX - t0 * (folds * foldBotW)
                    val xBot1 = if (side < 0) outerX + t1 * (folds * foldBotW) else outerX - t1 * (folds * foldBotW)

                    val leftTop = minOf(xTop0, xTop1)
                    val rightTop = maxOf(xTop0, xTop1)
                    val leftBot = minOf(xBot0, xBot1)
                    val rightBot = maxOf(xBot0, xBot1)

                    // Lichtabfall: zur Bühnenmitte hin wärmer beleuchtet
                    val centerLit = 0.55f + 0.45f * t0
                    val highlight = velvetBright.copy(alpha = centerLit)
                    val mid = velvetMid.copy(alpha = 0.7f + 0.3f * centerLit)

                    val path = Path().apply {
                        moveTo(leftTop, 0f)
                        lineTo(rightTop + 0.8f, 0f)
                        lineTo(rightBot + 0.8f, h)
                        lineTo(leftBot, h)
                        close()
                    }
                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(
                            colors = listOf(velvetDeep, mid, highlight, velvetDark, velvetDeep),
                            startX = minOf(leftTop, leftBot),
                            endX = maxOf(rightTop, rightBot) + 1f
                        )
                    )
                }

                // Vertikaler Tiefen-Verlauf (oben & unten abgedunkelt)
                val panelLeft = minOf(outerX, innerTopX, innerBotX)
                val panelRight = maxOf(outerX, innerTopX, innerBotX)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.38f),
                        0.18f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f)
                    ),
                    topLeft = Offset(panelLeft, 0f),
                    size = Size(panelRight - panelLeft, h)
                )

                // Goldborte an der Innenkante des Vorhangs
                drawLine(
                    brush = Brush.verticalGradient(listOf(goldDark, goldLight, goldMid, goldDark)),
                    start = Offset(innerTopX, 0f),
                    end = Offset(innerBotX, h),
                    strokeWidth = (3.5f * density).coerceAtLeast(3f),
                    cap = StrokeCap.Round
                )

                // Goldsaum unten
                drawLine(
                    color = goldMid.copy(alpha = 0.7f),
                    start = Offset(outerX, h - 2.5f * density),
                    end = Offset(innerBotX, h - 2.5f * density),
                    strokeWidth = 3f * density
                )
            }

            // 3. Geschwungene Samt-Blende (Pelmet/Valance) oben mit Goldborte
            val swags = 7
            val swagW = w / swags
            val baseDrop = h * 0.075f
            val swagDepth = h * 0.045f
            val valancePath = Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, baseDrop)
                for (i in swags - 1 downTo 0) {
                    val sx = i * swagW
                    val cx = sx + swagW * 0.5f
                    quadraticTo(cx, baseDrop + swagDepth, sx, baseDrop)
                }
                close()
            }
            drawPath(
                path = valancePath,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF2B0306), Color(0xFF7B0C13), Color(0xFF470509)),
                    startY = 0f,
                    endY = baseDrop + swagDepth
                )
            )
            // Goldkante entlang der Bögen
            val trimPath = Path().apply {
                moveTo(0f, baseDrop)
                for (i in 0 until swags) {
                    val sx = i * swagW
                    val ex = (i + 1) * swagW
                    quadraticTo(sx + swagW * 0.5f, baseDrop + swagDepth, ex, baseDrop)
                }
            }
            drawPath(
                path = trimPath,
                brush = Brush.horizontalGradient(listOf(goldDark, goldLight, goldMid, goldLight, goldDark)),
                style = Stroke(width = 2.5f * density)
            )

            // Sanfte Kino-Vignette am Rand (wenn offen, rahmt sie das Bild edel ein)
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = maxOf(w, h) * 0.72f
                )
            )
        }
    }

    /** Gong: mehrere abklingende Töne, im Hintergrund berechnet (keine Audiodatei nötig). */
    private suspend fun playGong() {
        runCatching {
            val rate = 44_100
            val seconds = 3.6
            val n = (rate * seconds).toInt()
            val pcm = withContext(Dispatchers.Default) {
                val partials = listOf(98.0 to 1.0, 196.0 to 0.6, 293.7 to 0.35, 392.0 to 0.22, 587.3 to 0.12)
                ShortArray(n) { i ->
                    val t = i.toDouble() / rate
                    val attack = (t / 0.012).coerceAtMost(1.0)
                    var v = 0.0
                    partials.forEachIndexed { k, (f, a) -> v += a * exp(-t * (0.78 + k * 0.52)) * sin(2 * PI * f * t * (1 + 0.0008 * sin(2 * PI * 3 * t))) }
                    (v * attack * 0.32 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
                }
            }
            if (isFinishing || isDestroyed) return
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(n * 2)
                .build()
            track.write(pcm, 0, n)
            track.play()
            gong = track
        }
    }

    /** Spielt die Kinostimme ab; das Ende meldet [ttsDone] wie bei der Systemstimme. */
    private fun playRecording(file: java.io.File): Boolean {
        if (started || isDestroyed) return false
        return runCatching {
            val p = android.media.MediaPlayer()
            clip = p
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            p.setOnCompletionListener { ttsDone.complete(Unit) }
            p.setOnErrorListener { _, _, _ -> ttsDone.complete(Unit); true }
            p.setDataSource(file.path)
            p.prepare()
            p.start()
        }.onFailure { clip?.release(); clip = null; file.delete() }.isSuccess
    }

    private fun startFilm() {
        if (started) return
        started = true
        runCatching { clip?.stop() }
        runCatching { tts?.stop() }
        val next: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_NEXT, Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_NEXT)
        next?.let { runCatching { startActivity(it) } }
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** Fernbedienung: jede Taste überspringt (Zurück bricht ab, Lautstärketasten bleiben frei). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_UP) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) { started = true; finish(); return true }
            startFilm()
            return true
        }
        return true
    }

    override fun onDestroy() {
        ttsReady.complete(false)
        ttsDone.complete(Unit)
        runCatching { tts?.stop(); tts?.shutdown() }
        runCatching { clip?.release() }
        runCatching { gong?.stop(); gong?.release() }
        super.onDestroy()
    }
}
