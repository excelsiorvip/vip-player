package com.vipplayer.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class CoreLogicTest {
    private fun parse(text: String) = M3uParser.parse(BufferedReader(StringReader(text)))

    @Test
    fun m3uParsesAttributesNamesAndGroups() {
        val ch = parse(
            "#EXTM3U\n" +
                "#EXTINF:-1 tvg-id=\"a\" tvg-logo=\"http://x/a.png\" group-title=\"News\",Alpha, HD\n" +
                "http://host/1.ts\n" +
                "#EXTINF:-1 tvg-name=\"Beta\",\n" +
                "#EXTGRP:Sports\n" +
                "http://host/2.m3u8\n" +
                "http://host/bare.ts\n",
        )
        assertEquals(3, ch.size)
        assertEquals("Alpha, HD", ch[0].name)
        assertEquals("http://x/a.png", ch[0].logo)
        assertEquals("News", ch[0].group)
        assertEquals("Beta", ch[1].name)
        assertEquals("Sports", ch[1].group)
        assertEquals("Uncategorized", ch[2].group)
        assertEquals(listOf("News", "Sports", "Uncategorized"), ChannelData(ch).groups)
    }

    @Test
    fun m3uHandles50kChannelsQuickly() {
        val b = StringBuilder("#EXTM3U\n")
        for (i in 0 until 50_000) {
            b.append("#EXTINF:-1 tvg-logo=\"http://l/$i.png\" group-title=\"G${i % 40}\",Channel $i\nhttp://h/$i.ts\n")
        }
        val start = System.nanoTime()
        val ch = parse(b.toString())
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(50_000, ch.size)
        println("Parsed 50,000 channels in $ms ms")
        assertTrue("parsing took $ms ms", ms < 3_000)
    }

    @Test
    fun xtreamLinkIsDetected() {
        val x = parseXtreamLink("http://host.tv:8080/get.php?username=ab%40c&password=p1&type=m3u_plus&output=ts")
        assertEquals(Triple("http://host.tv:8080", "ab@c", "p1"), x)
        assertNull(parseXtreamLink("http://host.tv/list.m3u"))
        assertNull(parseXtreamLink("http://host.tv/get.php?username=a"))
    }

    @Test
    fun progressThresholds() {
        assertTrue(Progress(60_000, 600_000, 0).inProgress)
        assertFalse(Progress(10_000, 600_000, 0).inProgress) // under 30 s: start over
        assertTrue(Progress(560_000, 600_000, 0).watched) // 93%
        assertFalse(Progress(560_000, 600_000, 0).inProgress)
        assertFalse(Progress(0, 0, 0).watched)
    }

    @Test
    fun nowAndNextPicksCurrentProgramme() {
        val list = listOf(
            EpgEntry("Late", 3_000, 4_000, ""),
            EpgEntry("Now", 1_000, 2_000, ""),
            EpgEntry("Next", 2_000, 3_000, ""),
        )
        val (now, next) = nowAndNext(list, 1_500)
        assertEquals("Now", now?.title)
        assertEquals("Next", next?.title)
        val (none, upcoming) = nowAndNext(list, 500)
        assertNull(none)
        assertEquals("Now", upcoming?.title)
    }

    @Test
    fun streamIdFromUrls() {
        assertEquals("123", streamIdOf("http://h/live/u/p/123.ts"))
        assertEquals("55", streamIdOf("http://h/movie/u/p/55.mkv"))
    }
}
