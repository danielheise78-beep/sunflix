package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Eine Quizfrage mit vier Antworten. */
data class QuizQuestion(val question: String, val answers: List<String>, val correct: Int, val explanation: String)

/** Ein Fundort der Szenen-Suche. */
/** Verstandene Sprachsuche */
data class VoiceIntent(
    val action: String,
    val index: Int?,
    val type: String? = null,
    val genres: List<String> = emptyList(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val person: String? = null,
    val maxMinutes: Int? = null,
    val minRating: Double? = null,
    val unwatched: Boolean = false,
    val sort: String? = null,
    val scene: String? = null,
    val externalTitle: String? = null,
    val query: String = "",
    val heading: String = "",
)

data class SceneHit(val positionMs: Long, val description: String, val confident: Boolean)

/** Thema für spezielle Serienfolgen-Suchen in der KI-Suche. */
enum class EpisodeTheme(val label: String, val pluralLabel: String) {
    Christmas("Weihnachtsfolge", "Weihnachtsfolgen"),
    Halloween("Halloweenfolge", "Halloweenfolgen"),
}

/** Ergebnis der KI: kurze Antwort + empfohlene Titel aus der eigenen Mediathek. */
data class AiResult(val answer: String, val items: List<EmbyItem>)

/**
 * KI-Empfehlungen über OpenRouter.
 * Die KI bekommt die eigene Mediathek als kompakte Liste und darf nur daraus wählen.
 */
class AiClient(private val apiKey: String, private val model: String, private val provider: String = "openrouter") {

    companion object {
        private const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
        private const val ANTHROPIC_ENDPOINT = "https://api.anthropic.com/v1/messages"

        /** Mit dem in den Einstellungen gewählten Anbieter (OpenRouter oder Claude). */
        fun from(settings: Settings) =
            if (ServerPlugin.aiReady) AiClient("server", ServerPlugin.info?.aiModel ?: "", "server")
            else AiClient(settings.aiKey, settings.aiActiveModel, settings.aiProvider)

        private val EPISODE_HINT_WORDS = listOf("folge", "episode", "serien", "serie", "special")
        private val MOVIE_HINT_WORDS = listOf("film", "movie", "kino")

        private val CHRISTMAS_STRONG = listOf(
            "weihnacht", "christmas", "xmas", "x-mas", "heiligabend", "nikolaus", "christkind",
            "bescherung", "santa", "advent", "tannenbaum", "christbaum", "frohes fest", "merry",
        )
        private val CHRISTMAS_SOFT = listOf(
            "winterfest", "mistelzweig", "mistletoe", "noel", "grinch", "scrooge", "rentier",
            "rudolph", "wunschzettel", "krippe",
        )
        private val HALLOWEEN_STRONG = listOf(
            "halloween", "treehouse of horror", "süßes oder saures", "trick or treat",
            "all hallows", "kostümparty", "kostümfest",
        )
        private val HALLOWEEN_SOFT = listOf(
            "kürbis", "pumpkin", "spuk", "geisterstunde", "vampir", "werwolf", "zombie",
            "gespenst", "hexe", "gruselhaus", "horrorhaus", "monsterparty",
        )

        /** Erkennt Anfragen nach Weihnachts- oder Halloweenfolgen über alle Serien hinweg. */
        fun detectEpisodeTheme(query: String): EpisodeTheme? {
            val q = query.lowercase().trim()
            val asksEpisode = EPISODE_HINT_WORDS.any { it in q }
            val asksMovie = MOVIE_HINT_WORDS.any { it in q }
            if (!asksEpisode && asksMovie) return null
            val hasXmas = listOf("weihnacht", "christmas", "xmas", "x-mas", "heiligabend", "advent", "nikolaus").any { it in q }
            val hasHalloween = listOf("halloween", "gruselfolge", "spukfolge", "treehouse of horror").any { it in q }
            return when {
                hasXmas && (asksEpisode || !asksMovie && (q == "weihnacht" || q == "weihnachten" || q == "christmas" || q == "xmas")) ->
                    EpisodeTheme.Christmas
                hasHalloween && (asksEpisode || !asksMovie) ->
                    EpisodeTheme.Halloween
                else -> null
            }
        }

        /** Filtert aus allen Serienfolgen die passenden Kandidaten (starke Treffer zuerst, bis max. 140). */
        fun filterThemeEpisodes(episodes: List<EmbyItem>, theme: EpisodeTheme, strongOnly: Boolean = false): List<EmbyItem> {
            val strongKeys = if (theme == EpisodeTheme.Christmas) CHRISTMAS_STRONG else HALLOWEEN_STRONG
            val softKeys = if (theme == EpisodeTheme.Christmas) CHRISTMAS_SOFT else HALLOWEEN_SOFT
            val strong = ArrayList<EmbyItem>()
            val soft = ArrayList<EmbyItem>()
            for (ep in episodes) {
                val haystack = "${ep.name} ${ep.overview.orEmpty()}".lowercase()
                if (strongKeys.any { it in haystack }) strong += ep
                else if (!strongOnly && softKeys.any { it in haystack }) soft += ep
            }
            if (strongOnly) return strong
            return (strong + soft).take(140)
        }

        private val SYSTEM_PROMPT = """
            Du bist der Filmberater der Mediathek-App „Sunflix“.
            Du bekommst die vollständige Liste der Filme und Serien, die der Nutzer besitzt.
            Format pro Zeile: Nr|Titel (Jahr)|Typ|Genres|Laufzeit|Bewertung
            Empfiehl passend zur Anfrage bis zu 12 Titel – AUSSCHLIESSLICH aus dieser Liste.
            Nutze dein Wissen über die Titel (Handlung, Stimmung, Regie, Darsteller, Bekanntheit).
            Halte dich an Vorgaben wie Laufzeit, Jahrzehnt, Genre oder „Film“/„Serie“.
            Antworte NUR mit JSON, ohne weiteren Text:
            {"antwort": "1–2 freundliche Sätze auf Deutsch, warum diese Auswahl passt", "nr": [Nummern, beste zuerst]}
            Wenn nichts passt: {"antwort": "kurze Erklärung", "nr": []}
        """.trimIndent()
    }

    suspend fun recommend(query: String, catalog: List<EmbyItem>): AiResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        if (catalog.isEmpty()) throw EmbyException("Deine Mediathek ist leer")

        val listing = catalog.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.4)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
                    .put(JSONObject().put("role", "user").put("content", "MEDIATHEK:\n$listing\n\nANFRAGE: $query"))
            )

        val content = post(body)
        val json = extractJson(content)
        val numbers = json.optJSONArray("nr") ?: JSONArray()
        val items = (0 until numbers.length())
            .mapNotNull { numbers.optInt(it, -1).takeIf { n -> n in catalog.indices } }
            .distinct()
            .map { catalog[it] }
        AiResult(json.optString("antwort", "").ifBlank { "Hier sind meine Vorschläge:" }, items)
    }

    /** Wählt und sortiert aus den gefundenen Serienfolgen echte Themen-Folgen (z. B. Weihnachts-/Halloweenfolgen). */
    suspend fun recommendEpisodes(
        query: String,
        theme: EpisodeTheme,
        candidates: List<EmbyItem>,
    ): AiResult = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) {
            return@withContext AiResult("In deinen Serien wurden keine ${theme.pluralLabel} gefunden.", emptyList())
        }
        val strongFallback = filterThemeEpisodes(candidates, theme, strongOnly = true).ifEmpty { candidates.take(40) }
        if (apiKey.isBlank()) {
            return@withContext AiResult(
                "${strongFallback.size} ${theme.pluralLabel} über alle Serien gefunden:",
                strongFallback
            )
        }
        val listing = candidates.mapIndexed { i, ep ->
            val tag = if (ep.parentIndexNumber != null && ep.indexNumber != null) "S${ep.parentIndexNumber}E${ep.indexNumber}" else ""
            val desc = ep.overview?.replace('\n', ' ')?.take(140)?.trim().orEmpty()
            "$i|${ep.seriesName ?: "Serie"}|$tag|${ep.name}|$desc"
        }.joinToString("\n")
        val system = """
            Du bist der Serien-Berater der Mediathek-App „Sunflix“.
            Der Nutzer sucht alle ${theme.pluralLabel} aus allen seinen Serien.
            Format pro Zeile: Nr|Serie|StaffelEpisode|Folgentitel|Kurzbeschreibung
            Wähle aus der Liste ALLE Episoden aus, die wirklich eine passende ${theme.label} sind (Titel oder Handlung passt zum Thema – keine Zufallsnennungen).
            Sortiere die besten/typischsten Treffer zuerst. Maximal 60 Treffer.
            Antworte NUR mit JSON, ohne weiteren Text:
            {"antwort": "Kurze, freundliche Zusammenfassung auf Deutsch (z. B. wie viele Folgen aus welchen Serien gefunden wurden)", "nr": [Nummern]}
        """.trimIndent()
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", "KANDIDATEN:\n$listing\n\nANFRAGE: $query"))
            )
        val picked = runCatching {
            val json = extractJson(post(body))
            val numbers = json.optJSONArray("nr") ?: JSONArray()
            val items = (0 until numbers.length())
                .mapNotNull { numbers.optInt(it, -1).takeIf { n -> n in candidates.indices } }
                .distinct()
                .map { candidates[it] }
            val answer = json.optString("antwort", "").ifBlank { "${items.size} ${theme.pluralLabel} gefunden:" }
            if (items.isNotEmpty() || strongFallback.isEmpty()) AiResult(answer, items) else null
        }.getOrNull()
        picked ?: AiResult(
            "${strongFallback.size} ${theme.pluralLabel} in deinen Serien gefunden:",
            strongFallback
        )
    }

    private fun describe(index: Int, item: EmbyItem): String = buildString {
        append(index).append('|').append(item.name)
        item.year?.let { append(" (").append(it).append(')') }
        append('|').append(if (item.type == "Series") "Serie" else "Film")
        append('|').append(item.genres.take(3).joinToString(","))
        append('|').append(item.runtimeMinutes?.let { "$it Min" } ?: "")
        append('|').append(item.communityRating?.let { "%.1f".format(java.util.Locale.US, it) } ?: "")
    }

    /** Szenen-Suche: findet in den Untertiteln die beschriebene Stelle. */
    suspend fun findScene(title: String, transcript: String, description: String): List<SceneHit> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
            val system = """
                Du hilfst, eine bestimmte Szene in einem Film oder einer Folge zu finden.
                Du bekommst die Untertitel mit Zeitstempeln [H:MM:SS].
                Finde die Stelle(n), die der Nutzer beschreibt. Nutze dazu die Dialoge und dein Wissen über
                den Titel. Bei Szenen ohne Dialog (Action, Musik, Stille) schätze die Zeit anhand der
                Dialoge davor und danach.
                Gib höchstens 3 Treffer an, den besten zuerst. Die Zeit soll kurz VOR dem Beginn der Szene liegen.
                Antworte NUR mit JSON:
                {"treffer": [{"zeit": "H:MM:SS", "beschreibung": "kurz, was dort passiert (Deutsch)", "sicher": true}],
                 "hinweis": "optional, z. B. wenn du unsicher bist"}
                Wenn die Szene nicht vorkommt: {"treffer": [], "hinweis": "kurze Erklärung"}
            """.trimIndent()
            val body = JSONObject()
                .put("model", model)
                .put("temperature", 0.2)
                .put(
                    "messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(
                            JSONObject().put("role", "user")
                                .put("content", "TITEL: $title\n\nUNTERTITEL:\n$transcript\n\nGESUCHTE SZENE: $description")
                        )
                )
            val json = extractJson(post(body))
            val arr = json.optJSONArray("treffer") ?: JSONArray()
            val hits = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ms = parseTime(o.optString("zeit")) ?: return@mapNotNull null
                SceneHit(ms, o.optString("beschreibung", ""), o.optBoolean("sicher", true))
            }
            if (hits.isEmpty()) throw EmbyException(json.optString("hinweis").ifBlank { "Szene nicht gefunden" })
            hits
        }

    /**
     * X-Ray: Welche Figuren sind zum Zeitpunkt vermutlich im Bild?
     * Grundlage sind NUR Dialoge + Besetzungsliste – keine Bildanalyse/Gesichtserkennung.
     */
    suspend fun charactersInScene(title: String, cast: String, dialogue: String, atTime: String): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext emptyList()
            val system = """
                Du hilfst bei einer X-Ray-Funktion für Filme. Der Zuschauer hat bei $atTime pausiert.
                Du bekommst die Besetzung (Rolle — Schauspieler) und die Untertitel rund um diese Stelle.
                Bestimme, welche Figuren zu diesem Zeitpunkt sehr wahrscheinlich in der Szene sind:
                wer spricht, wer angesprochen oder erwähnt wird und anwesend ist, plus dein Wissen über die Handlung.
                Nenne nur Figuren aus der Besetzungsliste, höchstens 6, die wichtigste zuerst.
                Antworte NUR mit JSON: {"figuren": [{"rolle": "Rollenname wie in der Liste", "grund": "sehr kurz, Deutsch"}]}
            """.trimIndent()
            val body = JSONObject()
                .put("model", model)
                .put("temperature", 0.2)
                .put(
                    "messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", "TITEL: $title\n\nBESETZUNG:\n$cast\n\nUNTERTITEL:\n$dialogue"))
                )
            val json = extractJson(post(body))
            val arr = json.optJSONArray("figuren") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val role = o.optString("rolle").ifBlank { return@mapNotNull null }
                role to o.optString("grund", "")
            }
        }

    /** TV-Sender planen: Name, Emoji, Beschreibung und Titel aus der Sammlung. */
    suspend fun planChannels(catalog: List<EmbyItem>): List<Pair<Triple<String, String, String>, List<EmbyItem>>> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel")
            val system = """
                Du bist Programmchef eines privaten Fernsehsenders. Du bekommst die Filme und Serien des Nutzers
                (Nr|Titel (Jahr)|Typ|Genres|Laufzeit|Bewertung).
                Entwirf 6 bis 8 abwechslungsreiche, kreative Themensender, z. B. „Horror-Nacht“, „80er-Kanal“,
                „Lach-TV“, „Weltraum-Sender“. Jeder Sender bekommt 10 bis 40 passende Titel AUS DER LISTE.
                Ein Titel darf in mehreren Sendern vorkommen. Nutze Serien gerne für Serien-Sender.
                Antworte NUR mit JSON:
                {"sender": [{"name": "kurzer Sendername", "emoji": "ein Emoji", "beschreibung": "ein kurzer Satz", "nr": [Nummern]}]}
            """.trimIndent()
            val listing = catalog.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
            val body = JSONObject()
                .put("model", model)
                .put("temperature", 0.7)
                .put(
                    "messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", "MEDIATHEK:\n$listing"))
                )
            val json = extractJson(post(body))
            val arr = json.optJSONArray("sender") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val nrs = o.optJSONArray("nr") ?: return@mapNotNull null
                val items = (0 until nrs.length()).mapNotNull { k -> catalog.getOrNull(nrs.optInt(k, -1)) }.distinctBy { it.id }
                if (items.isEmpty()) null
                else Triple(o.optString("name", "Sender ${i + 1}"), o.optString("emoji", "📺"), o.optString("beschreibung", "")) to items
            }.also { if (it.isEmpty()) throw EmbyException("Die KI hat keine Sender geliefert") }
        }

    /** Übersetzt Untertitelzeilen ins Deutsche – gleiche Anzahl und Reihenfolge. */
    suspend fun translateLines(title: String, lines: List<String>): List<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        val system = """
            Du übersetzt Filmuntertitel ins Deutsche. Natürlich, umgangssprachlich wie in einer guten Synchronfassung,
            kurz genug zum Mitlesen. Namen bleiben, Anrede passend (du/Sie) zum Kontext.
            Du bekommst ein JSON-Array mit Zeilen. Antworte NUR mit einem JSON-Array derselben Länge
            mit den übersetzten Zeilen in derselben Reihenfolge – nichts zusammenfassen, nichts weglassen.
        """.trimIndent()
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", "Film: $title\n" + JSONArray(lines).toString()))
            )
        val content = post(body)
        val start = content.indexOf('[')
        val end = content.lastIndexOf(']')
        if (start < 0 || end <= start) throw EmbyException("Übersetzung unlesbar")
        val arr = JSONArray(content.substring(start, end + 1))
        // Bei abweichender Länge: Original behalten, wo nichts zurückkam
        List(lines.size) { i -> arr.optString(i, "").ifBlank { lines[i] } }
    }

    /** Eine Filmreihe mit vorhandenen und fehlenden Teilen. */
    data class Franchise(val name: String, val owned: List<EmbyItem>, val missing: List<Pair<String, Int?>>)

    /** Lückenfinder: Welche Teile von Filmreihen fehlen in der Sammlung? */
    suspend fun findGaps(movies: List<EmbyItem>): List<Franchise> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        val system = """
            Du bist Filmexperte. Du bekommst die Filme einer privaten Sammlung (Nr|Titel (Jahr)|…).
            Finde Filmreihen (Fortsetzungen, Trilogien, Franchises wie Harry Potter, James Bond, Marvel-Reihen,
            Pixar-Fortsetzungen usw.), von denen mindestens ein Teil vorhanden ist, aber Teile FEHLEN.
            Zähle nur bereits erschienene Kinofilme der Hauptreihe (keine Kurzfilme, keine Serien, keine Ankündigungen).
            Vollständige Reihen weglassen. Höchstens 30 Reihen, die mit den meisten vorhandenen Teilen zuerst.
            Gib bei fehlenden Filmen den deutschen Titel (falls üblich) und das Erscheinungsjahr an.
            Antworte NUR mit JSON:
            {"reihen": [{"name": "Reihe", "vorhanden": [Nummern], "fehlend": [{"titel": "…", "jahr": 2004}]}]}
        """.trimIndent()
        val listing = movies.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.1)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", "SAMMLUNG:\n$listing"))
            )
        val json = extractJson(post(body))
        val arr = json.optJSONArray("reihen") ?: JSONArray()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val owned = o.optJSONArray("vorhanden")?.let { a -> (0 until a.length()).mapNotNull { movies.getOrNull(a.optInt(it, -1)) } }
                ?: emptyList()
            val missing = o.optJSONArray("fehlend")?.let { a ->
                (0 until a.length()).mapNotNull { k ->
                    val m = a.optJSONObject(k) ?: return@mapNotNull null
                    val t = m.optString("titel").ifBlank { return@mapNotNull null }
                    t to m.optInt("jahr", 0).takeIf { it > 1800 }
                }
            } ?: emptyList()
            // Sicherheitsnetz: was es schon gibt, ist keine Lücke
            val reallyMissing = missing.filter { (t, _) -> movies.none { it.name.equals(t, ignoreCase = true) } }
            if (owned.isEmpty() || reallyMissing.isEmpty()) null
            else Franchise(o.optString("name", "Reihe"), owned.distinctBy { it.id }, reallyMissing)
        }
    }

    /** Film-Quiz: 5 Fragen zur Handlung, erzeugt aus den Untertiteln. */
    /** 🎯 Film-Bingo: 30 kurze Ereignisse, die im Film vorkommen könnten – ohne Spoiler. */
    suspend fun bingo(title: String, info: String): List<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        val system = """
            Du erstellst Felder für ein lustiges Film-Bingo, das eine Familie beim gemeinsamen Schauen spielt.
            Schreibe genau 30 kurze Ereignisse (höchstens 6 Wörter), die in diesem Film bzw. dieser Folge passieren können:
            typische Momente des Genres, Eigenheiten der Figuren, Dinge im Bild, typische Situationen.
            Mische sichere und seltenere Ereignisse. KEINE Spoiler (kein Ende, keine Wendungen, keine Tode).
            Deutsch, locker und witzig.
            Antworte NUR mit den 30 Zeilen, eine pro Zeile, ohne Nummern, ohne Aufzählungszeichen, ohne Anführungszeichen.
        """.trimIndent()
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.9)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", "TITEL: $title\n$info"))
            )
        var last: Exception? = null
        repeat(2) {
            try {
                val text = post(body)
                // Zeilen säubern: Nummern, Spiegelstriche, Anführungszeichen, JSON-Reste entfernen
                val list = text.lines()
                    .map { it.trim().trimStart('-', '*', '•', '·', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }
                    .map { it.trim().trim('"', '„', '“', '”', ',', '[', ']', '{', '}').trim() }
                    .filter { it.length in 3..60 && !it.startsWith("felder", true) && !it.contains("```") }
                    .distinct()
                if (list.size >= 16) {
                    // Zu wenige? Mit allgemeinen Film-Momenten auffüllen
                    val filler = listOf("Jemand rennt", "Telefon klingelt", "Dramatische Musik", "Ein Kuss", "Jemand lügt",
                        "Auto-Szene", "Jemand isst", "Tür knallt", "Jemand flüstert", "Zeitlupe", "Jemand weint", "Explosion")
                    return@withContext (list + filler.filter { it !in list }).take(maxOf(24, list.size))
                }
                last = EmbyException("nur ${list.size} Felder")
            } catch (e: Exception) { last = e }
        }
        throw EmbyException("Die KI hat keine Bingo-Karte geliefert – bitte nochmal versuchen" + (last?.message?.let { " ($it)" } ?: ""))
    }

    suspend fun quiz(title: String, transcript: String, difficulty: String): List<QuizQuestion> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        val system = """
            Du erstellst ein unterhaltsames Quiz zu einem Film bzw. einer Folge, die der Nutzer gerade gesehen hat.
            Grundlage sind die Untertitel (Zeitstempel ignorieren) und dein Wissen über den Titel.
            Schwierigkeit: $difficulty.
            Erstelle genau 5 Fragen auf Deutsch: Handlung, Figuren, Zitate, Details. Jede Frage hat genau 4 Antworten,
            genau eine ist richtig, die falschen sind plausibel. Mische die Position der richtigen Antwort.
            Antworte NUR mit JSON:
            {"fragen": [{"frage": "…", "antworten": ["…","…","…","…"], "richtig": 0, "erklaerung": "kurz, warum"}]}
        """.trimIndent()
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.8)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    // Sehr lange Untertitel kürzen (Anfang, Mitte, Ende bleiben erhalten)
                    .put(JSONObject().put("role", "user").put("content", "TITEL: $title\n\nUNTERTITEL:\n${shorten(transcript, 120_000)}"))
            )
        // Bis zu zwei Versuche – falls die Antwort unbrauchbar ist
        var last: Exception? = null
        repeat(2) {
            try {
                val list = parseQuiz(extractJson(post(body)))
                if (list.isNotEmpty()) return@withContext list
            } catch (e: Exception) { last = e }
        }
        throw EmbyException("Die KI hat kein Quiz geliefert – bitte nochmal versuchen" + (last?.message?.let { " ($it)" } ?: ""))
    }

    private fun shorten(text: String, max: Int): String {
        if (text.length <= max) return text
        val part = max / 3
        val mid = text.length / 2
        return text.take(part) + "\n[…]\n" + text.substring(mid - part / 2, mid + part / 2) + "\n[…]\n" + text.takeLast(part)
    }

    /** Liest das Quiz tolerant: deutsche oder englische Schlüssel, richtige Antwort als Zahl, Buchstabe oder Text. */
    private fun parseQuiz(json: JSONObject): List<QuizQuestion> {
        val arr = json.optJSONArray("fragen") ?: json.optJSONArray("questions") ?: json.optJSONArray("quiz") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val a = o.optJSONArray("antworten") ?: o.optJSONArray("answers") ?: o.optJSONArray("optionen") ?: return@mapNotNull null
            val answers = List(a.length()) { idx ->
                a.optJSONObject(idx)?.let { it.optString("text", it.optString("antwort")) } ?: a.optString(idx)
            }.map { it.trim() }
            val raw = o.opt("richtig") ?: o.opt("correct") ?: o.opt("loesung")
            val correct = when (raw) {
                is Number -> raw.toInt()
                is String -> raw.trim().let { r ->
                    r.toIntOrNull()
                        ?: r.singleOrNull()?.uppercaseChar()?.let { c -> if (c in 'A'..'D') c - 'A' else null }
                        ?: answers.indexOfFirst { it.equals(r, ignoreCase = true) }
                }
                else -> -1
            }
            val question = o.optString("frage", o.optString("question"))
            if (question.isBlank() || answers.size < 2 || correct !in answers.indices) return@mapNotNull null
            QuizQuestion(question, answers, correct, o.optString("erklaerung", o.optString("explanation")))
        }
    }

    /** KI-Wunschliste: passende Titel, die in der Sammlung noch FEHLEN. (Titel, Jahr, Typ movie|tv, Grund) */
    /** KI-Wunschliste: Titel, die zum Wunsch passen und noch fehlen – plus TMDB-Stichwörter für viele weitere Treffer. */
    data class WishIdeas(val titles: List<Triple<Pair<String, Int?>, String, String>>, val keywords: List<String>, val onlyMovies: Boolean)

    suspend fun wishlist(wish: String, owned: List<EmbyItem>, count: Int = 40, exclude: List<String> = emptyList()): WishIdeas =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
            val system = """
                Du bist Filmexperte. Der Nutzer beschreibt, was ihm in seiner Sammlung fehlt oder worauf er Lust hat.
                Schlage bis zu $count passende, bereits erschienene Filme oder Serien vor, die NICHT in seiner Sammlung sind
                (Klassiker UND weniger bekannte Titel, verschiedene Jahrzehnte). Nutze bekannte Originaltitel oder übliche
                deutsche Titel, mit Erscheinungsjahr. Nenne außerdem 1–3 englische TMDB-Stichwörter zum Thema
                (z. B. „christmas“, „zombie“, „time travel“, „heist“), falls es ein klares Thema gibt, sonst eine leere Liste.
                Antworte NUR mit JSON:
                {"titel": [{"titel": "…", "jahr": 1984, "typ": "film" oder "serie", "grund": "sehr kurz, Deutsch"}],
                 "stichwoerter": ["…"], "nur_filme": true/false}
            """.trimIndent()
            val ownedList = owned.joinToString("\n") { "${it.name} (${it.year ?: "?"})" }
            val more = if (exclude.isEmpty()) "" else "\n\nSCHON VORGESCHLAGEN (nicht wiederholen):\n" + exclude.joinToString("\n")
            val body = JSONObject()
                .put("model", model)
                .put("temperature", 0.6)
                .put(
                    "messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", "SAMMLUNG:\n$ownedList$more\n\nWUNSCH: $wish"))
                )
            val json = extractJson(post(body))
            val arr = json.optJSONArray("titel") ?: JSONArray()
            val titles = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val t = o.optString("titel").ifBlank { return@mapNotNull null }
                val type = if (o.optString("typ").startsWith("s", ignoreCase = true)) "tv" else "movie"
                Triple(t to o.optInt("jahr", 0).takeIf { it > 1800 }, type, o.optString("grund"))
            }
            val kws = json.optJSONArray("stichwoerter")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty().filter { it.isNotBlank() }.take(3)
            WishIdeas(titles, kws, json.optBoolean("nur_filme", false))
        }

    /** KI-Sammlungen: sinnvolle Sammlungen aus der eigenen Mediathek (Name, Beschreibung, Titel in Reihenfolge). */
    suspend fun planCollections(catalog: List<EmbyItem>): List<Triple<String, String, List<EmbyItem>>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        val system = """
            Du bist Kurator einer privaten Filmsammlung (Nr|Titel (Jahr)|Typ|Genres|…).
            Schlage 6 bis 12 sinnvolle Sammlungen vor: Filmreihen in richtiger Reihenfolge (z. B. „Marvel in Story-Reihenfolge“,
            „Harry Potter“), Studios („Alle Pixar-Filme“), Anlässe („Weihnachtsfilme“, „Halloween“), Regisseure oder Themen.
            Jede Sammlung braucht mindestens 3 Titel AUS DER LISTE, in sinnvoller Reihenfolge.
            Antworte NUR mit JSON:
            {"sammlungen": [{"name": "…", "beschreibung": "ein kurzer Satz", "nr": [Nummern in Reihenfolge]}]}
        """.trimIndent()
        val listing = catalog.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.4)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", "MEDIATHEK:\n$listing"))
            )
        val json = extractJson(post(body))
        val arr = json.optJSONArray("sammlungen") ?: JSONArray()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val items = o.optJSONArray("nr")?.let { a -> (0 until a.length()).mapNotNull { catalog.getOrNull(a.optInt(it, -1)) } }
                ?.distinctBy { it.id } ?: emptyList()
            if (items.size < 3) null else Triple(o.optString("name"), o.optString("beschreibung"), items)
        }
    }

    /** Kleiner Helfer: Systemtext + Nutzertext → JSON-Antwort. */
    private suspend fun askJson(system: String, user: String, temperature: Double = 0.3): JSONObject = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
        val body = JSONObject()
            .put("model", model)
            .put("temperature", temperature)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", user))
            )
        extractJson(post(body))
    }

    /** Jahresrückblick: witzige „Film-Persönlichkeit“ (Titel, 2–3 Sätze). */
    suspend fun wrappedPersona(summary: String): Pair<String, String> {
        val o = askJson(
            "Du bist ein witziger, warmherziger Moderator eines Jahresrückblicks wie Spotify Wrapped, für eine Film-App. " +
                "Gib der Person anhand ihrer Sehgewohnheiten eine originelle Film-Persönlichkeit. Antworte auf Deutsch als JSON: " +
                "{\"titel\": \"Der/Die … (max. 6 Wörter)\", \"text\": \"2–3 kurze, liebevoll-freche Sätze, die konkrete Zahlen aufgreifen\"}",
            summary,
            temperature = 0.9
        )
        return o.optString("titel") to o.optString("text")
    }

    /** KI-Kapitel: 8–15 benannte Kapitel aus den Untertiteln. (Startzeit ms, Titel) */
    suspend fun chapters(title: String, transcript: String): List<Pair<Long, String>> {
        val json = askJson(
            """
            Teile den Film bzw. die Folge anhand der Untertitel (mit Zeitstempeln [H:MM:SS]) in 8 bis 15 Kapitel ein,
            wie auf einer DVD. Jedes Kapitel bekommt einen kurzen, spoilerarmen, deutschen Titel (2–5 Wörter),
            z. B. „Der Banküberfall“, „Flucht über die Dächer“. Das erste Kapitel beginnt bei 0:00:00.
            Antworte NUR mit JSON: {"kapitel": [{"zeit": "H:MM:SS", "titel": "…"}]}
            """.trimIndent(),
            "TITEL: $title\n\nUNTERTITEL:\n$transcript"
        )
        val arr = json.optJSONArray("kapitel") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val ms = parseTime(o.optString("zeit")) ?: return@mapNotNull null
            ms to o.optString("titel")
        }.sortedBy { it.first }
    }

    /**
     * Sprachbefehl verstehen: „Spiel den Film mit dem Hai“, „Nächste Folge von The Office“, „Zeig mir Komödien“.
     * Ergebnis: (aktion: abspielen|zeigen|suchen, Nummer in der Liste oder -1, Suchbegriff)
     */
    suspend fun voiceCommand(spoken: String, catalog: List<EmbyItem>): Triple<String, Int, String> {
        val listing = catalog.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
        val json = askJson(
            """
            Du steuerst eine Mediathek-App per Sprache. Du bekommst die Liste der Filme und Serien (Nr|Titel (Jahr)|Typ|…)
            und einen gesprochenen Befehl (Spracherkennung, kann Fehler enthalten).
            - Will der Nutzer etwas sehen/abspielen und es passt eindeutig ein Titel: {"aktion":"abspielen","nr":N}
            - Will er Infos zu einem bestimmten Titel: {"aktion":"zeigen","nr":N}
            - Sonst (allgemeine Wünsche, mehrere passende Titel): {"aktion":"suchen","suchbegriff":"kurzer Begriff für die Suche"}
            Nutze dein Filmwissen (z. B. „der Film mit dem Hai“ = Der weiße Hai). Bei Serien wird automatisch die nächste Folge gespielt.
            Antworte NUR mit JSON.
            """.trimIndent(),
            "LISTE:\n$listing\n\nBEFEHL: $spoken",
            temperature = 0.1,
        )
        val action = json.optString("aktion", "suchen")
        val nr = json.optInt("nr", -1).takeIf { it in catalog.indices } ?: -1
        return Triple(if (nr < 0 && action != "suchen") "suchen" else action, nr, json.optString("suchbegriff", spoken))
    }

    /** Sprachsuche: versteht natürliche Sätze und macht daraus eine Aktion oder einen Filter. */
    suspend fun voiceQuery(spoken: String, catalog: List<EmbyItem>, genres: List<String>): VoiceIntent {
        val listing = catalog.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
        val o = askJson(
            """
            Du bist die Sprachsuche einer Film-App. Du bekommst die Mediathek (Nr|Titel (Jahr)|Typ|Genres|Laufzeit|Bewertung),
            die vorhandenen Genres und einen gesprochenen Satz (Spracherkennung, kann Hör- und Schreibfehler enthalten –
            z. B. „Breaking Bät“ = Breaking Bad). Entscheide, was der Nutzer will, und antworte NUR mit JSON:
            {
              "aktion": "abspielen" | "zeigen" | "filtern" | "szene" | "anfragen" | "suchen",
              "nr": Nummer aus der Liste (bei abspielen/zeigen),
              "filter": {"typ": "Movie"|"Series"|"Episode"|"alle", "genres": [nur exakt aus der Genre-Liste],
                         "jahr_von": Zahl, "jahr_bis": Zahl, "person": "Schauspieler/Regie", "max_minuten": Zahl,
                         "min_bewertung": Zahl (0–10), "ungesehen": true/false, "sortierung": "bewertung"|"neu"|"jahr"|"zufall"|"name"},
              "szene": "Beschreibung der gesuchten Szene/des Zitats",
              "titel": "Titel, der NICHT in der Mediathek ist (zum Anfragen)",
              "suchbegriff": "kurzer Suchbegriff",
              "ueberschrift": "kurze deutsche Überschrift, z. B. Komödien aus den 90ern"
            }
            Regeln:
            - „spiel/starte/schau X (weiter)“ und X eindeutig in der Liste → abspielen
            - ein bestimmter Titel ohne Abspielwunsch → zeigen
            - Eigenschaften (Genre, Jahrzehnt, Schauspieler, Länge, Bewertung, ungesehen, „etwas Lustiges“) → filtern; nur gesetzte Felder angeben
            - „die Szene/Folge wo …“, Zitate → szene
            - Titel, den es nicht in der Liste gibt („ich will Dune 3 sehen“) → anfragen
            - sonst → suchen
            Nutze dein Filmwissen (z. B. „der Film mit dem Hai“ = Der weiße Hai, „Neunziger“ = 1990–1999).
            """.trimIndent(),
            "LISTE:\n$listing\n\nGENRES: ${genres.joinToString(", ")}\n\nBEFEHL: $spoken",
            temperature = 0.1,
        )
        val f = o.optJSONObject("filter")
        return VoiceIntent(
            action = o.optString("aktion", "suchen"),
            index = o.optInt("nr", -1).takeIf { it in catalog.indices },
            type = f?.optString("typ")?.takeIf { it in setOf("Movie", "Series", "Episode") },
            genres = f?.optJSONArray("genres")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty().filter { it in genres },
            yearFrom = f?.optInt("jahr_von", 0)?.takeIf { it > 1800 },
            yearTo = f?.optInt("jahr_bis", 0)?.takeIf { it > 1800 },
            person = f?.optString("person")?.takeIf { it.isNotBlank() },
            maxMinutes = f?.optInt("max_minuten", 0)?.takeIf { it > 0 },
            minRating = f?.optDouble("min_bewertung")?.takeIf { !it.isNaN() && it > 0 },
            unwatched = f?.optBoolean("ungesehen") ?: false,
            sort = f?.optString("sortierung")?.takeIf { it.isNotBlank() },
            scene = o.optString("szene").takeIf { it.isNotBlank() },
            externalTitle = o.optString("titel").takeIf { it.isNotBlank() },
            query = o.optString("suchbegriff").ifBlank { spoken },
            heading = o.optString("ueberschrift").ifBlank { spoken },
        )
    }

    /** Ein kurzer Absatz: Was war im Kino-Jahr X los? */
    suspend fun cinemaYear(year: Int): String = askJson(
        """
        Erzähle in 2–3 lockeren deutschen Sätzen, was im Kinojahr $year los war: die größten Hits, ein Oscar-Gewinner,
        ein besonderer Moment. Antworte NUR mit JSON: {"text": "…"}
        """.trimIndent(),
        "Jahr: $year", temperature = 0.6
    ).optString("text")

    /** Kandidat für die mediathekweite Szenen-Suche (bei Serien mit vermuteter Staffel/Folge). */
    data class SceneCandidate(val catalogIndex: Int, val season: Int?, val episode: Int?)

    /** Schritt 1 der globalen Szenen-Suche: In welchen Titeln kommt die Szene vermutlich vor? */
    suspend fun guessSceneTitles(description: String, catalog: List<EmbyItem>): List<SceneCandidate> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw EmbyException("Kein KI-Schlüssel – bitte in den Einstellungen eintragen")
            val system = """
                Du kennst sehr viele Filme und Serien. Der Nutzer beschreibt eine Szene oder ein Zitat.
                Du bekommst die Liste seiner Filme und Serien (Nr|Titel (Jahr)|Typ|Genres|Laufzeit|Bewertung).
                Nenne höchstens 3 Titel AUS DIESER LISTE, in denen die Szene am wahrscheinlichsten vorkommt,
                den wahrscheinlichsten zuerst. Bei Serien nenne, wenn möglich, Staffel und Folge.
                Antworte NUR mit JSON:
                {"kandidaten": [{"nr": 12, "staffel": null, "folge": null}], "hinweis": ""}
                Wenn du keinen passenden Titel kennst: {"kandidaten": [], "hinweis": "kurze Erklärung"}
            """.trimIndent()
            val listing = catalog.mapIndexed { i, item -> describe(i, item) }.joinToString("\n")
            val body = JSONObject()
                .put("model", model)
                .put("temperature", 0.2)
                .put(
                    "messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", "MEDIATHEK:\n$listing\n\nSZENE: $description"))
                )
            val json = extractJson(post(body))
            val arr = json.optJSONArray("kandidaten") ?: JSONArray()
            val result = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val nr = o.optInt("nr", -1).takeIf { it in catalog.indices } ?: return@mapNotNull null
                SceneCandidate(
                    nr,
                    if (o.isNull("staffel")) null else o.optInt("staffel", -1).takeIf { it >= 0 },
                    if (o.isNull("folge")) null else o.optInt("folge", -1).takeIf { it >= 0 },
                )
            }.distinctBy { it.catalogIndex }.take(3)
            if (result.isEmpty()) throw EmbyException(json.optString("hinweis").ifBlank { "Keinen passenden Titel gefunden" })
            result
        }

    private fun parseTime(text: String): Long? {
        val parts = text.trim().split(":").mapNotNull { it.trim().substringBefore(",").substringBefore(".").toIntOrNull() }
        if (parts.isEmpty() || parts.size > 3) return null
        val seconds = parts.fold(0L) { acc, v -> acc * 60 + v }
        return seconds * 1000
    }

    private fun post(body: JSONObject): String = when (provider) {
        "server" -> ServerPlugin.askBlocking(body)   // über das Sunflix-Plugin auf dem Emby-Server
        "anthropic" -> postAnthropic(body)
        else -> postOpenRouter(body)
    }

    /** Claude direkt über die Anthropic-API (Messages). */
    private fun postAnthropic(body: JSONObject): String {
        val msgs = body.optJSONArray("messages") ?: JSONArray()
        val system = StringBuilder()
        val out = JSONArray()
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            val role = m.optString("role")
            val content = m.opt("content")
            val text = if (content is JSONArray) {
                (0 until content.length()).joinToString("\n") { content.getJSONObject(it).optString("text") }
            } else content?.toString() ?: ""
            if (role == "system") { if (system.isNotEmpty()) system.append("\n\n"); system.append(text) }
            else out.put(JSONObject().put("role", if (role == "assistant") "assistant" else "user").put("content", text))
        }
        val req = JSONObject()
            .put("model", model)
            .put("max_tokens", 8192)
            .put("messages", cachedMessages(out))
            // Wenig „Nachdenken“: schneller und günstiger, reicht für Film-Aufgaben
            .put("output_config", JSONObject().put("effort", "low"))
        // Prompt-Caching: fester Systemtext wird bei Anthropic zwischengespeichert
        if (system.isNotEmpty()) req.put("system", JSONArray().put(cachedBlock(system.toString())))
        // Neuere Claude-Modelle lehnen „temperature“ ab – darum wird sie nicht mitgeschickt.

        val conn = URL(ANTHROPIC_ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 120_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-api-key", apiKey)
            conn.setRequestProperty("anthropic-version", "2023-06-01")
            conn.outputStream.use { it.write(req.toString().toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val serverMsg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrNull()
                throw EmbyException(
                    when {
                        code == 401 -> "Claude-Schlüssel ungültig"
                        serverMsg?.contains("credit", true) == true -> "Claude-Guthaben aufgebraucht – in der Anthropic Console aufladen"
                        code == 404 -> "Claude-Modell „$model“ nicht gefunden"
                        code == 429 -> "Zu viele Anfragen – kurz warten"
                        code == 529 -> "Claude ist gerade überlastet – gleich nochmal versuchen"
                        else -> "KI-Fehler ($code)${serverMsg?.let { ": $it" } ?: ""}"
                    }
                )
            }
            val content = JSONObject(text).optJSONArray("content") ?: JSONArray()
            return (0 until content.length()).map { content.getJSONObject(it) }
                .filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
        } finally {
            conn.disconnect()
        }
    }

    // ---------- Prompt-Caching ----------
    // Große, gleichbleibende Teile (Systemtext, Mediathek-Liste, Untertitel) werden markiert.
    // Bei der nächsten Anfrage mit gleichem Anfang liest Claude sie aus dem Zwischenspeicher:
    // deutlich günstiger (ca. 10 % des Preises) und schneller. Gilt etwa 5 Minuten.

    private fun cachedBlock(text: String) = JSONObject().put("type", "text").put("text", text)
        .put("cache_control", JSONObject().put("type", "ephemeral"))

    private fun plainBlock(text: String) = JSONObject().put("type", "text").put("text", text)

    /** Markiert in der ersten Benutzer-Nachricht den gleichbleibenden Teil (vor ANFRAGE/WUNSCH/SZENE). */
    private fun cachedMessages(messages: JSONArray): JSONArray {
        val out = JSONArray()
        var marked = false
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val content = m.opt("content")
            if (!marked && m.optString("role") == "user" && content is String && content.length > 2000) {
                val cut = Regex("""\n\n(ANFRAGE|WUNSCH|SZENE|BEFEHL): """).findAll(content).lastOrNull()?.range?.first
                val blocks = if (cut != null && cut > 0)
                    JSONArray().put(cachedBlock(content.substring(0, cut))).put(plainBlock(content.substring(cut)))
                else JSONArray().put(cachedBlock(content))
                out.put(JSONObject().put("role", "user").put("content", blocks))
                marked = true
            } else out.put(m)
        }
        return out
    }

    private fun postOpenRouter(body: JSONObject): String {
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 90_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("HTTP-Referer", "https://sunflix.local")
            conn.setRequestProperty("X-Title", "Sunflix")
            var payload = body
            if (model.startsWith("anthropic/")) {
                // Claude über OpenRouter: Caching-Markierungen mitschicken, temperature weglassen (Kopie, damit Retries sauber bleiben)
                payload = JSONObject(body.toString())
                val msgs = payload.optJSONArray("messages") ?: JSONArray()
                val fixed = JSONArray()
                for (i in 0 until msgs.length()) {
                    val m = msgs.getJSONObject(i)
                    if (m.optString("role") == "system" && m.opt("content") is String)
                        fixed.put(JSONObject().put("role", "system").put("content", JSONArray().put(cachedBlock(m.getString("content")))))
                    else fixed.put(m)
                }
                payload.put("messages", cachedMessages(fixed))
                payload.remove("temperature")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }

            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val serverMsg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrNull()
                throw EmbyException(
                    when (code) {
                        401 -> "OpenRouter-Schlüssel ungültig"
                        402 -> "OpenRouter-Guthaben aufgebraucht"
                        429 -> "Zu viele Anfragen – kurz warten"
                        else -> "KI-Fehler ($code)${serverMsg?.let { ": $it" } ?: ""}"
                    }
                )
            }
            return JSONObject(text).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        } finally {
            conn.disconnect()
        }
    }

    /** Holt das JSON aus der Antwort, auch wenn das Modell ```-Blöcke drumherum schreibt. */
    private fun extractJson(content: String): JSONObject {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) throw EmbyException("Die KI hat keine verwertbare Antwort geliefert")
        return JSONObject(content.substring(start, end + 1))
    }
}

/** Mediathek wird für 10 Minuten zwischengespeichert, damit Folgefragen schnell sind. */
object CatalogCache {
    private val mutex = Mutex()
    private var key: String? = null
    private var items: List<EmbyItem> = emptyList()
    private var loadedAt = 0L

    suspend fun get(client: EmbyClient): List<EmbyItem> = mutex.withLock {
        val k = client.baseUrl + client.userId + KidsMode.active + KidsMode.maxAge + KidsMode.showUnrated
        if (k != key || System.currentTimeMillis() - loadedAt > 10 * 60_000 || items.isEmpty()) {
            items = client.catalog()
            key = k
            loadedAt = System.currentTimeMillis()
        }
        items
    }
}

/** Alle Serienfolgen für Themen-Suchen (Weihnachts-/Halloweenfolgen), 10 Minuten zwischengespeichert. */
object EpisodeCache {
    private val mutex = Mutex()
    private var key: String? = null
    private var items: List<EmbyItem> = emptyList()
    private var loadedAt = 0L

    suspend fun get(client: EmbyClient): List<EmbyItem> = mutex.withLock {
        val k = client.baseUrl + client.userId + KidsMode.active + KidsMode.maxAge + KidsMode.showUnrated
        if (k != key || System.currentTimeMillis() - loadedAt > 10 * 60_000 || items.isEmpty()) {
            items = client.allEpisodes()
            key = k
            loadedAt = System.currentTimeMillis()
        }
        items
    }
}
