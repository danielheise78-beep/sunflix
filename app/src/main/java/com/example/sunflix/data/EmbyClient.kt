package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class EmbyException(message: String) : IOException(message)

data class LoginResult(val userId: String, val token: String, val userName: String, val imageTag: String? = null)

/** Benutzer, die der Server auf dem Anmeldebildschirm zeigt. */
data class PublicUser(val id: String, val name: String, val imageTag: String?, val hasPassword: Boolean)

/**
 * Schlanker Client für die Emby-REST-API (ohne Zusatzbibliotheken).
 * userId/token sind null, solange noch nicht angemeldet.
 */
class EmbyClient(
    serverUrl: String,
    private val deviceId: String,
    val userId: String? = null,
    val token: String? = null,
    /** true = nur aus dem Zwischenspeicher lesen (für den Sofortstart) */
    private val cacheOnly: Boolean = false,
) {
    /** Kopie, die ausschließlich gespeicherte Antworten liefert */
    fun offline() = EmbyClient(baseUrl, deviceId, userId, token, cacheOnly = true)

    val baseUrl: String = normalize(serverUrl)
    /** true = Jellyfin-Server (wird beim ersten Aufruf erkannt und gespeichert) */
    val isJellyfin: Boolean get() = ServerKind.isJellyfin(baseUrl) == true
    private val api: String get() = ServerAddress.map(baseUrl).let { if (isJellyfin) it else "$it/emby" }
    /** Schlüssel-Parameter für Links (Bilder, Streams) */
    private val keyName: String get() = if (isJellyfin) "ApiKey" else "api_key"

    companion object {
        /** Für große Listen: nur was die Kachel zeigt. MediaStreams & Co. machen die Antwort riesig und den Server langsam. */
        private const val LIST_FIELDS = "ProductionYear,CommunityRating,OfficialRating,Path,Video3DFormat"
        private const val LIST_IMAGES = "&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop,Thumb"
        const val FIRST_PAGE = 60
        const val NEXT_PAGE = 1000

        private const val FIELDS = "Overview,Path,ProductionYear,Genres,CommunityRating,OfficialRating,PrimaryImageAspectRatio,MediaStreams,Video3DFormat" +
            "&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop,Thumb"

        fun normalize(url: String): String {
            var u = url.trim().trimEnd('/')
            // Fernseh-Tastaturen schreiben gern „HTTPS://…“ groß – Schema und Rechnername immer klein
            Regex("^(https?)://([^/]+)", RegexOption.IGNORE_CASE).find(u)?.let { m ->
                u = m.groupValues[1].lowercase() + "://" + m.groupValues[2].lowercase() + u.substring(m.range.last + 1)
            }
            if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
                // Domain ohne Port (z. B. emby.meinedomain.de) läuft fast immer über https,
                // IP-Adressen und Adressen mit Port (192.168.1.10:8096) meist über http
                val host = u.substringBefore('/')
                val isIp = host.substringBefore(':').all { it.isDigit() || it == '.' }
                u = if (!isIp && !host.contains(':')) "https://$u" else "http://$u"
            }
            if (u.endsWith("/emby", true)) u = u.dropLast(5)
            return u
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }

    private fun authHeader(): String =
        "MediaBrowser Client=\"Sunflix\", Device=\"Android\", DeviceId=\"$deviceId\", Version=\"2.0\"" +
            (token?.let { ", Token=\"$it\"" } ?: "")

    /**
     * Anfrage an den Server. Ist er unter der aktuellen Adresse nicht erreichbar (z. B. Name nicht
     * auflösbar, weil man gerade zu Hause/unterwegs ist), wird die Adresse neu gewählt und es noch
     * einmal versucht.
     */
    private suspend fun call(method: String, path: String, body: JSONObject? = null): String = try {
        callOnce(method, path, body)
    } catch (e: java.io.IOException) {
        if (cacheOnly) throw e
        val switched = runCatching { ServerAddress.recover(baseUrl) }.getOrDefault(false)
        if (switched) callOnce(method, path, body)
        else throw EmbyException(
            "Server nicht erreichbar (${runCatching { URL(ServerAddress.map(baseUrl)).host }.getOrDefault(baseUrl)}) – " +
                "Internet/WLAN prüfen oder unter Einstellungen → Verbindung eine zweite Adresse eintragen"
        )
    }

    /** 🎵 Titelmusik einer Serie/eines Films (falls auf dem Server vorhanden) als Stream-Adresse. */
    suspend fun themeSongUrl(id: String): String? = runCatching {
        val arr = JSONObject(call("GET", "/Items/$id/ThemeSongs?UserId=$userId&InheritFromParent=true")).optJSONArray("Items")
        val songId = arr?.optJSONObject(0)?.optString("Id")?.ifBlank { null } ?: return null
        "$api/Audio/$songId/stream?static=true" + (token?.let { "&$keyName=$it" } ?: "")
    }.getOrNull()

    /** Aufruf des Sunflix-Plugins auf dem Server (GET ohne Body, sonst POST). */
    suspend fun plugin(path: String, body: JSONObject? = null, timeoutMs: Int = 20_000, base: String? = null): String =
        withContext(Dispatchers.IO) { pluginBlocking(path, body, timeoutMs, base) }

    /** Schema + Host der Emby-Adresse (für die automatische Suche nach dem Sunflix-Server). */
    val origin: String get() = ServerAddress.map(baseUrl).let { u ->
        runCatching { java.net.URI(u).let { "${it.scheme}://${it.authority}" } }.getOrDefault(u)
    }

    /** Wie [plugin], aber blockierend – nur aus einem Hintergrund-Thread aufrufen. */
    fun pluginBlocking(path: String, body: JSONObject? = null, timeoutMs: Int = 20_000, base: String? = null): String {
        if (cacheOnly) throw EmbyException("Offline")
        val conn = URL("${base ?: api}/Sunflix$path").openConnection() as HttpURLConnection
        try {
            userId?.let { conn.setRequestProperty("X-Sunflix-User", it) }
            conn.requestMethod = if (body == null) "GET" else "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("Accept", "application/json")
            if (isJellyfin) conn.setRequestProperty("Authorization", authHeader())
            else {
                conn.setRequestProperty("X-Emby-Authorization", authHeader())
                token?.let { conn.setRequestProperty("X-Emby-Token", it) }
            }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                runCatching { conn.errorStream?.close() }
                throw EmbyException(
                    when (code) {
                        404 -> if (base != null) "Sunflix-Server nicht gefunden" else "Sunflix-Plugin ist auf dem Server nicht installiert"
                        401, 403 -> "Dafür fehlen dir auf dem Server die Rechte"
                        else -> "Sunflix-Plugin: Fehler ($code)"
                    }
                )
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun callOnce(method: String, path: String, body: JSONObject? = null): String =
        withContext(Dispatchers.IO) {
            val cacheKey = "$baseUrl|$userId|$path"
            if (cacheOnly) return@withContext HttpCache.get(cacheKey) ?: throw EmbyException("Nicht zwischengespeichert")
            if (ServerKind.isJellyfin(baseUrl) == null) ServerKind.detect(baseUrl, ServerAddress.map(baseUrl))
            val conn = URL(api + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 10_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Accept", "application/json")
                if (isJellyfin) {
                    conn.setRequestProperty("Authorization", authHeader())
                } else {
                    conn.setRequestProperty("X-Emby-Authorization", authHeader())
                    token?.let { conn.setRequestProperty("X-Emby-Token", it) }
                }
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    runCatching { conn.errorStream?.close() }
                    throw EmbyException(
                        when (code) {
                            401 -> "Anmeldung fehlgeschlagen – Benutzer oder Passwort falsch"
                            404 -> "Server nicht gefunden (404) – Adresse prüfen"
                            else -> "Serverfehler ($code)"
                        }
                    )
                }
                conn.inputStream.bufferedReader().use { it.readText() }
                    .also { if (method == "GET") HttpCache.put(cacheKey, it) }
            } finally {
                conn.disconnect()
            }
        }

    private suspend fun parseItems(json: String): List<EmbyItem> = parsePage(json).first

    /** Einträge + Anzahl, die der Server geliefert hat (vor dem Kinder-Filter). Nie im Oberflächen-Thread auswerten. */
    private suspend fun parsePage(json: String): Pair<List<EmbyItem>, Int> = withContext(Dispatchers.Default) {
        val trimmed = json.trimStart()
        val arr = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("Items") ?: JSONArray()
        // Kinder-Modus filtert überall zentral
        List(arr.length()) { EmbyItem.from(arr.getJSONObject(it)) }.filter { KidsMode.allows(it) } to arr.length()
    }

    suspend fun login(user: String, password: String): LoginResult {
        val json = JSONObject(
            call("POST", "/Users/AuthenticateByName", JSONObject().put("Username", user).put("Pw", password))
        )
        val u = json.getJSONObject("User")
        return LoginResult(u.getString("Id"), json.getString("AccessToken"), u.str("Name") ?: user, u.str("PrimaryImageTag"))
    }

    /** Öffentlich sichtbare Benutzer des Servers (ohne Anmeldung abrufbar). */
    suspend fun publicUsers(): List<PublicUser> {
        val arr = JSONArray(call("GET", "/Users/Public"))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            PublicUser(
                o.getString("Id"), o.str("Name") ?: "?", o.str("PrimaryImageTag"),
                o.optBoolean("HasPassword", o.optBoolean("HasConfiguredPassword", true))
            )
        }
    }

    fun userImageUrl(userId: String, tag: String?): String =
        "$api/Users/$userId/Images/Primary?maxHeight=300" + (tag?.let { "&tag=$it" } ?: "")

    // ---- Wiedergabe an Emby melden (Weiterschauen, gesehen, Server-Status) ----

    suspend fun reportPlaying(body: JSONObject) { call("POST", "/Sessions/Playing", body) }
    suspend fun reportProgress(body: JSONObject) { call("POST", "/Sessions/Playing/Progress", body) }
    suspend fun reportStopped(body: JSONObject) { call("POST", "/Sessions/Playing/Stopped", body) }

    /** Beendet die Umwandlung auf dem Server, wenn der Player geschlossen wird. */
    suspend fun stopEncoding(playSessionId: String) {
        runCatching { call("DELETE", "/Videos/ActiveEncodings?DeviceId=$deviceId&PlaySessionId=$playSessionId") }
    }

    /** Rohe GET-Anfrage (für Auswertungen wie den Mediathek-Doktor). */
    suspend fun rawGet(path: String): String = call("GET", path)
    suspend fun rawPost(path: String, body: JSONObject = JSONObject()): String = call("POST", path, body)
    /** Darf der angemeldete Benutzer diesen Titel löschen? (Recht „Medien löschen“ in Emby/Jellyfin) */
    suspend fun canDelete(itemId: String): Boolean =
        JSONObject(call("GET", "/Users/$userId/Items/$itemId?Fields=CanDelete")).optBoolean("CanDelete", false)

    suspend fun rawDelete(path: String): String = call("DELETE", path)

    /** Metadaten und Bilder eines Titels neu einlesen lassen (Administrator). */
    suspend fun refreshMetadata(itemId: String) {
        call(
            "POST",
            "/Items/$itemId/Refresh?Recursive=true&MetadataRefreshMode=FullRefresh&ImageRefreshMode=FullRefresh" +
                "&ReplaceAllMetadata=false&ReplaceAllImages=false",
            JSONObject()
        )
    }

    /** Zufällige, noch nicht gesehene Highlights mit Hintergrundbild – für das Banner auf der Startseite. */
    suspend fun heroItems(): List<EmbyItem> =
        parseItems(
            call(
                "GET",
                "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie,Series&SortBy=Random&Limit=8" +
                    "&IsPlayed=false&ImageTypes=Backdrop&Fields=Overview,Genres,ProductionYear,OfficialRating,CommunityRating" +
                    "&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Backdrop,Logo,Primary"
            )
        ).filter { it.backdropTag != null }

    /** Bibliotheken – plus die Sammlung „Weihnachtsfilme“ als eigene Kategorie gleich hinter Filme/Serien. */
    suspend fun libraries(): List<EmbyItem> {
        val views = parseItems(call("GET", "/Users/$userId/Views"))
        val xmas = runCatching { findCollection(Christmas.COLLECTION) }.getOrNull() ?: return views
        if (views.any { it.id == xmas.id }) return views
        val after = views.indexOfLast { it.collectionType == "tvshows" || it.collectionType == "movies" }
        return views.toMutableList().apply { add(if (after < 0) size else after + 1, xmas) }
    }

    suspend fun latest(): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items/Latest?Limit=30&Fields=$FIELDS"))

    /** Neueste Einträge einer Bibliothek – wie die Reihen „Neueste Filme“ in der Emby-App. */
    suspend fun latestIn(libraryId: String): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items/Latest?ParentId=$libraryId&Limit=24&Fields=$FIELDS"))

    /** Prüft, ob ein Cover geladen werden kann (für die Diagnose in den Einstellungen). */
    suspend fun testImage(): String = withContext(Dispatchers.IO) {
        val item = latest().firstOrNull() ?: return@withContext "Keine Einträge gefunden"
        val url = imageUrl(item.id, item.primaryTag)
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            val code = conn.responseCode
            runCatching { (if (code in 200..299) conn.inputStream else conn.errorStream)?.close() }
            "„${item.name}“: Bild-Tag ${item.primaryTag ?: "fehlt"}, " +
                "Antwort $code (${conn.contentType ?: "?"})\n$url"
        } catch (e: Exception) {
            "Fehler: ${e.message}\n$url"
        } finally {
            conn.disconnect()
        }
    }

    suspend fun resume(): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items/Resume?Limit=20&MediaTypes=Video&Fields=$FIELDS"))

    /**
     * Inhalt einer Bibliothek/eines Ordners.
     * Bibliotheken werden rekursiv durchsucht, damit Filme in Unterordnern
     * (z. B. Filme/Action/Alien/…) direkt als Filme mit Cover erscheinen.
     */
    /** Welche Typen eine Bibliothek rekursiv liefert – null = normale Ordneransicht (Staffeln, Folgen …). */
    fun libraryTypes(type: String?, collectionType: String?): String? = when {
            type == "Series" || type == "Season" || type == "BoxSet" -> null      // Staffeln/Folgen/Sammlung: direkte Kinder
            collectionType == "movies" -> "Movie"
            collectionType == "tvshows" -> "Series"
            collectionType == "boxsets" -> "BoxSet"
            collectionType == "music" -> "MusicAlbum"
            collectionType == "homevideos" -> "Video,Movie"
            type == "CollectionFolder" || type == "Folder" || type == "UserView" -> "Movie,Series,Video"
            else -> null
        }

    /** true für alle Bibliotheks- und Sammlungs-Reiter, in denen Filme/Serien sortiert werden dürfen. */
    fun isSortableFolder(type: String?, collectionType: String?): Boolean =
        libraryTypes(type, collectionType) != null || type == "BoxSet"

    /**
     * Inhalt einer Bibliothek in Etappen: erst eine kleine Seite (sofort sichtbar), dann der Rest.
     * [onPage] bekommt jeweils die gesamte bisherige Liste. [detailed] = mit Beschreibung und Genres (Listenansicht).
     */
    suspend fun browse(
        parentId: String,
        type: String?,
        collectionType: String?,
        sort: SortOption = SortOption.Name,
        descending: Boolean = false,
        unwatchedOnly: Boolean = false,
        detailed: Boolean = false,
        onPage: suspend (List<EmbyItem>) -> Unit = {},
    ): List<EmbyItem> {
        val include = libraryTypes(type, collectionType)
        if (include == null && type != "BoxSet") return children(parentId)
        // Weihnachts-Sammlung: auch die Folgen zeigen, die Emby selbst nicht in Sammlungen aufnimmt
        val extra = if (type == "BoxSet" && Christmas.isCollection(parentId)) Christmas.missingEpisodes(this).filter { !unwatchedOnly || !it.played } else emptyList()
        val query = "/Users/$userId/Items?ParentId=$parentId" +
            (if (include != null) "&Recursive=true&IncludeItemTypes=$include" else "") +
            "&SortBy=${sort.apiValue}&SortOrder=${if (descending) "Descending" else "Ascending"}" +
            (if (unwatchedOnly) "&Filters=IsUnplayed" else "") +
            "&Fields=$LIST_FIELDS${if (detailed) ",Overview,Genres" else ""}$LIST_IMAGES&EnableTotalRecordCount=false"
        // Zufällig: jede Anfrage würfelt neu – daher nicht aufteilen
        if (sort == SortOption.Random) return (parseItems(call("GET", query)) + extra).distinctBy { it.id }.let { if (extra.isEmpty()) it else it.shuffled() }
        val all = LinkedHashMap<String, EmbyItem>()   // doppelte Einträge an Seitengrenzen vermeiden
        var start = 0
        while (true) {
            val limit = if (start == 0) FIRST_PAGE else NEXT_PAGE
            val (items, delivered) = parsePage(call("GET", "$query&StartIndex=$start&Limit=$limit"))
            items.forEach { all[it.id] = it }
            start += delivered
            // Mehr als verlangt = Server kennt keine Seiten, dann ist schon alles da
            if (delivered != limit) return all.values.toList() + extra.filter { it.id !in all }
            onPage(all.values.toList())
        }
    }

    /** Auflösung, HDR, Ton und Untertitel für einige Titel (Cover-Plaketten). */
    suspend fun techInfo(ids: List<String>): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items?Ids=${ids.joinToString(",")}&Fields=MediaStreams,Video3DFormat,OfficialRating&EnableImages=false"))

    /** Titel anhand ihrer IDs (was der Benutzer nicht sehen darf, fehlt). */
    suspend fun byIds(ids: List<String>): List<EmbyItem> =
        ids.chunked(60).flatMap { parseItems(call("GET", "/Users/$userId/Items?Ids=${it.joinToString(",")}&Fields=$FIELDS")) }

    class TrailerInfo(val originalTitle: String?, val tmdbId: Int?, val imdbId: String?, val urls: List<Pair<String, String>>)

    /** Hinterlegte Trailer-Adressen (Adresse, Name), Originaltitel und TMDB-Kennung. */
    suspend fun trailerInfo(itemId: String): TrailerInfo {
        val o = JSONObject(call("GET", "/Users/$userId/Items/$itemId?Fields=RemoteTrailers,OriginalTitle,ProviderIds"))
        val list = o.optJSONArray("RemoteTrailers")
        val ids = o.optJSONObject("ProviderIds")
        fun id(name: String) = ids?.keys()?.asSequence()?.firstOrNull { it.equals(name, true) }?.let { ids.optString(it).trim() }
        return TrailerInfo(
            o.optString("OriginalTitle").ifBlank { null },
            id("Tmdb")?.toIntOrNull(),
            id("Imdb")?.takeIf { Regex("tt\\d+").matches(it) },
            (0 until (list?.length() ?: 0)).mapNotNull { i -> list!!.optJSONObject(i)?.let { it.optString("Url") to it.optString("Name") } },
        )
    }

    /** Trailer, die neben dem Film auf dem Server liegen. */
    suspend fun localTrailers(itemId: String): List<EmbyItem> =
        runCatching { parseItems(call("GET", "/Users/$userId/Items/$itemId/LocalTrailers")) }.getOrDefault(emptyList())

    /** Gesehen / ungesehen markieren. */
    suspend fun setPlayed(itemId: String, played: Boolean) {
        call(if (played) "POST" else "DELETE", "/Users/$userId/PlayedItems/$itemId", if (played) JSONObject() else null)
    }

    /**
     * Nächste Folge vorbereiten: Infos laden und die ersten Megabytes anfordern –
     * so ist die Festplatte wach und der Start geht schneller.
     */
    suspend fun warmUp(item: EmbyItem) = withContext(Dispatchers.IO) {
        runCatching {
            val src = mediaSource(item.id)
            val c = URL(directStreamUrl(item, src)).openConnection() as HttpURLConnection
            c.setRequestProperty("Range", "bytes=0-16777215")
            c.connectTimeout = 8000; c.readTimeout = 20000
            try {
                val buf = ByteArray(64 * 1024)
                c.inputStream.use { input -> while (input.read(buf) >= 0) Unit }
            } finally { c.disconnect() }
        }
    }

    /** Geschwindigkeitstest: lädt Testdaten vom Server, liefert die gelesenen Bytes. */
    suspend fun bitrateTest(size: Int): Long = withContext(Dispatchers.IO) {
        val c = URL("$api/Playback/BitrateTest?Size=$size&$keyName=$token").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 20000
        try {
            if (c.responseCode !in 200..299) throw EmbyException("Messung fehlgeschlagen (${c.responseCode})")
            var total = 0L
            val buf = ByteArray(64 * 1024)
            c.inputStream.use { input -> while (true) { val n = input.read(buf); if (n < 0) break; total += n } }
            total
        } finally { c.disconnect() }
    }

    /** Aus „Weiterschauen“ entfernen (gespeicherte Position löschen). */
    suspend fun removeFromResume(itemId: String) {
        // Emby 4.7+: eigener Befehl dafür
        if (!isJellyfin && runCatching { call("POST", "/Users/$userId/Items/$itemId/HideFromResume?Hide=true", JSONObject()) }.isSuccess) return
        // Sonst: Position auf 0 setzen
        val body = JSONObject().put("PlaybackPositionTicks", 0)
        if (isJellyfin && runCatching { call("POST", "/UserItems/$itemId/UserData?userId=$userId", body) }.isSuccess) return
        call("POST", "/Users/$userId/Items/$itemId/UserData", body)
    }

    /** Merkliste (Favoriten) */
    suspend fun setFavorite(itemId: String, favorite: Boolean) {
        call(if (favorite) "POST" else "DELETE", "/Users/$userId/FavoriteItems/$itemId", if (favorite) JSONObject() else null)
    }

    suspend fun favorites(): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items?Recursive=true&Filters=IsFavorite&IncludeItemTypes=Movie,Series,Episode&SortBy=DateCreated&SortOrder=Descending&Fields=$FIELDS"))

    /** Alle Genres der Mediathek (für die Sprachsuche). */
    suspend fun genres(): List<String> = runCatching {
        val arr = JSONObject(call("GET", "/Genres?UserId=$userId&Recursive=true&IncludeItemTypes=Movie,Series&SortBy=SortName"))
            .optJSONArray("Items") ?: JSONArray()
        (0 until arr.length()).map { arr.getJSONObject(it).optString("Name") }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    /** Personen-Id zu einem Namen (Schauspieler, Regie). */
    suspend fun personId(name: String): String? = runCatching {
        val arr = JSONObject(call("GET", "/Persons?UserId=$userId&SearchTerm=${URLEncoder.encode(name, "UTF-8")}&Limit=1"))
            .optJSONArray("Items") ?: JSONArray()
        arr.optJSONObject(0)?.optString("Id")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Gefilterte Suche (Sprachsuche): Typ, Genres, Jahre, Person, Bewertung, ungesehen, Sortierung. */
    suspend fun query(intent: VoiceIntent): List<EmbyItem> {
        val types = intent.type ?: "Movie,Series"
        val params = buildList {
            add("Recursive=true"); add("IncludeItemTypes=$types")
            if (intent.genres.isNotEmpty()) add("Genres=" + URLEncoder.encode(intent.genres.joinToString("|"), "UTF-8"))
            val from = intent.yearFrom; val to = intent.yearTo ?: intent.yearFrom
            if (from != null && to != null && to >= from && to - from <= 60) add("Years=" + (from..to).joinToString(","))
            intent.person?.let { n -> personId(n)?.let { add("PersonIds=$it") } }
            intent.minRating?.let { add("MinCommunityRating=$it") }
            if (intent.unwatched) add("IsPlayed=false")
            add(
                when (intent.sort) {
                    "bewertung" -> "SortBy=CommunityRating,SortName&SortOrder=Descending"
                    "neu" -> "SortBy=DateCreated,SortName&SortOrder=Descending"
                    "jahr" -> "SortBy=ProductionYear,SortName&SortOrder=Descending"
                    "zufall" -> "SortBy=Random"
                    "name" -> "SortBy=SortName&SortOrder=Ascending"
                    else -> "SortBy=CommunityRating,SortName&SortOrder=Descending"
                }
            )
            add("Limit=200"); add("Fields=$FIELDS")
        }
        val list = parseItems(call("GET", "/Users/$userId/Items?" + params.joinToString("&")))
        return intent.maxMinutes?.let { max -> list.filter { (it.runtimeMinutes ?: 0) in 1..max } } ?: list
    }

    // ---- Sammlungen (z. B. „🎄 Weihnachtsfilme“) ----

    /** Alle Filme der Bibliothek als TMDB-ID → Server-ID. */
    suspend fun moviesByTmdb(): Map<Int, String> {
        val arr = JSONObject(call("GET", "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie&Fields=ProviderIds&EnableImages=false"))
            .optJSONArray("Items") ?: JSONArray()
        val out = HashMap<Int, String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ids = o.optJSONObject("ProviderIds") ?: continue
            val tmdb = (ids.optString("Tmdb").ifBlank { ids.optString("tmdb") }).toIntOrNull() ?: continue
            out[tmdb] = o.optString("Id")
        }
        return out
    }

    /** Filme, deren Titel nach Weihnachten klingt (falls Seerr fehlt oder etwas nicht erkennt). */
    suspend fun searchMovies(term: String): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie&SearchTerm=${java.net.URLEncoder.encode(term, "UTF-8")}&Fields=$FIELDS"))

    /** Sammlung mit genau diesem Namen suchen. */
    suspend fun findCollection(name: String): EmbyItem? =
        parseItems(call("GET", "/Users/$userId/Items?Recursive=true&IncludeItemTypes=BoxSet&SearchTerm=${java.net.URLEncoder.encode(name, "UTF-8")}&Fields=$FIELDS"))
            .firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?.also { if (name == Christmas.COLLECTION) Christmas.remember(it.id) }

    /** Neue Sammlung anlegen (Administrator). Liefert die ID. */
    suspend fun createCollection(name: String, ids: List<String>): String {
        val json = call("POST", "/Collections?Name=${java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")}&IsLocked=false&Ids=${ids.joinToString(",")}", JSONObject())
        return JSONObject(json).optString("Id")
    }

    /** Filme zu einer Sammlung hinzufügen (in Paketen, damit die Adresse nicht zu lang wird). */
    suspend fun addToCollection(collectionId: String, ids: List<String>) {
        ids.chunked(40).forEach { call("POST", "/Collections/$collectionId/Items?Ids=${it.joinToString(",")}", JSONObject()) }
    }

    /** Inhalt einer Sammlung. */
    suspend fun collectionItems(collectionId: String): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items?ParentId=$collectionId&SortBy=SortName&Fields=$FIELDS"))

    /** Nur die IDs einer Sammlung – ohne Kinder-Filter. */
    suspend fun collectionIds(collectionId: String): Set<String> =
        JSONObject(call("GET", "/Users/$userId/Items?ParentId=$collectionId&EnableImages=false")).objects("Items").map { it.getString("Id") }.toSet()

    /** Alle Favoriten des Benutzers, frisch vom Server. */
    suspend fun favoritesAll(sortBy: String = "SortName", descending: Boolean = false): List<EmbyItem> =
        parseItems(call("GET", "/Users/$userId/Items?Recursive=true&Filters=IsFavorite&IncludeItemTypes=Movie,Series,Season,Episode,BoxSet,Video" +
            "&SortBy=$sortBy&SortOrder=${if (descending) "Descending" else "Ascending"}&Fields=$FIELDS"))

    /** Lieblings-Schauspieler (als Favorit markierte Personen). */
    suspend fun favoritePeople(): List<Person> = runCatching {
        val arr = JSONObject(call("GET", "/Users/$userId/Items?Recursive=true&Filters=IsFavorite&IncludeItemTypes=Person&SortBy=SortName"))
            .optJSONArray("Items") ?: JSONArray()
        (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            Person(o.getString("Id"), o.optString("Name"), null, "Actor", o.optJSONObject("ImageTags")?.optString("Primary")?.ifBlank { null })
        }
    }.getOrDefault(emptyList())

    /** Nächste ungesehene Folge einer Serie. */
    suspend fun nextUp(seriesId: String): EmbyItem? =
        parseItems(call("GET", "/Shows/NextUp?SeriesId=$seriesId&UserId=$userId&Limit=1&Fields=$FIELDS")).firstOrNull()

    /** Alle Folgen einer Serie. */
    suspend fun episodes(seriesId: String): List<EmbyItem> =
        parseItems(call("GET", "/Shows/$seriesId/Episodes?UserId=$userId&Fields=$FIELDS"))

    /**
     * Echte Medienquelle des Titels (ID + Containerformat).
     * Emby braucht die richtige MediaSourceId – die ist nicht immer gleich der Item-ID.
     */
    suspend fun mediaSource(itemId: String): MediaSourceInfo? = runCatching {
        val o = JSONObject(call("GET", "/Users/$userId/Items/$itemId?Fields=MediaSources"))
        mediaSourcesFrom(o, itemId).getOrNull(VersionChoice.indexIn(o, VersionChoice[itemId]))
    }.getOrNull()

    /** Alle Versionen eines Titels (z. B. 4K und 1080p); die erste ist der Standard des Servers. */
    suspend fun mediaSources(itemId: String): List<MediaSourceInfo> =
        mediaSourcesFrom(JSONObject(call("GET", "/Users/$userId/Items/$itemId?Fields=MediaSources")), itemId)

    /** Daten als Bytes holen; null, wenn es sie nicht gibt. */
    suspend fun fetch(path: String): ByteArray? = withContext(Dispatchers.IO) { runCatching { open(path) { it.readBytes() } }.getOrNull() }

    /** Daten in eine Datei laden (erst vollständig unter Zwischennamen). false = nicht vorhanden oder abgebrochen. */
    suspend fun fetchTo(path: String, file: java.io.File): Boolean = withContext(Dispatchers.IO) {
        val part = java.io.File(file.path + ".part")
        runCatching { open(path) { input -> part.outputStream().use { input.copyTo(it) } }; part.renameTo(file) }
            .getOrDefault(false).also { if (!it) part.delete() }
    }

    private fun <T> open(path: String, read: (java.io.InputStream) -> T): T {
        val conn = URL(api + path).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            if (isJellyfin) conn.setRequestProperty("Authorization", authHeader())
            else {
                conn.setRequestProperty("X-Emby-Authorization", authHeader())
                token?.let { conn.setRequestProperty("X-Emby-Token", it) }
            }
            if (conn.responseCode !in 200..299) throw EmbyException("Serverfehler (${conn.responseCode})")
            return conn.inputStream.use(read)
        } finally { conn.disconnect() }
    }

    /** Laufende Wiedergaben und verbundene Geräte (alle nur für Administratoren). */
    suspend fun sessions(): List<SessionInfo> = try {
        ServerStatusParser.sessions(JSONArray(call("GET", "/Sessions?ActiveWithinSeconds=960")))
    } catch (e: EmbyException) {
        if (e.message?.contains("401") == true || e.message?.contains("403") == true || e.message?.contains("Anmeldung") == true)
            throw EmbyException("Nur Administratoren sehen alle Wiedergaben auf dem Server")
        else throw e
    }

    /** Servername, Version und Anzahl der Medien. */
    suspend fun serverInfo(): ServerInfo {
        val info = runCatching { JSONObject(call("GET", "/System/Info")) }
            .getOrElse { JSONObject(call("GET", "/System/Info/Public")) }
        val counts = runCatching { JSONObject(call("GET", "/Items/Counts?UserId=$userId")) }.getOrNull()
        return ServerInfo(
            name = info.str("ServerName") ?: "Emby-Server",
            version = info.str("Version") ?: "?",
            os = info.str("OperatingSystemDisplayName") ?: info.str("OperatingSystem"),
            movies = counts?.int("MovieCount"),
            series = counts?.int("SeriesCount"),
            episodes = counts?.int("EpisodeCount"),
        )
    }

    /** Text-Untertitel + Anzahl Bild-Untertitel (für die Übersicht auf der Detailseite). */
    suspend fun subtitleOverview(itemId: String): Pair<List<SubtitleTrack>, Int> {
        val o = JSONObject(call("GET", "/Users/$userId/Items/$itemId?Fields=MediaSources,MediaStreams"))
        return Subtitles.tracksFrom(o) to Subtitles.imageTrackCount(o)
    }

    /** Text-Untertitelspuren eines Films/einer Folge. */
    suspend fun subtitleTracks(itemId: String): List<SubtitleTrack> =
        Subtitles.tracksFrom(JSONObject(call("GET", "/Users/$userId/Items/$itemId?Fields=MediaSources,MediaStreams")))

    /** Direkte URL einer Untertitelspur (für den Player). */
    fun subtitleUrl(itemId: String, track: SubtitleTrack): String =
        "$api/Videos/$itemId/${track.mediaSourceId}/Subtitles/${track.index}/Stream.srt?$keyName=$token"

    /** Untertitel als SRT (Emby wandelt ASS/VTT usw. automatisch um). */
    suspend fun subtitleSrt(itemId: String, track: SubtitleTrack): String =
        call("GET", "/Videos/$itemId/${track.mediaSourceId}/Subtitles/${track.index}/Stream.srt")

    /** Alle Filme und Serien des Benutzers – Grundlage für die KI-Empfehlungen. */
    suspend fun catalog(): List<EmbyItem> =
        parseItems(
            call(
                "GET",
                "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie,Series&SortBy=SortName" +
                    "&Fields=Genres,ProductionYear,CommunityRating,OfficialRating,Path,PremiereDate" +
                    "&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop,Thumb"
            )
        )

    /** Alle Serienfolgen des Benutzers (seitenweise geladen) – für KI-Folgensuchen wie Weihnachts-/Halloweenfolgen. */
    suspend fun allEpisodes(): List<EmbyItem> {
        val out = ArrayList<EmbyItem>()
        var start = 0
        val page = 1500
        while (true) {
            val raw = call(
                "GET",
                "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Episode&SortBy=SeriesName,ParentIndexNumber,IndexNumber&SortOrder=Ascending" +
                    "&StartIndex=$start&Limit=$page" +
                    "&Fields=Overview,ProductionYear,CommunityRating,OfficialRating,PrimaryImageAspectRatio,PremiereDate" +
                    "&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop,Thumb"
            )
            val (items, delivered) = parsePage(raw)
            out += items
            if (delivered < page) break
            start += page
        }
        return out
    }

    suspend fun children(parentId: String): List<EmbyItem> =
        parseItems(
            call(
                "GET",
                "/Users/$userId/Items?ParentId=$parentId&SortBy=ParentIndexNumber,IndexNumber,SortName" +
                    "&SortOrder=Ascending&Fields=$FIELDS"
            )
        )

    suspend fun search(query: String, sort: SortOption? = null, descending: Boolean = false): List<EmbyItem> =
        parseItems(
            call(
                "GET",
                "/Users/$userId/Items?SearchTerm=${enc(query)}&Recursive=true&Limit=60" +
                    "&IncludeItemTypes=Movie,Series,Episode" +
                    (sort?.let { "&SortBy=${it.apiValue}&SortOrder=${if (descending) "Descending" else "Ascending"}" } ?: "") +
                    "&Fields=$FIELDS"
            )
        )

    /** Alle Filme und Serien mit dieser Person aus der eigenen Sammlung. */
    suspend fun personItems(
        personId: String,
        sort: SortOption = SortOption.Year,
        descending: Boolean = true,
    ): List<EmbyItem> =
        parseItems(
            call(
                "GET",
                "/Users/$userId/Items?PersonIds=$personId&Recursive=true&IncludeItemTypes=Movie,Series" +
                    "&SortBy=${sort.apiValue}&SortOrder=${if (descending) "Descending" else "Ascending"}&Fields=$FIELDS"
            )
        )

    /** Personen-Details (Foto, Biografie). */
    suspend fun person(personId: String): EmbyItem =
        EmbyItem.from(JSONObject(call("GET", "/Users/$userId/Items/$personId?Fields=Overview")))

    /** Minimaler Eintrag nur mit ID – öffnet die Detailseite, die den Rest selbst lädt. */
    fun stub(id: String) = EmbyItem(
        id = id, name = "", type = "Movie", isFolder = false, overview = null, year = null, runTimeTicks = null,
        videoType = null, isoType = null, path = null, primaryTag = null, backdropTag = null, collectionType = null,
        seriesName = null, indexNumber = null, parentIndexNumber = null,
    )

    /** Item inklusive Besetzung. */
    suspend fun itemWithPeople(id: String): EmbyItem =
        EmbyItem.from(JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=$FIELDS,People")))

    suspend fun item(id: String): EmbyItem =
        EmbyItem.from(JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=$FIELDS")))

    /** Kennungen bei IMDb, TMDB …  */
    suspend fun providerIds(id: String): Map<String, String> =
        JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=ProviderIds")).optJSONObject("ProviderIds")
            ?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()

    // ---- URLs für Bilder und Wiedergabe ----

    fun imageUrl(itemId: String, tag: String?, type: String = "Primary", maxHeight: Int = 450): String =
        "$api/Items/$itemId/Images/$type?maxHeight=$maxHeight&quality=90" +
            (tag?.let { "&tag=$it" } ?: "") + (token?.let { "&$keyName=$it" } ?: "")

    /** Originaldatei ohne Umwandlung (schnell, beste Qualität). */
    fun directStreamUrl(item: EmbyItem, source: MediaSourceInfo? = null): String =
        "$api/Videos/${item.id}/stream${source?.container?.let { ".$it" } ?: ""}?Static=true" +
            (source?.let { "&MediaSourceId=${it.id}" } ?: "") +
            "&DeviceId=$deviceId" + (token?.let { "&$keyName=$it" } ?: "")

    /** Vom Server umgewandelt (HLS) – für DVD-/BD-Ordner und problematische Formate. */
    fun hlsUrl(
        item: EmbyItem,
        videoBitrate: Int = 10_000_000,
        source: MediaSourceInfo? = null,
        playSessionId: String = UUID.randomUUID().toString(),
        audioStreamIndex: Int? = null,
    ): String =
        "$api/Videos/${item.id}/master.m3u8?" + (source?.let { "MediaSourceId=${it.id}&" } ?: "") +
            "VideoCodec=h264&AudioCodec=aac,mp3&VideoBitrate=$videoBitrate&AudioBitrate=192000" +
            (audioStreamIndex?.let { "&AudioStreamIndex=$it" } ?: "") +
            "&MaxAudioChannels=2&DeviceId=$deviceId&PlaySessionId=$playSessionId" + (token?.let { "&$keyName=$it" } ?: "")

    /** Kurzer Tonausschnitt als MP3 ab einer Position (für die Song-Erkennung). */
    fun audioSnippetUrl(itemId: String, startMs: Long): String =
        "$api/Videos/$itemId/stream.mp3?AudioCodec=mp3&AudioBitrate=128000&MaxAudioChannels=2" +
            "&StartTimeTicks=${startMs * 10_000}&DeviceId=$deviceId&PlaySessionId=${UUID.randomUUID()}" +
            (token?.let { "&$keyName=$it" } ?: "")

    /** Kleinere Download-Version: vom Server auf H.264 720p ~2 Mbit/s umgewandelt. */
    fun compactDownloadUrl(item: EmbyItem, source: MediaSourceInfo? = null, audioStreamIndex: Int? = null): String =
        "$api/Videos/${item.id}/stream.mp4?" + (source?.let { "MediaSourceId=${it.id}&" } ?: "") +
            "VideoCodec=h264&AudioCodec=aac&VideoBitrate=2000000&AudioBitrate=128000&MaxAudioChannels=2" +
            (audioStreamIndex?.let { "&AudioStreamIndex=$it" } ?: "") +
            "&MaxWidth=1280&MaxHeight=720&DeviceId=$deviceId" + (token?.let { "&$keyName=$it" } ?: "")

    /**
     * Rohe ISO-Datei für die VLC-Engine (mit Menü).
     * Der Emby-Benutzer braucht dafür die Berechtigung „Medien herunterladen“.
     */
    fun discUrl(item: EmbyItem, source: MediaSourceInfo? = null): String {
        // Andere Version: Sie ist auf dem Server ein eigener Eintrag
        val other = source?.takeIf { it.alternate }
        val id = other?.let { it.itemId ?: if (isJellyfin) it.id else null } ?: item.id
        return "$api/Items/$id/Download" + listOfNotNull(token?.let { "$keyName=$it" }, other?.let { "mediaSourceId=${it.id}" })
            .joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    }
}

/** Sortierungen wie in der Emby-App. defaultDescending = sinnvolle Standardrichtung. */
enum class SortOption(val label: String, val apiValue: String, val defaultDescending: Boolean) {
    Name("Name", "SortName", false),
    DateAdded("Hinzugefügt", "DateCreated,SortName", true),
    Year("Jahr", "ProductionYear,PremiereDate,SortName", true),
    LastEpisodeAdded("Letzte Folge hinzugefügt", "DateLastContentAdded,DateCreated,SortName", true),
    Runtime("Laufzeit", "Runtime,SortName", false),
    Rating("Bewertung", "CommunityRating,SortName", true),
    DatePlayed("Zuletzt gesehen", "DatePlayed,SortName", true),
    PlayCount("Wiedergaben", "PlayCount,SortName", true),
    Random("Zufällig", "Random", false),
}

/** Alle „MediaSources“ einer Emby-Antwort. */
internal fun mediaSourcesFrom(item: JSONObject, itemId: String): List<MediaSourceInfo> {
    val arr = item.optJSONArray("MediaSources") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { index ->
        val src = arr.optJSONObject(index) ?: return@mapNotNull null
        val streams = src.optJSONArray("MediaStreams")
        val all = (0 until (streams?.length() ?: 0)).map { streams!!.getJSONObject(it) }
        val video = all.firstOrNull { it.optString("Type") == "Video" }
        val audios = all.filter { it.optString("Type") == "Audio" }
        val audio = audios.firstOrNull { it.optBoolean("IsDefault") } ?: audios.firstOrNull()
        val tracks = audios.mapIndexed { idx, a ->
            AudioTrackInfo(
                streamIndex = a.optInt("Index", idx),
                audioOrdinal = idx,
                language = a.str("Language")?.lowercase(),
                title = a.str("Title"),
                displayTitle = a.str("DisplayTitle"),
                codec = a.str("Codec")?.lowercase(),
                channels = a.optInt("Channels").takeIf { it > 0 },
                profile = a.str("Profile"),
                isDefault = a.optBoolean("IsDefault", false),
            )
        }
        MediaSourceInfo(
            id = src.str("Id") ?: itemId,
            container = src.str("Container")?.substringBefore(',')?.lowercase(),
            bitrate = src.optLong("Bitrate").takeIf { it > 0 },
            videoCodec = video?.str("Codec")?.lowercase(),
            videoProfile = video?.str("Profile"),
            bitDepth = video?.optInt("BitDepth")?.takeIf { it > 0 },
            width = video?.optInt("Width")?.takeIf { it > 0 },
            height = video?.optInt("Height")?.takeIf { it > 0 },
            fps = (video?.optDouble("RealFrameRate")?.takeIf { !it.isNaN() && it > 0 }
                ?: video?.optDouble("AverageFrameRate")?.takeIf { !it.isNaN() && it > 0 })?.toFloat(),
            videoRange = video?.str("VideoRange") ?: video?.str("VideoRangeType"),
            audioCodec = audio?.str("Codec")?.lowercase(),
            audioChannels = audio?.optInt("Channels")?.takeIf { it > 0 },
            audioProfile = audio?.str("Profile"),
            audioTracks = tracks,
            name = src.str("Name"),
            path = src.str("Path"),
            sizeBytes = src.optLong("Size").takeIf { it > 0 },
            itemId = src.str("ItemId"),
            videoType = src.str("VideoType"),
            isoType = src.str("IsoType"),
            alternate = index > 0,
        )
    }
}

/** Sprachkürzel („ger“, „en“ …) → deutscher Name; null, wenn unbekannt oder nicht angegeben. */
fun languageLabelOf(language: String?): String? =
    when (val code = language?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "und" }) {
        null -> null
        "de", "deu", "ger" -> "Deutsch"
        "en", "eng" -> "Englisch"
        "fr", "fra", "fre" -> "Französisch"
        "es", "spa" -> "Spanisch"
        "it", "ita" -> "Italienisch"
        "ja", "jpn" -> "Japanisch"
        "ko", "kor" -> "Koreanisch"
        "ru", "rus" -> "Russisch"
        "tr", "tur" -> "Türkisch"
        "pt", "por" -> "Portugiesisch"
        "pl", "pol" -> "Polnisch"
        "nl", "nld", "dut" -> "Niederländisch"
        else -> runCatching { java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.GERMANY) }
            .getOrNull()?.takeIf { it.isNotBlank() && !it.equals(code, true) }
            ?: code.uppercase()
    }

/** Eine Tonspur eines Films oder einer Serienfolge. */
data class AudioTrackInfo(
    val streamIndex: Int,
    /** 0-basierter Index unter den Tonspuren (für ExoPlayer / VLC). */
    val audioOrdinal: Int,
    val language: String?,
    val title: String?,
    val displayTitle: String?,
    val codec: String?,
    val channels: Int?,
    val profile: String?,
    val isDefault: Boolean,
) {
    val languageLabel: String? get() = languageLabelOf(language)

    /** Passt die Spur zur gewünschten Sprache? Ohne Sprachangabe in der Datei zählt der Spurname. */
    fun isLanguage(want: String): Boolean {
        val codes = languageCodes(want)
        val own = language?.trim()?.lowercase()?.substringBefore('-')?.takeIf { it.isNotBlank() && it != "und" }
        if (own != null) return own in codes
        val name = "${title.orEmpty()} ${displayTitle.orEmpty()}".lowercase()
        return name.split(Regex("[^\\p{L}]+")).any { it in codes }
    }

    /** Kommentar- und Hörfilm-Spuren nie von selbst nehmen, wenn es eine normale Spur gibt. */
    private val isExtra: Boolean
        get() = "${title.orEmpty()} ${displayTitle.orEmpty()}".lowercase().let { n ->
            listOf("kommentar", "commentary", "audiodeskription", "audio description", "hörfilm", "descriptive").any { it in n }
        }

    companion object {
        private fun languageCodes(lang: String): Set<String> = when (val l = lang.trim().lowercase().substringBefore('-')) {
            "de", "deu", "ger" -> setOf("de", "deu", "ger", "deutsch", "german")
            "en", "eng" -> setOf("en", "eng", "englisch", "english")
            "fr", "fra", "fre" -> setOf("fr", "fra", "fre")
            "es", "spa" -> setOf("es", "spa")
            "it", "ita" -> setOf("it", "ita")
            "ja", "jpn" -> setOf("ja", "jpn")
            else -> setOf(l)
        }

        /** Beste Spur zuerst: normale vor Kommentar/Hörfilm, dann Standardspur, sonst Reihenfolge der Datei. */
        internal val BEST_FIRST: Comparator<AudioTrackInfo> =
            compareBy<AudioTrackInfo>({ it.isExtra }, { !it.isDefault }, { it.audioOrdinal })
    }

    /** „Deutsch“, „Englisch (Kommentar)“ … */
    val nameLabel: String
        get() {
            val base = languageLabel ?: title?.takeIf { it.isNotBlank() } ?: "Spur ${audioOrdinal + 1}"
            return if (isExtra && languageLabel != null) "$base (${if (isDescriptive) "Hörfilm" else "Kommentar"})" else base
        }

    private val isDescriptive: Boolean
        get() = "${title.orEmpty()} ${displayTitle.orEmpty()}".lowercase().let { n ->
            listOf("audiodeskription", "audio description", "hörfilm", "descriptive").any { it in n }
        }

    val channelLabel: String?
        get() = when (channels) { 8 -> "7.1"; 6 -> "5.1"; 2 -> "Stereo"; 1 -> "Mono"; else -> channels?.let { "$it Kanäle" } }

    val shortLabel: String
        get() {
            val base = languageLabel ?: title?.takeIf { it.isNotBlank() } ?: "Spur ${audioOrdinal + 1}"
            val ch = when (channels) {
                8 -> "7.1"
                6 -> "5.1"
                2 -> "Stereo"
                1 -> "Mono"
                else -> channels?.let { "${it}ch" }
            }
            val fmt = listOfNotNull(codec?.uppercase(), ch).joinToString(" ")
            return if (fmt.isNotBlank()) "$base · $fmt" else base
        }
}

/** Medienquelle eines Titels. */
data class MediaSourceInfo(
    val id: String,
    val container: String?,
    val bitrate: Long? = null,
    val videoCodec: String? = null,
    val videoProfile: String? = null,
    val bitDepth: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Float? = null,
    val videoRange: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val audioProfile: String? = null,
    val audioTracks: List<AudioTrackInfo> = emptyList(),
    // Versionen eines Titels
    val name: String? = null,
    val path: String? = null,
    val sizeBytes: Long? = null,
    /** Eintrag auf dem Server, zu dem diese Datei gehört (nur Emby) */
    val itemId: String? = null,
    val videoType: String? = null,
    val isoType: String? = null,
    /** Nicht die Standard-Version des Servers */
    val alternate: Boolean = false,
) {
    /** Nach der Breite, weil Breitbildfilme weniger Zeilen haben (1920×800 ist trotzdem 1080p) */
    val resolutionLabel: String?
        get() {
            val w = width ?: 0
            val h = height ?: 0
            return when {
                w <= 0 && h <= 0 -> null
                w >= 3200 || h >= 2000 -> "4K"
                w >= 2400 || h >= 1300 -> "1440p"
                w >= 1800 || h >= 1000 -> "1080p"
                w >= 1200 || h >= 700 -> "720p"
                h > 0 -> "${h}p"
                else -> null
            }
        }

    val rangeLabel: String? get() = when { isDolbyVision -> "Dolby Vision"; isHdr -> "HDR"; else -> null }

    fun withTrack(track: AudioTrackInfo): MediaSourceInfo = copy(
        audioCodec = track.codec ?: audioCodec,
        audioChannels = track.channels ?: audioChannels,
        audioProfile = track.profile ?: audioProfile,
    )

    /** Beste Tonspur in der gewünschten Sprache; null = keine vorhanden oder „Original“ gewählt. */
    fun trackForLanguage(lang: String): AudioTrackInfo? =
        if (lang.isBlank() || lang == "orig") null
        else audioTracks.filter { it.isLanguage(lang) }.minWithOrNull(AudioTrackInfo.BEST_FIRST)

    /**
     * Tonspur für die Wiedergabe: eigene Auswahl am Titel/an der Serie, sonst die Sprache aus den Einstellungen (Deutsch).
     * Bei Serien zählt die Sprache mehr als die Spurnummer, weil die Reihenfolge je Folge anders sein kann.
     */
    fun resolveTrack(pref: Settings.AudioTrackPref?, defaultLang: String): AudioTrackInfo? {
        if (pref == null) return trackForLanguage(defaultLang)
        val lang = pref.language
            ?: return audioTracks.firstOrNull { it.streamIndex == pref.streamIndex }
                ?: audioTracks.getOrNull(pref.audioOrdinal)
                ?: trackForLanguage(defaultLang)
        return audioTracks.firstOrNull { it.streamIndex == pref.streamIndex && it.isLanguage(lang) }
            ?: audioTracks.firstOrNull { it.audioOrdinal == pref.audioOrdinal && it.isLanguage(lang) }
            ?: trackForLanguage(lang)
            ?: trackForLanguage(defaultLang)
    }

    /** Tonspuren für die Anzeige: gewünschte Sprache zuerst, Rest wie in der Datei. */
    fun tracksFor(lang: String): List<AudioTrackInfo> =
        if (lang.isBlank() || lang == "orig") audioTracks else audioTracks.sortedBy { !it.isLanguage(lang) }

    val isHdr: Boolean get() = videoRange?.let { it.contains("HDR", true) || it.contains("DOVI", true) || it.contains("HLG", true) } == true
    val isDolbyVision: Boolean get() = videoRange?.contains("DOVI", true) == true || videoProfile?.contains("dolby", true) == true
}

/** Zähler zum Neuladen von Listen nach Änderungen (z. B. aus Weiterschauen entfernt). */
object DataRefresh {
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    fun bump() { version++ }
}
