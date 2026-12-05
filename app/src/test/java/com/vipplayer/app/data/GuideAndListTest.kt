package com.vipplayer.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.GZIPOutputStream

class GuideAndListTest {
    private fun xml(text: String) = KXmlParser().apply { setInput(StringReader(text)) }

    @Test
    fun xmltvTimesWithAndWithoutOffset() {
        // 2024-05-10 14:30:00 at +02:00 is 12:30 UTC.
        assertEquals(1_715_344_200_000L, Xmltv.parseTime("20240510143000 +0200"))
        assertEquals(1_715_351_400_000L, Xmltv.parseTime("20240510143000"))
        assertEquals(1_715_351_400_000L + 3_600_000L, Xmltv.parseTime("20240510143000 -0100"))
        assertNull(Xmltv.parseTime("yesterday"))
        assertNull(Xmltv.parseTime(null))
    }

    @Test
    fun xmltvKeepsOnlyWantedChannelsAndWindow() {
        val now = Xmltv.parseTime("20240510120000 +0000")!!
        val doc = """<?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="BBC1.uk"><display-name>BBC One HD</display-name><icon src="x"/></channel>
              <channel id="cnn.us"><display-name>CNN</display-name></channel>
              <channel id="other"><display-name>Other</display-name></channel>
              <programme start="20240510110000 +0000" stop="20240510123000 +0000" channel="BBC1.uk">
                <title lang="en">News</title><desc>Headlines</desc><category>News</category>
              </programme>
              <programme start="20240510123000 +0000" stop="20240510130000 +0000" channel="BBC1.uk"><title>Weather</title></programme>
              <programme start="20240501000000 +0000" stop="20240501010000 +0000" channel="BBC1.uk"><title>Too old</title></programme>
              <programme start="20240510120000 +0000" stop="20240510130000 +0000" channel="cnn.us"><title>Live</title></programme>
              <programme start="20240510120000 +0000" stop="20240510130000 +0000" channel="other"><title>Skip me</title></programme>
            </tv>"""
        val g = Xmltv.parse(xml(doc), now, setOf("bbc1.uk"), setOf(Xmltv.normName("CNN")))
        val bbc = g.entries(Channel("BBC 1", "u1", "", "", epgId = "BBC1.uk"))!!
        assertEquals(listOf("News", "Weather"), bbc.map { it.title })
        assertEquals("Headlines", bbc[0].description)
        // No guide id: matched by name, ignoring case, spaces and "HD".
        assertEquals(listOf("Live"), g.entries(Channel("cnn hd", "u2", "", ""))!!.map { it.title })
        assertNull(g.entries(Channel("Other", "u3", "", "")))
    }

    @Test
    fun gzipGuidesAreDetected() {
        val text = "<tv></tv>"
        val zipped = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray()
        assertEquals(text, Xmltv.unzip(ByteArrayInputStream(zipped)).readBytes().decodeToString())
        assertEquals(text, Xmltv.unzip(ByteArrayInputStream(text.toByteArray())).readBytes().decodeToString())
    }

    @Test
    fun m3uGivesGuideLinkAndIds() {
        var guide: String? = null
        val ch = M3uParser.parse(
            BufferedReader(
                StringReader(
                    "#EXTM3U x-tvg-url=\"http://epg.example/guide.xml.gz,http://b/x.xml\"\n" +
                        "#EXTINF:-1 tvg-id=\"bbc1.uk\" group-title=\"UK\",BBC One\nhttp://h/1.ts\n" +
                        "#EXTINF:-1 group-title=\"UK\",No id\nhttp://h/2.ts\n",
                ),
            ),
        ) { guide = it }
        assertEquals("http://epg.example/guide.xml.gz", guide)
        assertEquals("bbc1.uk", ch[0].epgId)
        assertEquals("", ch[1].epgId)
    }

    @Test
    fun namesAreNormalizedForGuideMatching() {
        assertEquals("bbcone", Xmltv.normName("BBC One HD"))
        assertEquals("bbcone", Xmltv.normName("bbc-one"))
        assertEquals("canal", Xmltv.normName("Canal+ FHD"))
        assertNotNull(Xmltv.normName(""))
    }
}
