package com.example.sunflix

import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.Watched
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchedTest {
    private fun ep(id: String, played: Boolean, ticks: Long = 0) =
        EmbyItem.from(JSONObject("""{"Id":"$id","Name":"F","Type":"Episode","UserData":{"Played":$played,"PlaybackPositionTicks":$ticks}}"""))

    @Test fun `nur wirklich betroffene Folgen werden geaendert`() {
        val list = listOf(ep("a", true), ep("b", false), ep("c", false, 600_000_000), ep("d", true, 600_000_000))
        assertEquals(listOf("b", "c"), Watched.affected(list, true).map { it.id })
        assertEquals(listOf("a", "c", "d"), Watched.affected(list, false).map { it.id })
    }
}
