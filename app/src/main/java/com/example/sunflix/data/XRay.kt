package com.example.sunflix.data

/** Ergebnis für das X-Ray-Panel. */
data class XRayResult(
    val inScene: List<Pair<Person, String>>,
    val cast: List<Person>,
    val note: String?,
)

/**
 * X-Ray: zeigt beim Pausieren, wer vermutlich gerade zu sehen ist.
 * Funktioniert über Untertitel + Besetzungsliste, ohne das Videobild auszuwerten.
 */
class XRay(private val client: EmbyClient, private val ai: AiClient) {

    companion object {
        private val castCache = mutableMapOf<String, Pair<EmbyItem, List<Person>>>()
        private const val WINDOW_BEFORE = 90_000L
        private const val WINDOW_AFTER = 30_000L
    }

    /** Titel + Schauspieler (bei Folgen inkl. Hauptbesetzung der Serie). */
    suspend fun load(itemId: String): Pair<EmbyItem, List<Person>> {
        castCache[itemId]?.let { return it }
        val item = client.itemWithPeople(itemId)
        var people = item.people
        if (item.type == "Episode" && item.seriesId != null) {
            people = (people + client.itemWithPeople(item.seriesId).people)
        }
        val actors = people
            .filter { it.type == "Actor" || it.type == "GuestStar" }
            .distinctBy { it.id }
        return (item to actors).also { castCache[itemId] = it }
    }

    suspend fun at(itemId: String, positionMs: Long): XRayResult {
        val (item, cast) = load(itemId)
        if (cast.isEmpty()) return XRayResult(emptyList(), emptyList(), "Keine Besetzung in Emby hinterlegt")

        val cues = try {
            SceneFinder(client, ai).cues(item)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return XRayResult(emptyList(), cast, "Ohne Text-Untertitel nur die komplette Besetzung")
        }
        val window = cues.filter { it.startMs in (positionMs - WINDOW_BEFORE)..(positionMs + WINDOW_AFTER) }
        if (window.isEmpty()) return XRayResult(emptyList(), cast, "Gerade kein Dialog – hier die komplette Besetzung")

        val dialogue = window.joinToString("\n") { "[${Subtitles.formatTime(it.startMs)}] ${it.text}" }
        val castText = cast.joinToString("\n") { "${it.role ?: "?"} — ${it.name}" }
        val picks = ai.charactersInScene(SceneFinder.titleOf(item), castText, dialogue, Subtitles.formatTime(positionMs))

        val matched = picks.mapNotNull { (role, reason) ->
            val r = role.lowercase().trim()
            val person = cast.firstOrNull { it.role?.lowercase()?.trim() == r }
                ?: cast.firstOrNull { p -> p.role?.lowercase()?.let { it.contains(r) || r.contains(it) } == true }
                ?: cast.firstOrNull { it.name.lowercase() == r }
            person?.let { it to reason }
        }.distinctBy { it.first.id }

        return XRayResult(matched, cast, if (matched.isEmpty()) "Konnte niemanden sicher zuordnen" else null)
    }
}
