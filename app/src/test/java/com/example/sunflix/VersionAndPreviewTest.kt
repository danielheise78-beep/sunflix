package com.example.sunflix

import com.example.sunflix.data.BifFrames
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.TileFrames
import com.example.sunflix.data.VersionChoice
import com.example.sunflix.data.mediaSourcesFrom
import com.example.sunflix.data.versionDetail
import com.example.sunflix.data.versionLabel
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VersionAndPreviewTest {

    private val json = JSONObject(
        """{"Id":"i1","Name":"Nordlicht","MediaSources":[
        {"Id":"a","ItemId":"i1","Name":"Nordlicht - 1080p","Container":"mkv","Size":9000000000,"Path":"/m/hd.mkv","MediaStreams":[
          {"Type":"Video","Codec":"h264","Width":1920,"Height":800},{"Type":"Audio","Index":1,"Language":"ger"}]},
        {"Id":"b","ItemId":"i2","Name":"Nordlicht - Director's Cut","Container":"mkv","Size":58300000000,"Path":"/m/uhd.mkv","MediaStreams":[
          {"Type":"Video","Codec":"hevc","Width":3840,"Height":1600,"VideoRange":"HDR 10"},{"Type":"Audio","Index":1,"Language":"eng"}]},
        {"Id":"c","ItemId":"i3","Container":"iso","VideoType":"Iso","IsoType":"BluRay","Path":"/m/film.iso","MediaStreams":[]}]}"""
    )
    private val item = EmbyItem(
        id = "i1", name = "Nordlicht", type = "Movie", isFolder = false, overview = null, year = null, runTimeTicks = null, videoType = "VideoFile",
        isoType = null, path = "/m/hd.mkv", primaryTag = null, backdropTag = null, collectionType = null, seriesName = null, indexNumber = null, parentIndexNumber = null,
    )

    @Test
    fun versionsAreListedWithReadableNames() {
        val v = mediaSourcesFrom(json, "i1")
        assertEquals(listOf("1080p", "4K · HDR · Director's Cut", "Disc (ISO)"), v.map { it.versionLabel("Nordlicht") })
        assertEquals("HEVC · 58,3 GB", v[1].versionDetail)
        assertEquals(listOf(false, true, true), v.map { it.alternate })
    }

    @Test
    fun choiceIsUsedAndFallsBackWhenTheFileIsGone() {
        assertEquals(0, VersionChoice.indexIn(json))
        VersionChoice.set("i1", "b")
        assertEquals("b", VersionChoice.sourceOf(json)?.optString("Id"))
        VersionChoice.set("i1", "weg")
        assertEquals("a", VersionChoice.sourceOf(json)?.optString("Id"))
        VersionChoice.set("i1", null)
        assertNull(VersionChoice["i1"])
    }

    @Test
    fun anotherVersionCanBeADisc() {
        val v = mediaSourcesFrom(json, "i1")
        assertEquals(item, item.withVersion(v[0]))
        assertFalse(item.withVersion(v[1]).isIso); assertEquals("/m/uhd.mkv", item.withVersion(v[1]).path)
        assertTrue(item.withVersion(v[2]).isIso); assertTrue(item.withVersion(v[2]).isBluRay)
        val c = EmbyClient("http://h:8096", "geraet", "u", "tok")
        assertEquals("http://h:8096/emby/Items/i1/Download?api_key=tok", c.discUrl(item, v[0]))
        assertEquals("http://h:8096/emby/Items/i2/Download?api_key=tok&mediaSourceId=b", c.discUrl(item, v[1]))
        assertTrue("MediaSourceId=b" in c.directStreamUrl(item, v[1]))
    }

    private fun bif(unit: Int, stamps: List<Int>, images: List<ByteArray>): File {
        val table = (stamps.size + 1) * 8
        val b = ByteBuffer.allocate(64 + table + images.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        b.put(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0d, 0x0a, 0x1a, 0x0a)).putInt(0).putInt(stamps.size).putInt(unit)
        b.position(64)
        var at = 64 + table
        stamps.forEachIndexed { i, t -> b.putInt(t).putInt(at); at += images[i].size }
        b.putInt(-1).putInt(at)
        images.forEach { b.put(it) }
        return File.createTempFile("vorschau", ".bif").apply { deleteOnExit(); writeBytes(b.array()) }
    }

    @Test
    fun bifFilesAreRead() {
        val img = listOf(byteArrayOf(1, 2, 3), byteArrayOf(4, 5), byteArrayOf(6))
        val f = BifFrames.open(bif(10_000, listOf(0, 1, 2), img))!!
        assertArrayEquals(longArrayOf(0, 10_000, 20_000), f.starts)
        assertEquals(listOf(0, 0, 1, 2, 2), listOf(0L, 9_999L, 10_000L, 25_000L, 9_000_000L).map { f.index(it) })
        assertArrayEquals(img[1], f.bytes(1)); assertArrayEquals(img[2], f.bytes(2))
        assertEquals(1_000L, BifFrames.open(bif(0, listOf(0, 1), img.take(2)))!!.starts[1])
    }

    @Test
    fun brokenBifFilesAreRejected() {
        val good = bif(1_000, listOf(0, 1), listOf(ByteArray(50), ByteArray(50)))
        val cut = File.createTempFile("vorschau", ".bif").apply { deleteOnExit(); writeBytes(good.readBytes().copyOf(120)) }
        assertNull(BifFrames.open(cut))
        cut.writeText("<html>Nicht gefunden</html>".repeat(10)); assertNull(BifFrames.open(cut))
        cut.writeBytes(ByteArray(0)); assertNull(BifFrames.open(cut))
    }

    @Test
    fun jellyfinTilesAreFound() {
        val o = JSONObject("""{"Trickplay":{"a":{"320":{"Width":320,"Height":180,"TileWidth":10,"TileHeight":10,"ThumbnailCount":250,"Interval":10000}}}}""")
        val t = TileFrames.from(EmbyClient("http://h", "geraet", "u", "tok"), "i1", o, "a")!!
        assertEquals(123, t.index(1_239_000))
        assertEquals(Triple(1, 3 * 320, 2 * 180), t.place(123))
        assertEquals(249, t.index(99_999_999))
        assertNull(TileFrames.from(EmbyClient("http://h", "geraet", "u", "tok"), "i1", JSONObject("{}"), "a"))
    }
}
