package com.vipplayer.app.data

import java.text.Normalizer

/**
 * Forgiving search: ignores case, accents and punctuation, finds words in any order,
 * and accepts small typos ("batmn", "spidermen"). Results are ranked best first.
 */
object Fuzzy {
    private val marks = Regex("\\p{Mn}+")

    /** Lower case, accents removed, anything but letters and digits turned into single spaces. */
    fun fold(s: String): String {
        val lower = s.lowercase()
        // Plain ASCII names (most of them) skip the slower accent removal.
        val n = if (lower.all { it.code < 128 }) lower else marks.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
        val b = StringBuilder(n.length)
        var space = true
        for (c in n) {
            if (c.isLetterOrDigit()) {
                b.append(c)
                space = false
            } else if (!space) {
                b.append(' ')
                space = true
            }
        }
        return b.toString().trimEnd()
    }

    class Query(text: String) {
        val folded = fold(text)
        val words = folded.split(' ').filter { it.isNotEmpty() }
    }

    /** 0 = no match. Higher is better: whole phrase > all words > words with small typos. */
    fun score(name: String, q: Query, allowTypos: Boolean = true): Int {
        if (q.words.isEmpty()) return 0
        val n = fold(name)
        val at = n.indexOf(q.folded)
        if (at >= 0) return if (at == 0) 1000 - n.length.coerceAtMost(500) else 800 - n.length.coerceAtMost(500)
        if (q.words.all { n.contains(it) }) return 600 - n.length.coerceAtMost(500)
        if (!allowTypos) return 0
        // Words and pairs of words joined, so "spiderman" also finds "Spider-Man".
        val single = n.split(' ')
        val nameWords = single + single.zipWithNext { x, y -> x + y }
        var total = 0
        for (w in q.words) {
            val best = nameWords.maxOfOrNull { nw -> wordScore(nw, w) } ?: 0
            if (best == 0) return 0
            total += best
        }
        return 100 + total / q.words.size
    }

    private fun wordScore(nameWord: String, w: String): Int {
        if (nameWord.isEmpty()) return 0
        if (nameWord.startsWith(w) || nameWord.contains(w)) return 100
        // Short words must match exactly; longer ones may have one or two mistakes.
        val allowed = when {
            w.length >= 8 -> 2
            w.length >= 4 -> 1
            else -> 0
        }
        if (allowed == 0) return 0
        // Compare with the start of the name word too ("batm" typed for "batman").
        val d = minOf(distance(nameWord, w, allowed), distance(nameWord.take(w.length), w, allowed))
        return if (d <= allowed) 60 - d * 20 else 0
    }

    /** Edit distance, giving up early once it is above [limit]. */
    fun distance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > limit) return limit + 1
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    /**
     * The items matching [query], best first. Exact matches are looked for first; typos are
     * only tried when there are few of them, which keeps big lists fast.
     */
    fun <T> search(items: List<T>, query: String, name: (T) -> String): List<T> {
        val q = Query(query)
        if (q.words.isEmpty()) return emptyList()
        var hits = items.mapNotNull { x -> score(name(x), q, allowTypos = false).takeIf { it > 0 }?.let { x to it } }
        if (hits.size < 20) {
            hits = items.mapNotNull { x -> score(name(x), q).takeIf { it > 0 }?.let { x to it } }
        }
        return hits.sortedByDescending { it.second }.map { it.first }
    }
}
