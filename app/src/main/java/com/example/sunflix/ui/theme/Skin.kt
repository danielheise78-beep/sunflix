package com.example.sunflix.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.util.Calendar

/** Ein Erscheinungsbild der App. */
data class Skin(
    val id: String,
    val label: String,
    val primary: Color,
    val onPrimary: Color,
    val highlight: Color,
    val secondary: Color,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val muted: Color,
    val logoSymbol: String,
    val logoFirst: String,
    val logoSecond: String,
    val effect: Effect = Effect.None,
    /** „Glas“-Look: dunkle, durchscheinende Knöpfe/Plaketten mit dünnem grauen Rand */
    val glass: Boolean = false,
    /** Farbe des Fokus-Rahmens (Fernbedienung); null = Standard */
    val focus: Color? = null,
    /** „Kristall“: schwebende Glas-Leisten, Liniensymbole, große Titel und neue Kacheln */
    val crystal: Boolean = false,
) {
    /** Bei Themen-Skins wird „Sun“ im Logo in der Hauptfarbe gezeigt. */
    val themed: Boolean get() = effect != Effect.None
}

/** Animierter Effekt eines Skins. */
enum class Effect { None, Snow, Fireworks, Curtain, Party }

object Skins {
    val Standard = Skin(
        id = "standard",
        label = "Sunflix (Standard)",
        primary = Color(0xFFFFB627),
        onPrimary = Color(0xFF101013),
        highlight = Color(0xFFFFB627),
        secondary = Color(0xFFFF8A00),
        background = Color(0xFF101013),   // fast schwarz wie Emby
        surface = Color(0xFF1B1B20),
        surfaceHigh = Color(0xFF27272E),
        muted = Color(0xFFB3B3BD),
        logoSymbol = "☀",
        logoFirst = "Sun",
        logoSecond = "flix",
    )

    val Christmas = Skin(
        id = "christmas",
        label = "🎄 Weihnachten",
        primary = Color(0xFFD32F2F),      // Weihnachtsrot
        onPrimary = Color.White,
        highlight = Color(0xFFFFD54F),    // Gold
        secondary = Color(0xFF43A047),    // Tannengrün
        background = Color(0xFF0C1C15),   // dunkles Tannengrün
        surface = Color(0xFF15302A),
        surfaceHigh = Color(0xFF1E4136),
        muted = Color(0xFFC8D8CF),
        logoSymbol = "🎄",
        logoFirst = "Sun",
        logoSecond = "flix",
        effect = Effect.Snow,
    )

    val Cinema = Skin(
        id = "cinema",
        label = "🎬 Kino",
        primary = Color(0xFFC62828),      // Samtrot
        onPrimary = Color.White,
        highlight = Color(0xFFFFC94D),    // Messing/Gold
        secondary = Color(0xFFFFC94D),
        background = Color(0xFF120607),   // dunkler Kinosaal
        surface = Color(0xFF2A0D10),
        surfaceHigh = Color(0xFF3D1418),
        muted = Color(0xFFE0C9C9),
        logoSymbol = "🎬",
        logoFirst = "Sun",
        logoSecond = "flix",
        effect = Effect.Curtain,
    )

    val NewYear = Skin(
        id = "newyear",
        label = "🎆 Silvester",
        primary = Color(0xFFFFD54F),      // Sekt-Gold
        onPrimary = Color(0xFF0A0A1F),
        highlight = Color(0xFFFFD54F),
        secondary = Color(0xFFFF4FA3),    // Feuerwerk-Pink
        background = Color(0xFF0A0A1F),   // Nachthimmel
        surface = Color(0xFF15153A),
        surfaceHigh = Color(0xFF22224F),
        muted = Color(0xFFCFCFE8),
        logoSymbol = "🎆",
        logoFirst = "Sun",
        logoSecond = "flix",
        effect = Effect.Fireworks,
    )

    /** Völlig verrückt: Farben wechseln ständig durch den Regenbogen, Emojis schweben durchs Bild. */
    val Party = Skin(
        id = "party",
        label = "🦄 Einhorn-Disco (verrückt!)",
        primary = Color(0xFFFF4FD8),
        onPrimary = Color.White,
        highlight = Color(0xFF7CFFCB),
        secondary = Color(0xFFFFE14F),
        background = Color(0xFF1A0730),
        surface = Color(0xFF2A0B4A),
        surfaceHigh = Color(0xFF3B1265),
        muted = Color(0xFFE6D6FF),
        logoSymbol = "🦄",
        logoFirst = "Fun",
        logoSecond = "flix!",
        effect = Effect.Party,
    )

    /** Fester Skin im Kinder-Modus – bunt und freundlich. */
    val Kids = Skin(
        id = "kids",
        label = "🧸 Kinder",
        primary = Color(0xFFFFCA28),
        onPrimary = Color(0xFF0D2B4E),
        highlight = Color(0xFF7CFF6B),
        secondary = Color(0xFFFF7EB6),
        background = Color(0xFF0D2B4E),
        surface = Color(0xFF16406E),
        surfaceHigh = Color(0xFF1F5288),
        muted = Color(0xFFD6E8FF),
        logoSymbol = "🧸",
        logoFirst = "Sun",
        logoSecond = "flix Kids",
        effect = Effect.None,
    )

    /** „Modern“: kühles Dunkel, blaue Akzente, Glas-Plaketten und schmaler blauer Fokus-Rahmen. */
    val Modern = Skin(
        id = "modern",
        label = "✦ Modern",
        primary = Color(0xFF3D8BFF),      // Blau
        onPrimary = Color.White,
        highlight = Color(0xFF6AA8FF),
        secondary = Color(0xFF3D8BFF),
        background = Color(0xFF0B0D12),   // fast schwarz, leicht kühl
        surface = Color(0xFF151922),
        surfaceHigh = Color(0xFF1F2430),
        muted = Color(0xFFA6AEBF),
        logoSymbol = "✦",
        logoFirst = "Sun",
        logoSecond = "flix",
        glass = true,
        focus = Color(0xFF3D8BFF),
    )

    /** „Kristall“: schwarzer Hintergrund, Milchglas, Weiß als Akzent – ruhig und aufgeräumt. */
    val Crystal = Skin(
        id = "crystal",
        label = "◈ Kristall (Glas-Look)",
        primary = Color.White,
        onPrimary = Color(0xFF0B0B0D),
        highlight = Color(0xFFE9E9EF),
        secondary = Color(0xFF8AB4FF),
        background = Color(0xFF000000),
        surface = Color(0xFF17171A),
        surfaceHigh = Color(0xFF27272B),
        muted = Color(0xFFA2A2AB),
        logoSymbol = "",
        logoFirst = "Sun",
        logoSecond = "flix",
        glass = true,
        focus = Color.White,
        crystal = true,
    )

    val all = listOf(Standard, Crystal, Modern, Cinema, Christmas, NewYear, Party)

    /** "auto" = Weihnachten vom 1. Dezember bis 6. Januar, sonst Standard. */
    fun resolve(setting: String): Skin = when (setting) {
        "auto" -> if (isChristmasSeason()) Christmas else Standard
        else -> all.firstOrNull { it.id == setting } ?: Standard
    }

    private fun isChristmasSeason(): Boolean {
        val c = Calendar.getInstance()
        val month = c.get(Calendar.MONTH)
        val day = c.get(Calendar.DAY_OF_MONTH)
        return month == Calendar.DECEMBER || (month == Calendar.JANUARY && day <= 6)
    }
}

/** Aktuell gewählter Skin – Änderungen in den Einstellungen wirken sofort. */
object SkinState {
    var setting by mutableStateOf("auto")
    val current: Skin get() = Skins.resolve(setting)
}

val LocalSkin = compositionLocalOf { Skins.Standard }
