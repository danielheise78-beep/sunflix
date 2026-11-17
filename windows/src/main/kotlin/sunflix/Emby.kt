package sunflix

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class ServerException(msg: String) : Exception(msg)

data class Item(
    val id: String,
    val name: String,
    val type: String,
    val isFolder: Boolean,
    val collectionType: String?,
    val year: Int?,
    val overview: String?,
    val runtimeMin: Int?,
    val primaryTag: String?,
    val thumbTag: String?,
    val backdropId: String?,
    val backdropTag: String?,
    val seriesName: String?,
    val seriesId: String?,
    val seriesPrimaryTag: String?,
    val index: Int?,
    val parentIndex: Int?,
    val resumeMs: Long,
    val playedPercent: Double?,
    val played: Boolean,
    val favorite: Boolean,
    val rating: Double?,
    val officialRating: String?,
    val genres: List<String>,
    val path: String?,
    val videoType: String?,
    val container: String?,
    val childCount: Int?,
) {
    val isDisc: Boolean
        get() = videoType in setOf("Iso", "Dvd", "BluRay") || path?.lowercase()?.endsWith(".iso") == true
    val isPlayable: Boolean get() = !isFolder && type !in setOf("Series", "Season", "BoxSet", "CollectionFolder", "UserView")

    /** Zeile unter dem Cover */
    val subtitle: String?
        get() = when (type) {
            "Episode" -> listOfNotNull(seriesName, if (parentIndex != null && index != null) "S$parentIndex · F$index" else null).joinToString(" · ")
            "Series" -> listOfNotNull(year?.toString(), childCount?.let { "$it Staffeln" }).joinToString(" · ").ifEmpty { null }
            else -> year?.toString()
        }

    companion object {
        fun from(o: JSONObject): Item {
            val tags = o.optJSONObject("ImageTags")
            val ud = o.optJSONObject("UserData")
            val bd = o.optJSONArray("BackdropImageTags")
            val pbd = o.optJSONArray("ParentBackdropImageTags")
            val ownBackdrop = bd?.optString(0)?.takeIf { it.isNotEmpty() }
            return Item(
                id = o.getString("Id"),
                name = o.optString("Name"),
                type = o.optString("Type"),
                isFolder = o.optBoolean("IsFolder"),
                collectionType = o.s("CollectionType"),
                year = o.optInt("ProductionYear").takeIf { it > 0 },
                overview = o.s("Overview"),
                runtimeMin = o.optLong("RunTimeTicks").takeIf { it > 0 }?.let { (it / 600_000_000).toInt() },
                primaryTag = tags?.s("Primary"),
                thumbTag = tags?.s("Thumb"),
                backdropId = if (ownBackdrop != null) o.getString("Id") else o.s("ParentBackdropItemId"),
                backdropTag = ownBackdrop ?: pbd?.optString(0)?.takeIf { it.isNotEmpty() },
                seriesName = o.s("SeriesName"),
                seriesId = o.s("SeriesId"),
                seriesPrimaryTag = o.s("SeriesPrimaryImageTag"),
                index = if (o.has("IndexNumber")) o.optInt("IndexNumber") else null,
                parentIndex = if (o.has("ParentIndexNumber")) o.optInt("ParentIndexNumber") else null,
                resumeMs = (ud?.optLong("PlaybackPositionTicks") ?: 0L) / 10_000,
                playedPercent = ud?.optDouble("PlayedPercentage")?.takeIf { !it.isNaN() },
                played = ud?.optBoolean("Played") ?: false,
                favorite = ud?.optBoolean("IsFavorite") ?: false,
                rating = o.optDouble("CommunityRating").takeIf { !it.isNaN() && it > 0 },
                officialRating = o.s("OfficialRating"),
                genres = o.optJSONArray("Genres")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
                path = o.s("Path"),
                videoType = o.s("VideoType"),
                container = o.s("Container"),
                childCount = o.optInt("ChildCount").takeIf { it > 0 },
            )
        }
    }
}

private fun JSONObject.s(k: String): String? = if (has(k) && !isNull(k)) optString(k).takeIf { it.isNotEmpty() } else null

data class Login(val userId: String, val token: String, val userName: String)

enum class Sort(val label: String, val key: String, val desc: Boolean) {
    Name("Name", "SortName", false),
    Added("Hinzugefügt", "DateCreated,SortName", true),
    Year("Jahr", "ProductionYear,PremiereDate,SortName", true),
    Rating("Bewertung", "CommunityRating,SortName", true),
    Runtime("Laufzeit", "Runtime,SortName", false),
    Random("Zufall", "Random", false),
}

/** Emby/Jellyfin-REST-Client. */
class Client(serverUrl: String, private val deviceId: String, val userId: String? = null, val token: String? = null) {
    val baseUrl = normalize(serverUrl)
    @Volatile private var jellyfin: Boolean? = null
    val isJellyfin get() = jellyfin == true
    private val api get() = if (isJellyfin) baseUrl else "$baseUrl/emby"
    private val keyName get() = if (isJellyfin) "ApiKey" else "api_key"

    companion object {
        const val FIELDS = "Overview,Path,Genres,ProductionYear,CommunityRating,OfficialRating,PrimaryImageAspectRatio,Container,VideoType,ChildCount" +
            "&EnableImageTypes=Primary,Backdrop,Thumb&ImageTypeLimit=1&EnableUserData=true"

        fun normalize(url: String): String {
            var u = url.trim().trimEnd('/')
            if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "http://$u"
            if (u.endsWith("/emby", true)) u = u.dropLast(5)
            return u
        }

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }

    private fun auth() = "MediaBrowser Client=\"Sunflix Windows\", Device=\"Windows\", DeviceId=\"$deviceId\", Version=\"$APP_VERSION\"" +
        (token?.let { ", Token=\"$it\"" } ?: "")

    /** Einmalig erkennen, ob Emby oder Jellyfin. */
    suspend fun detect() = withContext(Dispatchers.IO) {
        if (jellyfin != null) return@withContext
        for (u in listOf("$baseUrl/System/Info/Public", "$baseUrl/emby/System/Info/Public")) {
            val r = runCatching {
                val c = URL(u).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                try {
                    if (c.responseCode in 200..299)
                        JSONObject(c.inputStream.bufferedReader().readText()).optString("ProductName").contains("Jellyfin", true)
                    else null
                } finally { c.disconnect() }
            }.getOrNull()
            if (r != null) { jellyfin = r; return@withContext }
        }
        throw ServerException("Server nicht erreichbar – Adresse prüfen")
    }

    suspend fun call(method: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        detect()
        val c = URL(api + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 10_000; c.readTimeout = 30_000
            c.setRequestProperty("Accept", "application/json")
            if (isJellyfin) c.setRequestProperty("Authorization", auth())
            else {
                c.setRequestProperty("X-Emby-Authorization", auth())
                token?.let { c.setRequestProperty("X-Emby-Token", it) }
            }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            if (code !in 200..299) throw ServerException(
                when (code) {
                    401 -> "Anmeldung fehlgeschlagen – Benutzer oder Passwort falsch"
                    404 -> "Nicht gefunden (404)"
                    else -> "Serverfehler ($code)"
                }
            )
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun items(json: String): List<Item> {
        val t = json.trimStart()
        val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("Items") ?: JSONArray()
        return List(arr.length()) { Item.from(arr.getJSONObject(it)) }
    }

    suspend fun login(user: String, pw: String): Login {
        val o = JSONObject(call("POST", "/Users/AuthenticateByName", JSONObject().put("Username", user).put("Pw", pw)))
        val u = o.getJSONObject("User")
        return Login(u.getString("Id"), o.getString("AccessToken"), u.optString("Name", user))
    }

    suspend fun libraries() = items(call("GET", "/Users/$userId/Views"))
    suspend fun resume() = items(call("GET", "/Users/$userId/Items/Resume?Limit=24&MediaTypes=Video&Fields=$FIELDS"))
    suspend fun nextUp() = items(call("GET", "/Shows/NextUp?UserId=$userId&Limit=24&Fields=$FIELDS"))
    suspend fun latest(parentId: String) = items(call("GET", "/Users/$userId/Items/Latest?ParentId=$parentId&Limit=24&Fields=$FIELDS"))
    suspend fun favorites() = items(call("GET", "/Users/$userId/Items?Recursive=true&Filters=IsFavorite&IncludeItemTypes=Movie,Series&SortBy=SortName&Fields=$FIELDS"))
    suspend fun item(id: String) = Item.from(JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=$FIELDS")))
    suspend fun similar(id: String) = items(call("GET", "/Items/$id/Similar?UserId=$userId&Limit=18&Fields=$FIELDS"))
    suspend fun seasons(seriesId: String) = items(call("GET", "/Shows/$seriesId/Seasons?UserId=$userId&Fields=$FIELDS"))
    suspend fun episodes(seriesId: String, seasonId: String) =
        items(call("GET", "/Shows/$seriesId/Episodes?UserId=$userId&SeasonId=$seasonId&Fields=$FIELDS"))
    suspend fun search(q: String) = items(
        call("GET", "/Users/$userId/Items?SearchTerm=${enc(q)}&Recursive=true&IncludeItemTypes=Movie,Series,Episode,BoxSet&Limit=80&Fields=$FIELDS")
    )

    /** Inhalt eines Ordners bzw. einer Bibliothek (Filme/Serien auch aus Unterordnern). */
    suspend fun browse(folder: Item, sort: Sort, desc: Boolean, unwatched: Boolean): List<Item> {
        val filter = when (folder.collectionType) {
            "movies" -> "&Recursive=true&IncludeItemTypes=Movie"
            "tvshows" -> "&Recursive=true&IncludeItemTypes=Series"
            "boxsets" -> "&Recursive=true&IncludeItemTypes=BoxSet"
            else -> ""
        }
        val played = if (unwatched) "&IsPlayed=false" else ""
        return items(
            call("GET", "/Users/$userId/Items?ParentId=${folder.id}$filter$played&SortBy=${sort.key}" +
                "&SortOrder=${if (desc) "Descending" else "Ascending"}&Limit=3000&Fields=$FIELDS")
        )
    }

    suspend fun setPlayed(id: String, played: Boolean) { call(if (played) "POST" else "DELETE", "/Users/$userId/PlayedItems/$id") }
    suspend fun setFavorite(id: String, fav: Boolean) { call(if (fav) "POST" else "DELETE", "/Users/$userId/FavoriteItems/$id") }

    // ---- Wiedergabe-Meldungen (damit „Weiterschauen“ stimmt) ----
    suspend fun reportStart(id: String, session: String, posMs: Long) = runCatching {
        call("POST", "/Sessions/Playing", JSONObject().put("ItemId", id).put("PlaySessionId", session)
            .put("PositionTicks", posMs * 10_000).put("PlayMethod", "DirectStream").put("CanSeek", true))
    }
    suspend fun reportProgress(id: String, session: String, posMs: Long, paused: Boolean) = runCatching {
        call("POST", "/Sessions/Playing/Progress", JSONObject().put("ItemId", id).put("PlaySessionId", session)
            .put("PositionTicks", posMs * 10_000).put("IsPaused", paused).put("EventName", "TimeUpdate"))
    }
    suspend fun reportStop(id: String, session: String, posMs: Long) = runCatching {
        call("POST", "/Sessions/Playing/Stopped", JSONObject().put("ItemId", id).put("PlaySessionId", session)
            .put("PositionTicks", posMs * 10_000))
    }

    // ---- Links ----
    fun image(id: String, tag: String?, type: String = "Primary", maxHeight: Int = 500): String =
        "$api/Items/$id/Images/$type?maxHeight=$maxHeight&quality=90" + (tag?.let { "&tag=$it" } ?: "") + (token?.let { "&$keyName=$it" } ?: "")

    fun poster(i: Item): String? = when {
        i.primaryTag != null -> image(i.id, i.primaryTag)
        i.seriesId != null && i.seriesPrimaryTag != null -> image(i.seriesId, i.seriesPrimaryTag)
        else -> null
    }

    /** Querformat-Bild: Episodenbild, Thumb oder Hintergrund */
    fun wide(i: Item): String? = when {
        i.type == "Episode" && i.primaryTag != null -> image(i.id, i.primaryTag, maxHeight = 360)
        i.thumbTag != null -> image(i.id, i.thumbTag, "Thumb", 360)
        i.backdropId != null && i.backdropTag != null -> image(i.backdropId, i.backdropTag, "Backdrop", 360)
        else -> poster(i)
    }

    fun backdrop(i: Item): String? =
        if (i.backdropId != null && i.backdropTag != null) image(i.backdropId, i.backdropTag, "Backdrop", 1080) else null

    fun streamUrl(i: Item, session: String = UUID.randomUUID().toString()): String =
        if (i.isDisc) "$api/Items/${i.id}/Download?$keyName=$token"
        else "$api/Videos/${i.id}/stream${i.container?.substringBefore(',')?.let { ".$it" } ?: ""}?Static=true" +
            "&MediaSourceId=${i.id}&DeviceId=$deviceId&PlaySessionId=$session&$keyName=$token"
}
