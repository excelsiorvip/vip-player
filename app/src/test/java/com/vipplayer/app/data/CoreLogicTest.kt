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
    fun panelM3uXtreamLinkBecomesXtream() {
        val m = Playlist("panel_1", "VIP", PlaylistType.M3U, url = "http://host.tv:8080/get.php?username=u&password=p&type=m3u_plus&output=ts")
        val x = m.asXtreamIfPossible()
        assertEquals(PlaylistType.XTREAM, x.type)
        assertEquals("http://host.tv:8080", x.server)
        assertEquals("u", x.username)
        assertEquals("p", x.password)
        assertEquals("panel_1", x.id)
        val plain = Playlist("panel_2", "VIP", PlaylistType.M3U, url = "http://host.tv/list.m3u")
        assertEquals(plain, plain.asXtreamIfPossible())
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

    @Test
    fun catchupLinkUsesProviderTimeAndRoundsMinutesUp() {
        val e = EpgEntry("News", 1_000_000L, 1_000_000L + 30 * 60_000L + 1, "", hasArchive = true, serverStart = "2024-05-10 14:05:00")
        assertEquals(
            "http://h:8080/timeshift/my%20user/p%40ss/31/2024-05-10:14-05/77.ts",
            catchupUrl("http://h:8080/", "my user", "p@ss", "77", e),
        )
        assertNull(catchupUrl("http://h", "u", "p", "1", e.copy(serverStart = "")))
    }

    @Test
    fun halfHourFloor() {
        val halfHour = 30 * 60_000L
        assertEquals(4 * halfHour, floorHalfHour(4 * halfHour + 1_234))
        assertEquals(4 * halfHour, floorHalfHour(4 * halfHour))
    }

    @Test
    fun trailerLinks() {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", trailerUrl("dQw4w9WgXcQ"))
        assertEquals("https://youtu.be/x", trailerUrl("https://youtu.be/x"))
        assertNull(trailerUrl(""))
        assertNull(trailerUrl("null"))
        assertNull(trailerUrl("not a valid id!"))
    }

    @Test
    fun titlesAreCleanedAndMatched() {
        assertEquals("The Matrix", cleanTitle("EN - The Matrix (1999) 4K"))
        assertEquals("Inception", cleanTitle("|FR| Inception 2010 FHD"))
        assertEquals("2012", cleanTitle("2012 (2009)"))
        assertEquals(titleKey("Amélie"), titleKey("AMELIE (2001)"))
        val items = listOf(
            Channel("EN - The Matrix (1999)", "u1", "", "A"),
            Channel("The Matrix Reloaded", "u2", "", "A"),
            Channel("Speed 4K", "u3", "", "B"),
        )
        val found = matchCredits(items, listOf(Credit("The Matrix", "The Matrix", "1999"), Credit("Speed", "Speed", "1994")))
        assertEquals(listOf("u1", "u3"), found.map { it.url })
    }

    @Test
    fun sportsCategories() {
        for (g in listOf("AR| beIN SPORTS", "SSC Sports", "ESPN HD", "UK | Sky Sports", "DAZN", "FR - Ligue 1")) assertTrue(g, isSportsCategory(g))
        for (g in listOf("News", "Kids", "Documentary", "FR | Cinema", "Beinvenue")) assertFalse(g, isSportsCategory(g))
    }
}
