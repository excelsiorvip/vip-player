package com.vipplayer.app.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** One actor of a movie or series. */
data class CastMember(val id: Long, val name: String, val character: String, val photo: String)

/** A title an actor played in, from TMDB. */
data class Credit(val title: String, val originalTitle: String, val year: String)

/**
 * The Movie Database (themoviedb.org), with the person's own API key from
 * Settings (a v3 key or a v4 read token). Used for actor photos and for
 * finding an actor's other films in the playlist. Results are cached.
 */
object Tmdb {
    private const val API = "https://api.themoviedb.org/3"
    private const val IMG = "https://image.tmdb.org/t/p/w185"
    private val castCache = ConcurrentHashMap<String, List<CastMember>>()
    private val creditCache = ConcurrentHashMap<String, List<Credit>>()

    /** The key from Settings if the person set one, otherwise the one built into the app. */
    private val key: String get() = Store.tmdbKey.trim().ifEmpty { com.vipplayer.app.BuildConfig.TMDB_KEY }

    val enabled: Boolean get() = key.isNotBlank()

    private fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject {
        val apiKey = key
        val b = "$API$path".toHttpUrl().newBuilder()
        for ((k, v) in params) b.addQueryParameter(k, v)
        val req = Request.Builder()
        // A long token is a v4 "read access token"; a short one is a v3 key.
        if (apiKey.length > 40) req.header("Authorization", "Bearer $apiKey") else b.addQueryParameter("api_key", apiKey)
        Net.client.newCall(req.url(b.build()).build()).execute().use { res ->
            if (res.code == 401) throw IOException("The TMDB key was refused. Check it in Settings.")
            if (!res.isSuccessful) throw IOException("TMDB error (HTTP ${res.code})")
            return JSONObject(res.body?.string() ?: "{}")
        }
    }

    /**
     * Cast of a movie ([tv] false) or series ([tv] true). Uses the provider's
     * TMDB id when there is one, otherwise searches by title and year.
     */
    fun cast(tv: Boolean, tmdbId: String, title: String, year: String): List<CastMember> {
        val kind = if (tv) "tv" else "movie"
        val k = "$kind/$tmdbId/${cleanTitle(title)}/$year"
        castCache[k]?.let { return it }
        var id = tmdbId.toLongOrNull()?.takeIf { it > 0 }
        if (id == null) {
            val q = cleanTitle(title)
            if (q.isEmpty()) return emptyList()
            val params = HashMap<String, String>()
            params["query"] = q
            if (year.length == 4) params[if (tv) "first_air_date_year" else "year"] = year
            var r = get("/search/$kind", params).optJSONArray("results")
            if ((r == null || r.length() == 0) && year.length == 4) r = get("/search/$kind", mapOf("query" to q)).optJSONArray("results")
            id = r?.optJSONObject(0)?.optLong("id")?.takeIf { it > 0 } ?: run {
                castCache[k] = emptyList()
                return emptyList()
            }
        }
        val path = if (tv) "/tv/$id/aggregate_credits" else "/movie/$id/credits"
        val arr = get(path).optJSONArray("cast")
        val out = ArrayList<CastMember>()
        if (arr != null) {
            for (i in 0 until minOf(arr.length(), 20)) {
                val c = arr.optJSONObject(i) ?: continue
                val character = c.optString("character").ifEmpty {
                    c.optJSONArray("roles")?.optJSONObject(0)?.optString("character").orEmpty()
                }
                val pic = c.optString("profile_path").takeIf { it.startsWith("/") }?.let { IMG + it } ?: ""
                out.add(CastMember(c.optLong("id"), c.optString("name"), character, pic))
            }
        }
        castCache[k] = out
        return out
    }

    /** Every movie ([tv] false) or series ([tv] true) the actor played in. */
    fun credits(personId: Long, tv: Boolean): List<Credit> {
        val k = "$personId/$tv"
        creditCache[k]?.let { return it }
        val arr = get("/person/$personId/${if (tv) "tv_credits" else "movie_credits"}").optJSONArray("cast")
        val out = ArrayList<Credit>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val title = c.optString(if (tv) "name" else "title")
                val orig = c.optString(if (tv) "original_name" else "original_title")
                val date = c.optString(if (tv) "first_air_date" else "release_date")
                out.add(Credit(title, orig, date.take(4)))
            }
        }
        creditCache[k] = out
        return out
    }
}

private val tagPrefix = Regex("""^\s*(\[[^\]]*\]|\|[^|]*\||[A-Z]{2,4}\s*[-:|]\s+)\s*""")
private val yearPart = Regex("""[\(\[]?\b(19|20)\d{2}\b[\)\]]?""")
private val qualityWords = Regex("""\b(4k|uhd|fhd|hd|sd|hdr|1080p|720p|2160p|multi|vostfr|vf|dubbed|subbed)\b""", RegexOption.IGNORE_CASE)

/** "EN - The Matrix (1999) 4K" -> "The Matrix": the title to search for. */
fun cleanTitle(name: String): String {
    var s = name
    repeat(3) { s = s.replace(tagPrefix, "") }
    val noTags = s
    s = s.replace(yearPart, " ").replace(qualityWords, " ")
    s = s.replace(Regex("""\s+"""), " ").trim(' ', '-', ':', '|', '.')
    // A title that is only a year ("2012"): keep it.
    if (s.isEmpty()) s = noTags.replace(qualityWords, " ").replace(Regex("""[\(\[]\d{4}[\)\]]"""), " ").replace(Regex("""\s+"""), " ").trim()
    return s
}

/** Lowercase letters and digits only, for comparing titles. */
fun titleKey(name: String): String =
    java.text.Normalizer.normalize(cleanTitle(name), java.text.Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .lowercase()
        .replace(Regex("""[^\p{L}\p{N}]+"""), "")

/** The playlist items whose title matches one of the [credits]. */
fun matchCredits(items: List<Channel>, credits: List<Credit>): List<Channel> {
    if (credits.isEmpty()) return emptyList()
    val wanted = HashSet<String>()
    for (c in credits) {
        titleKey(c.title).takeIf { it.length >= 2 }?.let { wanted.add(it) }
        titleKey(c.originalTitle).takeIf { it.length >= 2 }?.let { wanted.add(it) }
    }
    val seen = HashSet<String>()
    return items.filter { titleKey(it.name) in wanted && seen.add(it.url) }
}
