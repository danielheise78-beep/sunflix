package com.example.sunflix.player

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 🍿 Kino-Vorfilm: roter Vorhang, Gong, Ansage „Sunflix Kino präsentiert …“ – danach startet der Film.
 * Jede Taste oder Tippen überspringt.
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
    private var gong: AudioTrack? = null
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val year = intent.getIntExtra(EXTRA_YEAR, 0).takeIf { it > 0 }

        // Ansage vorbereiten (startet, sobald die Sprachausgabe bereit ist)
        // Gesprochene Ansage nur, wenn eingeschaltet – dann mit der besten deutschen Stimme des Geräts
        if (com.example.sunflix.data.Settings(this).cinemaVoice) tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.let { t ->
                t.language = Locale.GERMANY
                runCatching {
                    t.voices?.filter { it.locale.language == "de" && !it.features.contains("notInstalled") }
                        ?.maxByOrNull { it.quality }?.let { t.voice = it }
                }
                t.setSpeechRate(0.92f)
                t.setPitch(0.9f)
            }
        }

        setContent {
            val curtain = remember { Animatable(0f) }    // 0 = zu, 1 = offen
            val text = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(400)
                playGong()
                launch { text.animateTo(1f, tween(1200)) }
                delay(1300)
                tts?.speak(
                    "Willkommen im Sunflix Kino. Heute zeigen wir: $title. Bitte schalten Sie Ihre Handys stumm. Viel Spaß!",
                    TextToSpeech.QUEUE_FLUSH, null, "intro"
                )
                delay(4200)
                launch { text.animateTo(0f, tween(700)) }
                curtain.animateTo(1f, tween(2200, easing = FastOutSlowInEasing))
                delay(300)
                startFilm()
            }

            BoxWithConstraints(
                Modifier.fillMaxSize().background(Color.Black)
                    .clickable(remember { MutableInteractionSource() }, null) { startFilm() }
            ) {
                val half = maxWidth / 2
                // Vorhang: zwei Hälften mit Falten, die zur Seite gleiten
                Row(Modifier.fillMaxSize()) {
                    CurtainHalf(Modifier.offset(x = -half * curtain.value).width(half).fillMaxHeight())
                    CurtainHalf(Modifier.offset(x = half * curtain.value).width(half).fillMaxHeight())
                }
                // Goldene Leiste oben
                Box(
                    Modifier.fillMaxSize().padding(bottom = maxHeight * 0.88f)
                        .background(Brush.verticalGradient(listOf(Color(0xFF6B0F12), Color(0xFF3A0508))))
                )
                Column(
                    Modifier.align(Alignment.Center).alpha(text.value).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("☀ SUNFLIX KINO", color = Color(0xFFFFD23F), fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
                    Text("präsentiert", color = Color.White.copy(alpha = 0.85f), fontSize = 18.sp)
                    Text(
                        title, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, lineHeight = 50.sp
                    )
                    year?.let { Text("$it", color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp) }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun CurtainHalf(modifier: Modifier) {
        // Samtrote Falten aus einem wiederholten Verlauf
        val folds = (0 until 8).flatMap { listOf(Color(0xFF8E1116), Color(0xFFB81D24), Color(0xFF5E080C)) }
        Box(modifier) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(folds)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)))))
        }
    }

    /** Gong: mehrere abklingende Töne, im Gerät erzeugt (keine Audiodatei nötig). */
    private fun playGong() {
        runCatching {
            val rate = 44_100
            val seconds = 3.2
            val n = (rate * seconds).toInt()
            val partials = listOf(110.0 to 1.0, 220.0 to 0.6, 293.7 to 0.35, 418.0 to 0.25, 659.0 to 0.12)
            val pcm = ShortArray(n) { i ->
                val t = i.toDouble() / rate
                val attack = (t / 0.01).coerceAtMost(1.0)
                var v = 0.0
                partials.forEachIndexed { k, (f, a) -> v += a * exp(-t * (0.9 + k * 0.6)) * sin(2 * PI * f * t * (1 + 0.0008 * sin(2 * PI * 3 * t))) }
                (v * attack * 0.32 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            }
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

    private fun startFilm() {
        if (started) return
        started = true
        val next: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_NEXT, Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_NEXT)
        next?.let { runCatching { startActivity(it) } }
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** Fernbedienung: jede Taste überspringt (Zurück bricht ab). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) { started = true; finish(); return true }
            startFilm()
            return true
        }
        return true
    }

    override fun onDestroy() {
        runCatching { tts?.stop(); tts?.shutdown() }
        runCatching { gong?.stop(); gong?.release() }
        super.onDestroy()
    }
}
