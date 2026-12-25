package com.example.sunflix.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Titel, bei dem die KI nicht sicher war. */
data class OpenTitle(val id: String, val name: String, val type: String, val why: String)

/**
 * 🤖 Automatik der App (nur Administrator): ergänzt fehlende Filminfos und sucht Weihnachtsfilme und -folgen.
 * Läuft beim App-Start im Hintergrund, höchstens einmal am Tag. Was schon geprüft ist, liegt im Admin-Konto auf dem
 * Medienserver – so fragt nicht jedes Gerät die KI noch einmal.
 */
object AutoAi {
    private const val DAY = 20 * 3600_000L
    private const val RETRY = 14 * 24 * 3600_000L
    private const val BATCH = 25
    private const val MAX_LOOKUP = 100
    private const val MAX_REFRESH = 60

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Was gerade läuft („info“, „xmas“ oder „subs“), sonst null */
    var running by mutableStateOf<String?>(null)
        private set
    var infoStatus by mutableStateOf("")
        private set
    var xmasStatus by mutableStateOf("")
        private set
    var subsStatus by mutableStateOf("")
        private set
    var open by mutableStateOf<List<OpenTitle>>(emptyList())
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_auto", Context.MODE_PRIVATE)
    fun infoEnabled(c: Context) = prefs(c).getBoolean("info", true)
    fun setInfoEnabled(c: Context, v: Boolean) = prefs(c).edit { putBoolean("info", v) }
    fun xmasEnabled(c: Context) = prefs(c).getBoolean("xmas", true)
    fun setXmasEnabled(c: Context, v: Boolean) = prefs(c).edit { putBoolean("xmas", v) }

    fun subsEnabled(c: Context) = prefs(c).getBoolean("subs", true)
    fun setSubsEnabled(c: Context, v: Boolean) = prefs(c).edit { putBoolean("subs", v) }

    /** Beim App-Start: erledigt, was heute noch kein Gerät erledigt hat. */
    fun autoRun(context: Context, client: EmbyClient) {
        if (!AdminState.isAdmin || running != null) return
        scope.launch {
            val state = AutoState.load(context, client)
            show(state)
            Christmas.setEpisodes(context, state.list("episodes"))
            val now = System.currentTimeMillis()
            // Arbeitet gerade ein anderes Gerät daran?
            if (now - state.long("busy") < 10 * 60_000) return@launch
            if (infoEnabled(context) && now - state.long("infoLast") > DAY) info(context, client, state)
            if (xmasEnabled(context) && Christmas.isSeason() && now - state.long("xmasLast") > DAY) xmas(context, client, state)
            if (subsEnabled(context) && now - state.long("subsLast") > DAY) subs(context, client, state)
        }
    }

    fun runInfo(context: Context, client: EmbyClient) { if (running == null) scope.launch { info(context, client, AutoState.load(context, client)) } }
    fun runXmas(context: Context, client: EmbyClient) { if (running == null) scope.launch { xmas(context, client, AutoState.load(context, client)) } }

    fun runSubs(context: Context, client: EmbyClient) { if (running == null) scope.launch { subs(context, client, AutoState.load(context, client)) } }

    /** Letzten Stand für die Anzeige holen. */
    suspend fun refresh(context: Context, client: EmbyClient) { if (running == null) show(AutoState.load(context, client)) }

    private fun show(s: AutoState) {
        infoStatus = s.text("infoStatus"); xmasStatus = s.text("xmasStatus"); subsStatus = s.text("subsStatus")
        open = s.tried().filter { !it.value.optBoolean("known") }.map { (id, o) -> OpenTitle(id, o.optString("name"), o.optString("type", "Movie"), o.optString("why")) }
            .sortedBy { it.name.lowercase() }
    }

    // ---------- 🎬 Filminfos ----------

    private suspend fun info(context: Context, client: EmbyClient, state: AutoState) = job("info", state, { infoStatus = it }) {
        infoStatus = "🎬 Suche Titel mit fehlenden Infos …"
        val items = withContext(Dispatchers.Default) {
            JSONObject(client.rawGet("/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie,Series" +
                "&Fields=Path,ProviderIds,Overview,ProductionYear,LockData&EnableImageTypes=Primary&ImageTypeLimit=1")).objects("Items")
        }
        val now = System.currentTimeMillis()
        val gaps = items.filter { !it.optBoolean("LockData") }.map { it to FilmInfo.missing(it) }.filter { it.second.isNotEmpty() }
        val gapIds = gaps.map { it.first.getString("Id") }.toSet()
        val tried = state.tried().filterKeys { it in gapIds }.toMutableMap()          // Erledigtes und Gelöschtes vergessen
        val fresh = gaps.filter { now - (tried[it.first.getString("Id")]?.optLong("ts") ?: 0L) > RETRY }
        val (unknown, known) = fresh.partition { FilmInfo.UNKNOWN in it.second }

        fun note(o: JSONObject, why: String, isKnown: Boolean = false) {
            tried[o.getString("Id")] = JSONObject().put("ts", now).put("why", why).put("name", o.optString("Name"))
                .put("type", o.optString("Type", "Movie")).put("known", isKnown)
        }

        // Zugeordnet, aber lückenhaft: Emby soll die Infos neu laden
        known.take(MAX_REFRESH).forEachIndexed { i, (o, _) ->
            infoStatus = "🎬 Lade fehlende Infos nach … ${i + 1}/${minOf(known.size, MAX_REFRESH)}"
            client.refreshMetadata(o.getString("Id"))
            note(o, "neu eingelesen", isKnown = true)
        }
        var solved = 0
        var problem: String? = null
        val todo = unknown.map { it.first }.take(MAX_LOOKUP)
        for ((n, part) in todo.chunked(BATCH).withIndex()) {
            infoStatus = "🤖 Erkenne Titel … ${minOf((n + 1) * BATCH, todo.size)}/${todo.size}"
            try {
                FilmInfo.identify(client, AiClient.from(Settings(context)), part).forEach { (o, why) ->
                    if (why == null) { solved++; note(o, "erkannt", isKnown = true) } else note(o, why)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message ?: "KI-Fehler"; break }
            state.putTried(tried)
            state.save(context, client)
        }
        state.putTried(tried)
        state.put("infoLast", now.toString())
        val rest = unknown.size - todo.size
        buildString {
            append("✓ ${items.size} Titel geprüft · ${gaps.size} mit Lücken")
            if (solved > 0 || known.isNotEmpty()) append("\n🤖 $solved erkannt und ergänzt · ${minOf(known.size, MAX_REFRESH)} neu eingelesen")
            if (rest > 0 && problem == null) append("\n$rest weitere beim nächsten Lauf")
            problem?.let { append("\n⚠ $it") }
        }.also { state.put("infoStatus", it) }
    }

    // ---------- 🎄 Weihnachten ----------

    private suspend fun xmas(context: Context, client: EmbyClient, state: AutoState) = job("xmas", state, { xmasStatus = it }) {
        val finder = ChristmasFinder(client, AiClient.from(Settings(context)), state, { xmasStatus = it }) { state.save(context, client) }
        var problem: String? = null
        val films = try { finder.films() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message; emptyList() }
        val newEpisodes = if (problem != null) emptyList()
        else try { finder.episodes() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message; emptyList() }

        // Neu Gefundenes genau einmal einsortieren: Wer es aus der Sammlung nimmt, bekommt es nicht wieder
        xmasStatus = "🎄 Sortiere in die Sammlung …"
        val todoFilms = (state.list("films") + films).distinct()
        val todoEpisodes = (state.list("newEpisodes") + newEpisodes).distinct()
        state.put("films", todoFilms.joinToString(",")); state.put("newEpisodes", todoEpisodes.joinToString(","))
        var added = 0
        var refused = false
        if (todoFilms.isNotEmpty() || todoEpisodes.isNotEmpty()) {
            val found = client.findCollection(Christmas.COLLECTION)?.id
            val before = found?.let { client.collectionIds(it) }.orEmpty()
            val id = found ?: client.createCollection(Christmas.COLLECTION, todoFilms.ifEmpty { todoEpisodes }.take(40))
                .ifBlank { client.findCollection(Christmas.COLLECTION)?.id } ?: throw EmbyException("Sammlung konnte nicht angelegt werden")
            todoFilms.filter { it !in before }.takeIf { it.isNotEmpty() }?.let { client.addToCollection(id, it) }
            // Einzeln: Lehnt der Server Folgen ab, sind die Filme trotzdem drin
            todoEpisodes.filter { it !in before }.takeIf { it.isNotEmpty() }?.let { runCatching { client.addToCollection(id, it) } }
            val after = client.collectionIds(id)
            added = after.count { it !in before }
            // Manche Server nehmen keine einzelnen Folgen auf → Sunflix zeigt sie selbst dazu
            val outside = todoEpisodes.filter { it !in after }
            refused = outside.isNotEmpty()
            state.put("episodes", (state.list("episodes") + outside).distinct().joinToString(","))
            state.put("films", ""); state.put("newEpisodes", "")
            state.put("filmCount", (state.long("filmCount") + todoFilms.size).toString())
            state.put("episodeCount", (state.long("episodeCount") + todoEpisodes.size).toString())
        }
        Christmas.setEpisodes(context, state.list("episodes"))
        state.put("xmasLast", System.currentTimeMillis().toString())
        buildString {
            append("✓ Die KI hat ${state.long("filmCount")} Weihnachtsfilme und ${state.long("episodeCount")} Weihnachtsfolgen gefunden")
            if (added > 0) append(" (+$added neu)")
            if (refused) append("\nDein Server nimmt keine einzelnen Folgen in Sammlungen auf – Sunflix zeigt sie trotzdem dort an")
            problem?.let { append("\n⚠ $it") }
        }.also { state.put("xmasStatus", it) }
    }

    // ---------- 💬 Untertitel ----------

    private suspend fun subs(context: Context, client: EmbyClient, state: AutoState) = job("subs", state, { subsStatus = it }) {
        SubtitleFinder(client, state, { subsStatus = it }) { state.put("busy", System.currentTimeMillis().toString()); state.save(context, client) }.run()
    }

    private suspend fun job(name: String, state: AutoState, status: (String) -> Unit, work: suspend () -> String) {
        if (running != null) return
        running = name
        val context = state.context
        try {
            state.put("busy", System.currentTimeMillis().toString())
            state.save(context, state.client)
            status(work())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status("Fehler: ${e.message}")
        } finally {
            running = null
        }
        state.put("busy", "0")
        state.save(context, state.client)
        show(state.also { when (name) { "info" -> it.put("infoStatus", infoStatus); "subs" -> it.put("subsStatus", subsStatus); else -> it.put("xmasStatus", xmasStatus) } })
        DataRefresh.bump()
    }
}

/** Gemerkter Stand der Automatik: im Admin-Konto auf dem Server, zur Sicherheit auch auf dem Gerät. */
class AutoState private constructor(val context: Context, val client: EmbyClient, private val raw: JSONObject, private val values: JSONObject) {
    fun text(key: String): String = values.optString(key, "")
    fun long(key: String): Long = text(key).toLongOrNull() ?: 0L
    fun list(key: String): List<String> = text(key).split(",").filter { it.isNotBlank() }
    fun put(key: String, value: String) { if (value.isEmpty()) values.remove(key) else values.put(key, value) }

    fun seen(key: String): MutableSet<String> = text(key).chunked(4).toMutableSet()
    fun putSeen(key: String, set: Set<String>) = put(key, set.joinToString(""))

    fun tried(): Map<String, JSONObject> = runCatching {
        JSONObject(text("infoTried").ifBlank { "{}" }).let { o -> o.keys().asSequence().associateWith { o.getJSONObject(it) } }
    }.getOrDefault(emptyMap())

    fun putTried(map: Map<String, JSONObject>) =
        put("infoTried", JSONObject().also { o -> map.entries.sortedByDescending { it.value.optLong("ts") }.take(400).forEach { (k, v) -> o.put(k, v) } }.toString())

    suspend fun save(context: Context, client: EmbyClient) {
        prefs(context).edit { putString(key(client), values.toString()) }
        if (!raw.has("Id")) raw.put("Id", PREF_ID)
        raw.put("Client", "sunflix")
        listOf("SortBy" to "SortName", "SortOrder" to "Ascending", "ScrollDirection" to "Horizontal").forEach { (k, v) ->
            if (!raw.has(k) || raw.isNull(k)) raw.put(k, v)
        }
        raw.put("CustomPrefs", values)
        runCatching { client.rawPost(path(client), raw) }.onFailure { if (it is CancellationException) throw it }
    }

    companion object {
        private const val PREF_ID = "sunflix-auto"
        private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_auto", Context.MODE_PRIVATE)
        private fun key(client: EmbyClient) = "state_${client.baseUrl}_${client.userId}"
        private fun path(client: EmbyClient) = "/DisplayPreferences/$PREF_ID?userId=${client.userId}&client=sunflix"

        suspend fun load(context: Context, client: EmbyClient): AutoState {
            val raw = runCatching { JSONObject(client.rawGet(path(client))) }.getOrElse { JSONObject() }
            val remote = raw.optJSONObject("CustomPrefs")?.takeIf { it.length() > 0 }
            val local = runCatching { JSONObject(prefs(context).getString(key(client), "") ?: "") }.getOrNull()
            return AutoState(context, client, raw, remote ?: local ?: JSONObject())
        }

        /** Kurzzeichen für „schon geprüft“: spart bei Tausenden Titeln viel Platz. */
        fun mark(id: String): String = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(java.security.MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).copyOf(3))
    }
}

internal fun JSONObject.objects(key: String): List<JSONObject> =
    optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

/** Gültige Listennummern aus einer KI-Antwort (0 … count-1), ohne Doppelte. */
internal fun JSONObject.numbers(key: String, count: Int): List<Int> =
    optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optInt(it, -1) }.filter { it in 0 until count }.distinct() }.orEmpty()

private fun clean(s: String?, n: Int = 160) = s.orEmpty().replace('|', ' ').replace(Regex("\\s+"), " ").trim().take(n)

/**
 * Titel erkennen: Die KI liest nur aus Datei- und Ordnernamen, worum es geht. Beschreibung, Cover und Genres lädt danach
 * Emby aus seiner Online-Datenbank – so landen keine erfundenen Angaben in der Mediathek.
 */
internal object FilmInfo {
    const val UNKNOWN = "nicht erkannt"

    private val SYSTEM = """
        Du ordnest Dateien einer privaten Filmsammlung dem richtigen Film oder der richtigen Serie zu.
        Format pro Zeile: Nr|Typ|Name in der Mediathek|Jahr|Laufzeit|Pfad
        Lies aus Ordner- und Dateiname den echten Titel heraus. Ignoriere Zusätze wie 1080p, x265, German, DL, BluRay, Gruppen-Namen.
        Bei Abkürzungen und Tippfehlern nutze dein Wissen; Laufzeit und Jahr helfen beim Unterscheiden von Neuverfilmungen.
        Rate nicht: Bist du nicht sicher, welcher Titel gemeint ist, setze "sicher" auf false.
        Antworte NUR mit JSON:
        {"treffer": [{"nr": 0, "titel": "deutscher Titel", "original": "Originaltitel", "jahr": 1999, "sicher": true}]}
    """.trimIndent()

    fun missing(o: JSONObject): List<String> = buildList {
        val ids = o.optJSONObject("ProviderIds")
        if (ids == null || ids.keys().asSequence().none { it.lowercase() in setOf("tmdb", "imdb", "tvdb") && ids.optString(it).isNotBlank() }) add(UNKNOWN)
        if (o.str("Overview").isNullOrBlank()) add("keine Beschreibung")
        if (o.optJSONObject("ImageTags")?.str("Primary").isNullOrBlank()) add("kein Cover")
    }

    fun norm(s: String?): String = java.text.Normalizer.normalize(s.orEmpty().lowercase().replace("ß", "ss").replace("&", " und "), java.text.Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** 1 = gleich, 0 = völlig verschieden */
    fun similar(a: String?, b: String?): Double {
        val x = norm(a); val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        var prev = IntArray(y.length + 1) { it }
        for (i in 1..x.length) {
            val cur = IntArray(y.length + 1); cur[0] = i
            for (j in 1..y.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            prev = cur
        }
        return 1.0 - prev[y.length].toDouble() / maxOf(x.length, y.length)
    }

    private fun tail(path: String?) = path.orEmpty().split('/', '\\').filter { it.isNotBlank() }.takeLast(2)

    /** Jahr aus Datei- oder Ordnername; Jahre in Klammern gehen vor („1917 (2019)“ → 2019). */
    fun fileYear(path: String?): Int? = tail(path).reversed().firstNotNullOfOrNull { t ->
        (Regex("[(\\[]((?:19|20)\\d\\d)[)\\]]").findAll(t).lastOrNull() ?: Regex("(?<!\\d)((?:19|20)\\d\\d)(?![\\dp])").findAll(t).lastOrNull())
            ?.groupValues?.get(1)?.toInt()?.takeIf { it <= java.time.LocalDate.now().year + 1 }
    }

    /** Passenden Online-Treffer wählen – lieber keinen als einen falschen. */
    fun choose(guess: JSONObject, yearInFile: Int?, results: List<JSONObject>): JSONObject? {
        val guessed = guess.optInt("jahr").takeIf { it > 1880 }
        // KI und Dateiname widersprechen sich
        if (yearInFile != null && guessed != null && kotlin.math.abs(yearInFile - guessed) > 1) return null
        val year = yearInFile ?: guessed
        val names = listOf(guess.str("titel"), guess.str("original"))
        val scored = results.mapNotNull { r ->
            val title = names.maxOf { n -> maxOf(similar(n, r.str("Name")), similar(n, r.str("OriginalTitle"))) }
            val ry = r.optInt("ProductionYear").takeIf { it > 0 }
            val diff = if (year != null && ry != null) kotlin.math.abs(ry - year) else 0
            if (title < 0.9 || (r.optJSONObject("ProviderIds")?.length() ?: 0) == 0 || (year != null && (ry == null || diff > 1))) null
            else Triple(title, diff, r)
        }.sortedWith(compareByDescending<Triple<Double, Int, JSONObject>> { it.first }.thenBy { it.second })
        val best = scored.firstOrNull() ?: return null
        if (year == null && scored.size > 1) return null
        // Mehrere gleich gute Treffer: nicht raten
        val twin = scored.drop(1).any { it.first == best.first && it.second == best.second && it.third.optJSONObject("ProviderIds").toString() != best.third.optJSONObject("ProviderIds").toString() }
        return if (twin) null else best.third
    }

    /** Liefert je Titel null bei Erfolg, sonst den Grund. */
    suspend fun identify(client: EmbyClient, ai: AiClient, items: List<JSONObject>): List<Pair<JSONObject, String?>> {
        val lines = items.mapIndexed { i, o ->
            val min = o.optLong("RunTimeTicks") / 600_000_000
            "$i|${if (o.optString("Type") == "Series") "Serie" else "Film"}|${clean(o.str("Name"))}|${o.optInt("ProductionYear").takeIf { it > 0 } ?: ""}|" +
                "${if (min > 0) "$min Min" else ""}|${clean(tail(o.str("Path")).joinToString("/"), 240)}"
        }
        val guesses = ai.json(SYSTEM, "DATEIEN:\n" + lines.joinToString("\n")).objects("treffer").associateBy { it.optInt("nr", -1) }
        return items.mapIndexed { i, o ->
            val g = guesses[i]
            if (g == null || g.str("titel").isNullOrBlank() || g.opt("sicher") != true) return@mapIndexed o to "Titel nicht sicher erkannt"
            val fileYear = fileYear(o.str("Path"))
            val year = fileYear ?: g.optInt("jahr").takeIf { it > 1880 }
            val kind = if (o.optString("Type") == "Series") "Series" else "Movie"
            val id = o.getString("Id")
            try {
                val hit = listOfNotNull(g.str("titel"), g.str("original")).distinct().firstNotNullOfOrNull { name ->
                    val info = JSONObject().put("Name", name).put("MetadataLanguage", "de").put("MetadataCountryCode", "DE")
                    if (year != null) info.put("Year", year)
                    val body = JSONObject().put("SearchInfo", info).put("ItemId", id.toLongOrNull() ?: id).put("IncludeDisabledProviders", true)
                    val found = client.rawPost("/Items/RemoteSearch/$kind", body).let { runCatching { JSONArray(it) }.getOrDefault(JSONArray()) }
                    choose(g, fileYear, (0 until found.length()).mapNotNull { found.optJSONObject(it) })
                }
                if (hit == null) o to "Vermutlich „${g.str("titel")}“${year?.let { " ($it)" } ?: ""} – kein eindeutiger Treffer"
                else { client.rawPost("/Items/RemoteSearch/Apply/$id?ReplaceAllImages=false", hit); o to null }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { o to "Fehler: ${e.message}" }
        }
    }
}

/** Findet Weihnachtsfilme ohne eindeutigen Titel und Weihnachtsfolgen von Serien. Jeder Titel wird nur einmal gefragt. */
internal class ChristmasFinder(
    private val client: EmbyClient, private val ai: AiClient, private val state: AutoState,
    private val status: (String) -> Unit, private val save: suspend () -> Unit,
) {
    companion object {
        val WORDS = Regex("weihnacht|christmas|xmas|x-mas|heilig(er |en )?abend|nikolaus|christkind|bescherung|\\bsanta\\b|\\badvent(?!ur)|tannenbaum|christbaum|" +
            "frohes fest|merry|winterfest|mistelzweig|mistletoe|\\bno[eë]l\\b|grinch|scrooge|rentier|rudolph|wunschzettel|krippe|stille nacht|silent night|" +
            "jingle|holiday|feiertag|chanukka|hanukkah|wichtel|lebkuchen|schlittenfahrt|knecht ruprecht", RegexOption.IGNORE_CASE)

        private val FILMS = """
            Du sortierst eine private Filmsammlung.
            Format pro Zeile: Nr|Titel (Jahr)|Genres|Kurzbeschreibung
            Nenne die Nummern aller echten Weihnachtsfilme: Filme, in denen Weihnachten ein wichtiger Teil der Handlung ist oder die allgemein
            als Weihnachtsfilm gelten (z. B. Stirb langsam, Kevin allein zu Haus, Drei Haselnüsse für Aschenbrödel).
            Nicht gemeint sind Filme mit nur einer einzelnen Weihnachtsszene oder bloß winterlicher Stimmung. Im Zweifel weglassen.
            Antworte NUR mit JSON: {"nr": [Nummern]}
        """.trimIndent()

        private val SERIES = """
            Du kennst Fernsehserien sehr gut. Format pro Zeile: Nr|Serie (Jahr)
            Nenne zu jeder Serie die Weihnachtsfolgen, die du sicher kennst, mit Staffel- und Folgennummer. Unsichere weglassen.
            Antworte NUR mit JSON: {"folgen": [{"nr": 0, "s": 1, "e": 10}]}
        """.trimIndent()

        private val EPISODES = """
            Du suchst in einer privaten Seriensammlung nach Weihnachtsfolgen.
            Format pro Zeile: Nr|Serie|Folge|Titel|Kurzbeschreibung
            Nenne die Nummern aller Folgen, die wirklich an Weihnachten spielen oder Weihnachten zum Thema haben (auch Heiligabend, Nikolaus, Advent).
            Titel oder Beschreibung müssen das zeigen, oder du kennst die Folge sicher als Weihnachtsfolge.
            Zufällige Erwähnungen und Namen wie „Christa“ oder „Santana“ zählen nicht. Im Zweifel weglassen.
            Antworte NUR mit JSON: {"nr": [Nummern]}
        """.trimIndent()
    }

    /** Neu gefundene Weihnachtsfilme */
    suspend fun films(): List<String> {
        val all = withContext(Dispatchers.Default) {
            JSONObject(client.rawGet("/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie&Fields=Genres,Overview,ProductionYear&EnableImages=false")).objects("Items")
        }
        val seen = state.seen("filmsSeen")
        val inside = client.findCollection(Christmas.COLLECTION)?.let { client.collectionIds(it.id) }.orEmpty()
        val todo = all.filter { AutoState.mark(it.getString("Id")) !in seen && it.getString("Id") !in inside }
        // Schon einsortierte Filme nie fragen – auch nicht, wenn sie später jemand herausnimmt
        inside.mapTo(seen) { AutoState.mark(it) }
        state.putSeen("filmsSeen", seen)
        val hits = ArrayList<String>()
        for ((n, part) in todo.chunked(150).withIndex()) {
            status("🎄 KI prüft Filme … ${minOf((n + 1) * 150, todo.size)}/${todo.size}")
            val lines = part.mapIndexed { i, o ->
                val genres = o.optJSONArray("Genres")?.let { a -> (0 until minOf(a.length(), 3)).joinToString(", ") { a.optString(it) } }
                "$i|${clean(o.str("Name"))} (${o.optInt("ProductionYear").takeIf { it > 0 } ?: "?"})|${clean(genres)}|${clean(o.str("Overview"), 130)}"
            }
            hits += ai.json(FILMS, "FILME:\n" + lines.joinToString("\n")).numbers("nr", part.size).map { part[it].getString("Id") }
            part.mapTo(seen) { AutoState.mark(it.getString("Id")) }
            // Zwischenstand sichern: Wird die App geschlossen, geht es beim nächsten Mal hier weiter
            state.putSeen("filmsSeen", seen)
            state.put("films", (state.list("films") + hits).distinct().joinToString(","))
            save()
        }
        return hits
    }

    private suspend fun allEpisodes(): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val page = 2000
        while (true) {
            val items = withContext(Dispatchers.Default) {
                JSONObject(client.rawGet("/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Episode&Fields=Overview&EnableImages=false" +
                    "&SortBy=SeriesName,ParentIndexNumber,IndexNumber&StartIndex=${out.size}&Limit=$page")).objects("Items")
            }
            out += items
            if (items.size < page) return out
        }
    }

    /** Neu gefundene Weihnachtsfolgen: Stichwörter und Serien-Wissen liefern Kandidaten, die KI bestätigt sie anhand von Titel und Inhalt. */
    suspend fun episodes(): List<String> {
        status("🎄 Lese Serienfolgen …")
        val all = allEpisodes()
        val seen = state.seen("episodesSeen")
        fun isNew(o: JSONObject) = AutoState.mark(o.getString("Id")) !in seen
        val candidates = LinkedHashMap<String, JSONObject>()
        all.filter { isNew(it) && WORDS.containsMatchIn("${it.str("Name").orEmpty()} ${it.str("Overview").orEmpty()}") }.forEach { candidates[it.getString("Id")] = it }

        // Folgen ohne verräterischen Titel: Die KI kennt viele Serien – ihre Angaben werden unten noch geprüft
        val series = all.filter { it.str("SeriesId") != null }.groupBy { it.getString("SeriesId") }
        val asked = state.seen("seriesSeen")
        val newSeries = series.keys.filter { AutoState.mark(it) !in asked }
        for ((n, part) in newSeries.chunked(40).withIndex()) {
            status("🎄 KI überlegt, welche Serien Weihnachtsfolgen haben … ${minOf((n + 1) * 40, newSeries.size)}/${newSeries.size}")
            val lines = part.mapIndexed { i, id -> series.getValue(id).first().let { "$i|${clean(it.str("SeriesName"))} (${it.optInt("ProductionYear").takeIf { y -> y > 0 } ?: "?"})" } }
            ai.json(SERIES, "SERIEN:\n" + lines.joinToString("\n")).objects("folgen").forEach { f ->
                part.getOrNull(f.optInt("nr", -1))?.let { series[it] }
                    ?.firstOrNull { it.optInt("ParentIndexNumber", -1) == f.optInt("s", -2) && it.optInt("IndexNumber", -1) == f.optInt("e", -2) }
                    ?.takeIf { isNew(it) }?.let { candidates[it.getString("Id")] = it }
            }
            part.mapTo(asked) { AutoState.mark(it) }
        }

        val hits = ArrayList<String>()
        val todo = candidates.values.toList()
        for ((n, part) in todo.chunked(80).withIndex()) {
            status("🎄 KI prüft Serienfolgen … ${minOf((n + 1) * 80, todo.size)}/${todo.size}")
            val lines = part.mapIndexed { i, o ->
                "$i|${clean(o.str("SeriesName"))}|S${o.optInt("ParentIndexNumber")}E${o.optInt("IndexNumber")}|${clean(o.str("Name"))}|${clean(o.str("Overview"), 220)}"
            }
            hits += ai.json(EPISODES, "FOLGEN:\n" + lines.joinToString("\n")).numbers("nr", part.size).map { part[it].getString("Id") }
            part.mapTo(seen) { AutoState.mark(it.getString("Id")) }
            state.putSeen("episodesSeen", seen)
            state.put("newEpisodes", (state.list("newEpisodes") + hits).distinct().joinToString(","))
            save()
        }
        // Serien erst jetzt abhaken: Bricht die KI vorher ab, wird neu gefragt
        state.putSeen("seriesSeen", asked)
        return hits
    }
}
