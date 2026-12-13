package com.example.sunflix

import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.PlaybackQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchPlaylistQueueTest {

    private fun item(id: String, name: String, type: String = "Episode") = EmbyItem(
        id = id,
        name = name,
        type = type,
        isFolder = type == "CollectionFolder",
        overview = "Beschreibung",
        year = 2022,
        runTimeTicks = 15_000_000_000L,
        videoType = "VideoFile",
        isoType = null,
        path = null,
        primaryTag = "p_$id",
        backdropTag = "b_$id",
        collectionType = null,
        seriesName = if (type == "Episode") "Serienname" else null,
        indexNumber = if (type == "Episode") 5 else null,
        parentIndexNumber = if (type == "Episode") 2 else null,
        genres = listOf("Comedy"),
        resumeMs = 12_000L,
        played = true,
        favorite = false,
    )

    @Test
    fun playbackQueueAdvancesThroughFoundMoviesAndEpisodesAndSkipsFolders() {
        val folder = item("f1", "Serienordner", type = "Series")
        val ep1 = item("e1", "Folge 1")
        val m1 = item("m1", "Film 1", type = "Movie")
        val ep2 = item("e2", "Folge 2")

        PlaybackQueue.set(listOf(folder, ep1, m1, ep2), ep1.id)
        assertEquals(listOf("e1", "m1", "e2"), PlaybackQueue.items.map { it.id })
        assertEquals("m1", PlaybackQueue.nextAfter("e1")?.id)
        assertEquals("e2", PlaybackQueue.nextAfter("m1")?.id)
        assertNull(PlaybackQueue.nextAfter("e2"))

        PlaybackQueue.clear()
        assertEquals(emptyList<EmbyItem>(), PlaybackQueue.items)
    }

    @Test
    fun playbackQueueClearsWhenStartItemIsNotPlayable() {
        val series = item("s1", "Serie", type = "Series")
        val ep1 = item("e1", "Folge 1")
        PlaybackQueue.set(listOf(series, ep1), series.id)
        assertEquals(emptyList<EmbyItem>(), PlaybackQueue.items)
    }
}
