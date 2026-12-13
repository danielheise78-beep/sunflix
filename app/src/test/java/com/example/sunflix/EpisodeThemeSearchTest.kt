package com.example.sunflix

import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.EpisodeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeThemeSearchTest {

    private fun episode(
        id: String,
        name: String,
        overview: String? = null,
        seriesName: String = "TestSerie",
    ) = EmbyItem(
        id = id,
        name = name,
        type = "Episode",
        isFolder = false,
        overview = overview,
        year = 2020,
        runTimeTicks = 13_200_000_000L,
        videoType = "VideoFile",
        isoType = null,
        path = null,
        primaryTag = "tag",
        backdropTag = null,
        collectionType = null,
        seriesName = seriesName,
        indexNumber = 10,
        parentIndexNumber = 2,
    )

    @Test
    fun detectsChristmasAndHalloweenEpisodeQueries() {
        assertEquals(EpisodeTheme.Christmas, AiClient.detectEpisodeTheme("Weihnachtsfolge"))
        assertEquals(EpisodeTheme.Christmas, AiClient.detectEpisodeTheme("Alle Weihnachtsfolgen"))
        assertEquals(EpisodeTheme.Christmas, AiClient.detectEpisodeTheme("Christmas episode"))
        assertEquals(EpisodeTheme.Halloween, AiClient.detectEpisodeTheme("Halloweenfolge"))
        assertEquals(EpisodeTheme.Halloween, AiClient.detectEpisodeTheme("Zeige mir Halloween-Folgen"))
        assertNull(AiClient.detectEpisodeTheme("Lustiger Weihnachtsfilm"))
        assertNull(AiClient.detectEpisodeTheme("Was Gruseliges unter 90 Minuten"))
    }

    @Test
    fun filtersEpisodesByTitleAndOverviewPrioritizingStrongMatches() {
        val eps = listOf(
            episode("1", "Normaler Tag", "Eine normale Folge."),
            episode("2", "Winterzauber", "Alle küssen unter dem Mistelzweig."),
            episode("3", "Stille Nacht", "Ein turbulentes Weihnachtsfest im Büro."),
            episode("4", "Treehouse of Horror VI", "Drei gruselige Geschichten.", seriesName = "Die Simpsons"),
            episode("5", "Kürbis-Wettkampf", "Ein riesiger Kürbis sorgt für Chaos."),
        )

        val xmas = AiClient.filterThemeEpisodes(eps, EpisodeTheme.Christmas)
        assertEquals(listOf("3", "2"), xmas.map { it.id })

        val halloween = AiClient.filterThemeEpisodes(eps, EpisodeTheme.Halloween)
        assertEquals(listOf("4", "5"), halloween.map { it.id })
    }
}
