package com.vipplayer.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyTest {
    private val names = listOf(
        "EN - Batman Begins (2005)", "The Dark Knight", "Spider-Man: No Way Home", "Amélie", "Superman", "Bat", "Man of Steel",
    )

    private fun find(q: String) = Fuzzy.search(names, q) { it }

    @Test
    fun forgivesTyposOrderAndAccents() {
        assertEquals("EN - Batman Begins (2005)", find("batman").first())
        assertEquals("EN - Batman Begins (2005)", find("batmn").first())
        assertEquals("Spider-Man: No Way Home", find("spidermen").first())
        assertEquals("Spider-Man: No Way Home", find("home spider").first())
        assertEquals("The Dark Knight", find("dark knigt").first())
        assertEquals(listOf("Amélie"), find("AMELIE"))
        assertTrue(find("xyzzy").isEmpty())
        assertTrue(find("  ").isEmpty())
    }

    @Test
    fun bigListsStayFast() {
        val big = (0 until 100_000).map { "Movie number $it Title" }
        val start = System.nanoTime()
        Fuzzy.search(big, "titel 5") { it }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("search took $ms ms", ms < 3_000)
    }
}
