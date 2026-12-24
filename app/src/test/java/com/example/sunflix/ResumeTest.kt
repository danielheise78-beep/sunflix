package com.example.sunflix

import com.example.sunflix.data.EmbyItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeTest {
    private fun item(ms: Long, video: String? = "VideoFile") = EmbyItem(
        id = "1", name = "Film", type = "Movie", isFolder = false, overview = null, year = null, runTimeTicks = null, videoType = video, isoType = null,
        path = null, primaryTag = null, backdropTag = null, collectionType = null, seriesName = null, indexNumber = null, parentIndexNumber = null, resumeMs = ms,
    )

    @Test
    fun startedTitlesCanBeResumed() {
        assertFalse(item(0).canResume); assertEquals(0L, item(0).startMs)
        assertTrue(item(30_000).canResume); assertEquals(30_000L, item(30_000).startMs)
        assertFalse(item(30_000, "Iso").canResume); assertEquals(0L, item(30_000, "Iso").startMs)
    }
}
