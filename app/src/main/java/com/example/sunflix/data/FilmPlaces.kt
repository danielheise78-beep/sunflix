package com.example.sunflix.data

import android.content.Context
import com.example.sunflix.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Ein Schauplatz (filming = false) oder Drehort (filming = true). Ohne Koordinaten: erfundener Ort. */
data class FilmPlace(
    val name: String,
    val country: String?,
    val lat: Double?,
    val lon: Double?,
    val filming: Boolean,
    val note: String? = null,
    /** Nur die KI nennt diesen Ort (nicht in Wikidata belegt) */
    val fromAi: Boolean = false,
) {
    val onMap: Boolean get() = lat != null && lon != null
}

/**
 * 🌍 Wo spielt der Film, wo wurde er gedreht? Belegte Orte kommen aus Wikidata (offen, ohne Schlüssel),
 * die KI ergänzt Lücken und je Ort einen Satz. Folgen zeigen die Orte ihrer Serie.
 */
class FilmPlaces(private val context: Context, private val client: EmbyClient, private val ai: AiClient) {

    suspend fun load(itemId: String): List<FilmPlace> {
        val first = client.item(itemId)
        val item = first.seriesId?.takeIf { first.type == "Episode" }?.let { client.item(it) } ?: first
        cache[item.id]?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences("sunflix_places", Context.MODE_PRIVATE)
        prefs.getString(item.id, null)?.let { saved ->
            runCatching { fromJson(saved) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { cache[item.id] = it; return it }
        }

        var problem: String? = null
        suspend fun <T> attempt(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            problem = e.message ?: "Fehler"; null
        }
        val series = item.type == "Series"
        val known = attempt { query(client.providerIds(item.id), series)?.let { wikidata(it) } ?: emptyList() }
        val more = if (ai.configured) attempt { ask(item, series, known.orEmpty()) } else null
        val places = merge(known.orEmpty(), more.orEmpty())
        if (places.isEmpty() && problem != null) throw EmbyException(problem!!)
        // Nur dauerhaft merken, wenn beide Quellen geantwortet haben – sonst beim nächsten Mal ergänzen
        if (places.isNotEmpty()) {
            if (known != null && more != null) prefs.edit().putString(item.id, toJson(places)).apply()
            cache[item.id] = places
        }
        return places
    }

    private suspend fun wikidata(sparql: String): List<FilmPlace> = withContext(Dispatchers.IO) {
        val conn = URL("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(sparql, "UTF-8")).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/sparql-results+json")
            // Wikimedia verlangt einen eindeutigen Programmnamen mit Kontaktadresse
            conn.setRequestProperty("User-Agent", "Sunflix/${BuildConfig.VERSION_NAME} (https://github.com/${BuildConfig.GITHUB_REPO})")
            if (conn.responseCode != 200) throw EmbyException("Wikidata antwortet gerade nicht (${conn.responseCode})")
            fromWikidata(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    private suspend fun ask(item: EmbyItem, series: Boolean, known: List<FilmPlace>): List<FilmPlace> = fromAi(
        ai.json(
            """
            Du kennst Schauplätze und Drehorte von Filmen und Serien. Nenne zum angegebenen Titel:
            - "handlung": bis zu 6 Orte, an denen die Geschichte spielt
            - "gedreht": bis zu 6 Orte, an denen wirklich gedreht wurde
            Regeln:
            - Nur Orte, bei denen du dir sicher bist. Lieber wenige oder eine leere Liste als geraten.
            - Möglichst genau (Gebäude, Viertel, Stadt) statt nur ein Land.
            - "breite" und "laenge" als Dezimalgrad. Bei erfundenen Orten (z. B. Mittelerde) beides null.
            - "info": ein kurzer deutscher Satz, was dort spielt oder gedreht wurde. Keine Wendungen und kein Ende verraten.
            - Ortsnamen und Länder auf Deutsch, wenn üblich. Bereits bekannte Orte mit genau demselben Namen übernehmen.
            Antworte NUR mit JSON:
            {"handlung":[{"ort":"…","land":"…","breite":0.0,"laenge":0.0,"info":"…"}],"gedreht":[…]}
            """.trimIndent(),
            "TITEL: ${item.name}\nART: ${if (series) "Serie" else "Film"}\nJAHR: ${item.year ?: "unbekannt"}\n" +
                "INHALT: ${item.overview.orEmpty().take(600)}\nBEKANNTE ORTE: " +
                known.joinToString("; ") { (if (it.filming) "gedreht: " else "Handlung: ") + it.name }.ifBlank { "keine" }
        )
    )

    companion object {
        private const val PER_KIND = 8
        private val cache = java.util.concurrent.ConcurrentHashMap<String, List<FilmPlace>>()

        /** Abfrage nach Handlungsort (P840) und Drehort (P915); null = Titel hat keine brauchbare Kennung. */
        internal fun query(ids: Map<String, String>, series: Boolean): String? {
            fun id(name: String) = ids.entries.firstOrNull { it.key.equals(name, true) }?.value?.trim()
            val imdb = id("Imdb")?.takeIf { Regex("tt\\d+").matches(it) }
            val tmdb = id("Tmdb")?.takeIf { Regex("\\d+").matches(it) }
            val film = when {
                imdb != null -> "?film wdt:P345 \"$imdb\"."
                tmdb != null -> "?film wdt:${if (series) "P4983" else "P4947"} \"$tmdb\"."
                else -> return null
            }
            return "SELECT DISTINCT ?kind ?place ?placeLabel ?coord ?countryLabel WHERE { $film " +
                "{ ?film wdt:P840 ?place. BIND(\"s\" AS ?kind) } UNION { ?film wdt:P915 ?place. BIND(\"d\" AS ?kind) } " +
                "OPTIONAL { ?place wdt:P625 ?coord } OPTIONAL { ?place wdt:P17 ?country } " +
                "SERVICE wikibase:label { bd:serviceParam wikibase:language \"de,mul,en\". } } LIMIT 80"
        }

        internal fun fromWikidata(text: String): List<FilmPlace> {
            val rows = JSONObject(text).getJSONObject("results").getJSONArray("bindings")
            val point = Regex("""Point\(\s*(-?[\d.]+)\s+(-?[\d.]+)\s*\)""", RegexOption.IGNORE_CASE)
            val all = (0 until rows.length()).mapNotNull { i ->
                val o = rows.getJSONObject(i)
                fun v(key: String) = o.optJSONObject(key)?.optString("value")?.takeIf { it.isNotBlank() }
                // Ohne Namen liefert Wikidata nur die Nummer („Q1234“)
                val name = v("placeLabel")?.takeUnless { Regex("Q\\d+").matches(it) } ?: return@mapNotNull null
                val m = v("coord")?.let { point.find(it) }
                FilmPlace(name, v("countryLabel")?.takeUnless { Regex("Q\\d+").matches(it) },
                    m?.groupValues?.get(2)?.toDoubleOrNull(), m?.groupValues?.get(1)?.toDoubleOrNull(), filming = v("kind") == "d")
            }.distinctBy { it.filming to key(it.name) }
            // „Vereinigte Staaten“ sagt nichts, wenn auch „New York City“ genannt ist
            return all.filterNot { p -> key(p.name) == key(p.country.orEmpty()) && all.any { it !== p && it.filming == p.filming && it.country == p.country } }
        }

        internal fun fromAi(o: JSONObject): List<FilmPlace> = listOf("handlung" to false, "gedreht" to true).flatMap { (list, filming) ->
            val arr = o.optJSONArray(list) ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val e = arr.optJSONObject(i) ?: return@mapNotNull null
                fun s(k: String) = if (e.isNull(k)) null else e.optString(k).trim().ifBlank { null }
                val lat = e.optDouble("breite").takeIf { !it.isNaN() && it in -90.0..90.0 }
                val lon = e.optDouble("laenge").takeIf { !it.isNaN() && it in -180.0..180.0 }
                val real = lat != null && lon != null && !(lat == 0.0 && lon == 0.0)
                FilmPlace(s("ort") ?: return@mapNotNull null, s("land"), lat.takeIf { real }, lon.takeIf { real }, filming, s("info"), fromAi = true)
            }
        }

        /** Belegte Orte zuerst; die KI ergänzt ihnen den Satz und hängt weitere an. */
        internal fun merge(known: List<FilmPlace>, ai: List<FilmPlace>): List<FilmPlace> = listOf(false, true).flatMap { filming ->
            val a = ai.filter { it.filming == filming }
            val k = known.filter { it.filming == filming }.map { p ->
                val same = a.firstOrNull { key(it.name) == key(p.name) }
                p.copy(note = p.note ?: same?.note, lat = p.lat ?: same?.lat, lon = p.lon ?: same?.lon)
            }
            (k + a.filter { n -> k.none { key(it.name) == key(n.name) } }).distinctBy { key(it.name) }.take(PER_KIND)
        }

        private fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

        internal fun toJson(places: List<FilmPlace>): String = JSONArray(places.map {
            JSONObject().put("n", it.name).put("c", it.country).put("la", it.lat).put("lo", it.lon).put("f", it.filming).put("i", it.note).put("ai", it.fromAi)
        }).toString()

        internal fun fromJson(text: String): List<FilmPlace> = JSONArray(text).let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                fun s(k: String) = if (o.has(k)) o.getString(k) else null
                fun d(k: String) = if (o.has(k)) o.getDouble(k) else null
                FilmPlace(o.getString("n"), s("c"), d("la"), d("lo"), o.getBoolean("f"), s("i"), o.optBoolean("ai"))
            }
        }
    }
}
