package com.vipplayer.app.data

import com.vipplayer.app.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Subtitles from the internet for movies and episodes (OpenSubtitles.com).
 * Needs an API key: the one built into the app (CI secret OPENSUBTITLES_API_KEY)
 * or the person's own, from Settings.
 */
object OnlineSubtitles {
    private const val API = "https://api.opensubtitles.com/api/v1"
    private const val AGENT = "VIPPlayer v1.0"

    data class Result(val fileId: Long, val name: String, val language: String, val downloads: Int)

    /** What to search for, worked out from a movie or episode name. */
    data class Query(val text: String, val year: Int? = null, val season: Int? = null, val episode: Int? = null)

    val key: String get() = Store.subtitlesKey.ifBlank { BuildConfig.OPENSUBTITLES_KEY }

    val available: Boolean get() = key.isNotBlank()

    private val sxe = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,3})\b""")
    private val epPrefix = Regex("""^E(\d{1,3})\s*·\s*""")
    private val seasonGroup = Regex("""(?i)season\s*(\d{1,2})""")
    private val yearRe = Regex("""[(\[]?\b(19\d{2}|20\d{2})\b[)\]]?""")

    /** "EN - Inception (2010) [4K]" -> Inception, 2010. "E3 · Lost S01E03" -> Lost, season 1, episode 3. */
    fun queryFor(ch: Channel): Query {
        var name = ch.name
        var season: Int? = null
        var episode: Int? = null
        epPrefix.find(name)?.let {
            episode = it.groupValues[1].toIntOrNull()
            name = name.substring(it.range.last + 1)
        }
        sxe.find(name)?.let {
            season = it.groupValues[1].toIntOrNull()
            episode = it.groupValues[2].toIntOrNull()
            name = name.substring(0, it.range.first)
        }
        if (season == null && episode != null) season = seasonGroup.find(ch.group)?.groupValues?.get(1)?.toIntOrNull()
        var year: Int? = null
        yearRe.find(name)?.let {
            year = it.groupValues[1].toIntOrNull()
            name = name.removeRange(it.range)
        }
        val clean = name
            .replace(Regex("""^\s*(\|[^|]*\||[A-Z]{2,3}\s*[-:|]\s+)"""), "") // "|FR| ", "EN - "
            .replace(Regex("""\[[^]]*]|\([^)]*\)"""), " ") // [4K], (VOSTFR)
            .replace(Regex("""(?i)\b(4k|uhd|fhd|hd|sd|1080p|720p|multi|vostfr|vf|vo)\b"""), " ")
            .replace(Regex("""[._]"""), " ")
            .replace(Regex("""[\s\-:·|]+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return Query(clean.ifEmpty { ch.name }, year, season, episode)
    }

    /** Languages to look for: the subtitle language from Settings, else the app's, plus English. */
    fun languages(): List<String> {
        val wanted = Store.subtitleLanguage.takeIf { it.length == 2 }
            ?: Store.language.takeIf { it.length == 2 }
            ?: java.util.Locale.getDefault().language
        return listOf(wanted, "en").filter { it.length == 2 }.distinct()
    }

    private fun request(url: String): Request.Builder = Request.Builder().url(url)
        .header("Api-Key", key)
        .header("User-Agent", AGENT)
        .header("Accept", "application/json")

    fun search(q: Query, langs: List<String> = languages()): List<Result> {
        if (!available) throw IOException("No OpenSubtitles key. Add one in Settings > Subtitles from the internet.")
        val b = "$API/subtitles".toHttpUrl().newBuilder()
            .addQueryParameter("query", q.text.lowercase())
            .addQueryParameter("languages", langs.sorted().joinToString(","))
            .addQueryParameter("order_by", "download_count")
        q.year?.let { b.addQueryParameter("year", it.toString()) }
        if (q.episode != null) {
            b.addQueryParameter("type", "episode")
            q.season?.let { b.addQueryParameter("season_number", it.toString()) }
            b.addQueryParameter("episode_number", q.episode.toString())
        }
        Net.client.newCall(request(b.build().toString()).build()).execute().use { res ->
            if (res.code == 401 || res.code == 403) throw IOException("The OpenSubtitles key was refused (HTTP ${res.code})")
            if (!res.isSuccessful) throw IOException("OpenSubtitles did not answer (HTTP ${res.code})")
            val data = JSONObject(res.body?.string() ?: "{}").optJSONArray("data") ?: return emptyList()
            val out = ArrayList<Result>()
            for (i in 0 until data.length()) {
                val a = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
                val file = a.optJSONArray("files")?.optJSONObject(0) ?: continue
                val id = file.optLong("file_id")
                if (id == 0L) continue
                val name = a.optString("release").takeIf { it.isNotBlank() && it != "null" } ?: file.optString("file_name")
                out.add(Result(id, name, a.optString("language"), a.optInt("download_count")))
            }
            return out
        }
    }

    /** Downloads one subtitle as an .srt file in the app's cache. */
    fun download(cacheDir: File, r: Result): File {
        val body = JSONObject().put("file_id", r.fileId).put("sub_format", "srt").toString()
            .toRequestBody("application/json".toMediaType())
        val link = Net.client.newCall(request("$API/download").post(body).build()).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (res.code == 406) throw IOException("Daily download limit reached on OpenSubtitles. Try again tomorrow.")
            if (!res.isSuccessful) throw IOException("OpenSubtitles refused the download (HTTP ${res.code})")
            JSONObject(text).optString("link").ifEmpty { throw IOException("OpenSubtitles sent no file") }
        }
        val dir = File(cacheDir, "subtitles").apply { mkdirs() }
        // Keep only the last few files.
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
        val f = File(dir, "${r.fileId}_${r.language}.srt")
        Net.client.newCall(Request.Builder().url(link).header("User-Agent", AGENT).build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Could not download the subtitle (HTTP ${res.code})")
            val bytes = res.body?.bytes() ?: throw IOException("Empty subtitle file")
            f.writeBytes(bytes)
        }
        return f
    }
}
