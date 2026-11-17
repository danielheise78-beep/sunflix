package com.example.sunflix.data

/** Treffer der Szenen-Suche in einem bestimmten Film / einer Folge. */
data class SceneResult(val item: EmbyItem, val hits: List<SceneHit>)

/** Findet Szenen über Untertitel – in einem Titel oder in der ganzen Mediathek. */
class SceneFinder(private val client: EmbyClient, private val ai: AiClient) {

    companion object {
        /** Untertitel werden pro Titel nur einmal geladen. */
        private val transcripts = mutableMapOf<String, String>()
        private val cueCache = mutableMapOf<String, List<Cue>>()

        fun titleOf(item: EmbyItem): String =
            if (item.type == "Episode") "${item.seriesName ?: ""} – ${item.subtitle ?: ""} „${item.name}“"
            else "${item.name}${item.year?.let { " ($it)" } ?: ""}"
    }

    suspend fun transcript(item: EmbyItem): String {
        transcripts[item.id]?.let { return it }
        return Subtitles.transcript(cues(item)).also { transcripts[item.id] = it }
    }

    /** Einzelne Untertitel mit Zeit (für X-Ray). */
    suspend fun cues(item: EmbyItem): List<Cue> {
        cueCache[item.id]?.let { return it }
        val track = Subtitles.pickBest(client.subtitleTracks(item.id))
            ?: throw EmbyException(
                if (item.isIso || item.isDiscFolder)
                    "Discs haben nur Bild-Untertitel – die Szenen-Suche braucht Text-Untertitel (z. B. .srt)."
                else
                    "Für „${item.name}“ gibt es keine Text-Untertitel. Lege eine .srt-Datei neben den Film " +
                        "oder lade Untertitel in Emby herunter."
            )
        val cues = Subtitles.parseSrt(client.subtitleSrt(item.id, track))
        if (cues.isEmpty()) throw EmbyException("Die Untertitel von „${item.name}“ sind leer oder nicht lesbar")
        return cues.also { cueCache[item.id] = it }
    }

    /** Suche in einem bestimmten Film / einer Folge. */
    suspend fun inItem(item: EmbyItem, description: String, onStatus: (String) -> Unit = {}): List<SceneHit> {
        onStatus("Lade Untertitel …")
        val text = transcript(item)
        onStatus("KI sucht die Szene …")
        return ai.findScene(titleOf(item), text, description)
    }

    /** Suche in der ganzen Mediathek: KI wählt Kandidaten, dann Feinsuche in deren Untertiteln. */
    suspend fun everywhere(description: String, onStatus: (String) -> Unit): List<SceneResult> {
        onStatus("Lese deine Mediathek …")
        val catalog = CatalogCache.get(client)
        onStatus("KI überlegt, in welchem Film oder welcher Serie das vorkommt …")
        val candidates = ai.guessSceneTitles(description, catalog)

        val results = mutableListOf<SceneResult>()
        val problems = mutableListOf<String>()
        for (candidate in candidates) {
            val entry = catalog[candidate.catalogIndex]
            try {
                val target = resolveTarget(entry, candidate) ?: continue
                onStatus("Durchsuche „${titleOf(target)}“ …")
                val hits = ai.findScene(titleOf(target), transcript(target), description)
                if (hits.isNotEmpty()) results += SceneResult(target, hits)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                problems += e.message ?: entry.name
            }
            // Ein sicherer Treffer reicht – spart Zeit und KI-Kosten
            if (results.any { r -> r.hits.any { it.confident } }) break
        }
        if (results.isEmpty()) {
            throw EmbyException(
                (listOf("Szene nicht gefunden.") + problems.take(2)).joinToString("\n")
            )
        }
        return results
    }

    /** Film → er selbst. Serie → vermutete Folge (ohne Angabe: nicht durchsuchbar). */
    private suspend fun resolveTarget(entry: EmbyItem, c: AiClient.SceneCandidate): EmbyItem? {
        if (entry.type != "Series") return entry
        val episodes = client.episodes(entry.id)
        return episodes.firstOrNull { it.parentIndexNumber == c.season && it.indexNumber == c.episode }
            ?: throw EmbyException(
                "„${entry.name}“: Die KI konnte keine genaue Folge nennen – öffne die Folge und nutze dort „Szene finden“."
            )
    }
}
