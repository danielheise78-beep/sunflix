package com.example.sunflix.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Duration
import java.time.OffsetDateTime

/** Ein Online-Bild als Alternative (Cover, Hintergrund). */
data class RemoteImage(val url: String, val provider: String, val width: Int, val height: Int, val language: String?, val rating: Double?)

/** Server-Aufgabe (Bibliothek scannen, Metadaten aktualisieren …). */
data class ServerTask(val id: String, val name: String, val category: String, val running: Boolean, val progress: Double?, val lastResult: String?, val lastRun: OffsetDateTime?)

/** Aufräum-Kandidat. */
data class CleanupCandidate(val item: EmbyItem, val sizeBytes: Long, val reason: String)

/** Verwaltung für Administratoren: Metadaten, Bilder, Sammlungen, Aufräumen, Server-Aufgaben. */
class MediaAdmin(private val client: EmbyClient) {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---- Metadaten ----

    /** Vollständige Rohdaten eines Titels (zum Bearbeiten). */
    suspend fun rawItem(id: String): JSONObject = JSONObject(client.rawGet("/Users/${client.userId}/Items/$id"))

    /** Speichert geänderte Felder (Emby/Jellyfin erwarten das komplette Objekt zurück). */
    suspend fun saveItem(raw: JSONObject, name: String, year: Int?, overview: String, rating: String?) {
        raw.put("Name", name)
        if (year != null) raw.put("ProductionYear", year) else raw.remove("ProductionYear")
        raw.put("Overview", overview)
        if (!rating.isNullOrBlank()) raw.put("OfficialRating", rating)
        // Nicht mehr automatisch überschreiben lassen
        val locked = raw.optJSONArray("LockedFields") ?: JSONArray()
        val names = (0 until locked.length()).map { locked.getString(it) }.toMutableSet()
        names += listOf("Name", "Overview", "OfficialRating")
        raw.put("LockedFields", JSONArray(names.toList()))
        client.rawPost("/Items/${raw.getString("Id")}", raw)
    }

    // ---- Bilder ----

    suspend fun remoteImages(itemId: String, type: String): List<RemoteImage> {
        val o = JSONObject(client.rawGet("/Items/$itemId/RemoteImages?Type=$type&Limit=40&IncludeAllLanguages=true"))
        val arr = o.optJSONArray("Images") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            RemoteImage(it.optString("Url"), it.optString("ProviderName"), it.optInt("Width"), it.optInt("Height"),
                it.str("Language"), if (it.has("CommunityRating") && !it.isNull("CommunityRating")) it.optDouble("CommunityRating") else null)
        }.filter { it.url.isNotBlank() }
            // deutsche zuerst, dann nach Bewertung
            .sortedWith(compareByDescending<RemoteImage> { it.language == "de" }.thenByDescending { it.rating ?: 0.0 })
    }

    suspend fun applyImage(itemId: String, type: String, image: RemoteImage) {
        client.rawPost("/Items/$itemId/RemoteImages/Download?Type=$type&ImageUrl=${enc(image.url)}&ProviderName=${enc(image.provider)}")
    }

    // ---- Sammlungen ----

    suspend fun createCollection(name: String, items: List<EmbyItem>) {
        client.rawPost("/Collections?Name=${enc(name)}&Ids=${items.joinToString(",") { it.id }}&IsLocked=true")
    }

    // ---- Aufräumen ----

    /**
     * Kandidaten zum Löschen: gesehen und lange her, oder seit Jahren ungesehen.
     * Große Dateien zuerst.
     */
    suspend fun cleanupCandidates(): List<CleanupCandidate> {
        val json = JSONObject(
            client.rawGet(
                "/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie" +
                    "&Fields=MediaSources,DateCreated,ProductionYear,Path&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Primary"
            )
        )
        val arr = json.optJSONArray("Items") ?: JSONArray()
        val now = OffsetDateTime.now()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o ->
            val item = EmbyItem.from(o)
            val size = o.optJSONArray("MediaSources")?.optJSONObject(0)?.optLong("Size") ?: 0L
            if (size <= 0) return@mapNotNull null
            val added = o.str("DateCreated")?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            val lastPlayed = o.optJSONObject("UserData")?.str("LastPlayedDate")?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            val years = { t: OffsetDateTime -> Duration.between(t, now).toDays() / 365.0 }
            val reason = when {
                item.played && lastPlayed != null && years(lastPlayed) >= 1.5 ->
                    "Gesehen vor %.0f Jahren".format(years(lastPlayed))
                !item.played && added != null && years(added) >= 3 ->
                    "Seit %.0f Jahren ungesehen".format(years(added))
                else -> null
            } ?: return@mapNotNull null
            CleanupCandidate(item, size, reason)
        }.sortedByDescending { it.sizeBytes }
    }

    /** Löscht den Titel samt Datei auf dem Server (Recht „Medien löschen“ nötig). */
    suspend fun delete(itemId: String) { client.rawDelete("/Items/$itemId") }

    // ---- Server-Werkzeuge ----

    suspend fun scanLibraries() { client.rawPost("/Library/Refresh") }
    suspend fun restartServer() { client.rawPost("/System/Restart") }

    suspend fun tasks(): List<ServerTask> {
        val arr = JSONArray(client.rawGet("/ScheduledTasks?IsHidden=false"))
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { t ->
            val last = t.optJSONObject("LastExecutionResult")
            ServerTask(
                id = t.optString("Id"),
                name = t.optString("Name"),
                category = t.optString("Category"),
                running = t.optString("State") == "Running",
                progress = if (t.has("CurrentProgressPercentage") && !t.isNull("CurrentProgressPercentage")) t.optDouble("CurrentProgressPercentage") else null,
                lastResult = last?.str("Status"),
                lastRun = last?.str("EndTimeUtc")?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
            )
        }.sortedWith(compareByDescending<ServerTask> { it.running }.thenBy { it.category }.thenBy { it.name })
    }

    suspend fun runTask(id: String) { client.rawPost("/ScheduledTasks/Running/$id") }
}
