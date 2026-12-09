package com.vipplayer.app.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.MalformedJsonException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.io.InputStreamReader
import java.net.URLEncoder

/** Xtream Codes API client (player_api.php). Big lists are parsed as a stream. */
class XtreamClient(server: String, private val username: String, private val password: String) {
    val server: String = normalize(server)
    private val u = enc(username)
    private val p = enc(password)

    companion object {
        fun normalize(s: String): String {
            var v = s.trim()
            if (!v.startsWith("http://") && !v.startsWith("https://")) v = "http://$v"
            return v.trimEnd('/')
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        private fun readStr(r: JsonReader): String? = when (r.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
            JsonToken.BOOLEAN -> r.nextBoolean().toString()
            JsonToken.NULL -> {
                r.nextNull()
                null
            }
            else -> {
                r.skipValue()
                null
            }
        }
    }

    private fun apiUrl(params: Map<String, String>): String {
        val b = "$server/player_api.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
        for ((k, v) in params) b.addQueryParameter(k, v)
        return b.build().toString()
    }

    private fun <T> get(params: Map<String, String>, parse: (JsonReader) -> T): T {
        val req = Request.Builder().url(apiUrl(params)).header("User-Agent", USER_AGENT).build()
        Net.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException(httpErrorMessage(res.code))
            val body = res.body ?: throw IOException("Empty answer from server")
            JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { r ->
                r.isLenient = true
                return parse(r)
            }
        }
    }

    /** Subscription details from the provider (user_info and server_info), as readable pairs. */
    fun accountInfo(): AccountInfo {
        val j = JSONTokener(getText(emptyMap())).nextValue() as? JSONObject ?: throw IOException("Unexpected answer from the server")
        val u = j.optJSONObject("user_info") ?: JSONObject()
        val sv = j.optJSONObject("server_info") ?: JSONObject()
        fun s(o: JSONObject, k: String) = o.optString(k).takeIf { it.isNotEmpty() && it != "null" } ?: ""
        return AccountInfo(
            username = s(u, "username"),
            status = s(u, "status"),
            expires = s(u, "exp_date").toLongOrNull()?.let { it * 1000 },
            created = s(u, "created_at").toLongOrNull()?.let { it * 1000 },
            trial = s(u, "is_trial") == "1",
            activeConnections = s(u, "active_cons"),
            maxConnections = s(u, "max_connections"),
            timezone = s(sv, "timezone"),
        )
    }

    /** Throws an IOException with a readable message when the login is wrong. */
    fun login() {
        var isObject = false
        var auth: String? = null
        var status: String? = null
        try {
            get(emptyMap()) { r ->
                if (r.peek() != JsonToken.BEGIN_OBJECT) {
                    r.skipValue()
                    return@get
                }
                isObject = true
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() == "user_info" && r.peek() == JsonToken.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "auth" -> auth = readStr(r)
                                "status" -> status = readStr(r)
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                    } else {
                        r.skipValue()
                    }
                }
                r.endObject()
            }
        } catch (e: MalformedJsonException) {
            throw IOException("Not an Xtream server (unexpected answer)")
        } catch (e: IllegalStateException) {
            throw IOException("Not an Xtream server (unexpected answer)")
        }
        if (!isObject) throw IOException("Not an Xtream server (unexpected answer)")
        if (auth != "1" && auth != "true") throw IOException("Wrong username or password")
        val st = status
        if (!st.isNullOrEmpty() && !st.equals("Active", ignoreCase = true)) {
            throw IOException("Account status: $st")
        }
    }

    private class Row(val index: Int, val catId: String, val channel: Channel)

    /**
     * Downloads one section. The category names and the item list are fetched at the
     * same time (one round trip saved on slow servers), both parsed as a stream.
     */
    fun fetchSection(section: Section): List<Channel> {
        val (catAction, listAction) = when (section) {
            Section.LIVE -> "get_live_categories" to "get_live_streams"
            Section.MOVIES -> "get_vod_categories" to "get_vod_streams"
            Section.SERIES -> "get_series_categories" to "get_series"
        }
        val cats = HashMap<String, Pair<String, Int>>()
        var catError: Throwable? = null
        val catThread = Thread {
            try {
                get(mapOf("action" to catAction)) { r ->
                    if (r.peek() != JsonToken.BEGIN_ARRAY) {
                        r.skipValue()
                        return@get
                    }
                    r.beginArray()
                    var order = 0
                    while (r.hasNext()) {
                        if (r.peek() != JsonToken.BEGIN_OBJECT) {
                            r.skipValue()
                            continue
                        }
                        var id: String? = null
                        var name: String? = null
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "category_id" -> id = readStr(r)
                                "category_name" -> name = readStr(r)
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                        val key = id
                        if (key != null) cats[key] = (name ?: "Uncategorized") to order++
                    }
                    r.endArray()
                }
            } catch (t: Throwable) {
                catError = t
            }
        }.apply { start() }

        val rows = ArrayList<Row>()
        get(mapOf("action" to listAction)) { r ->
            if (r.peek() != JsonToken.BEGIN_ARRAY) {
                r.skipValue()
                return@get
            }
            r.beginArray()
            var index = 0
            while (r.hasNext()) {
                if (r.peek() != JsonToken.BEGIN_OBJECT) {
                    r.skipValue()
                    continue
                }
                var name = ""
                var streamId: String? = null
                var seriesId: String? = null
                var cat = ""
                var icon = ""
                var ext = "mp4"
                var epgId = ""
                var added = 0L
                var radio = false
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "name" -> name = readStr(r) ?: ""
                        "stream_id" -> streamId = readStr(r)
                        "series_id" -> seriesId = readStr(r)
                        "category_id" -> cat = readStr(r) ?: ""
                        "stream_icon", "cover" -> {
                            val v = readStr(r)
                            if (!v.isNullOrEmpty()) icon = v
                        }
                        "container_extension" -> ext = (readStr(r) ?: "").ifEmpty { "mp4" }
                        "epg_channel_id" -> epgId = (readStr(r) ?: "").trim()
                        "stream_type" -> radio = readStr(r) == "radio_streams"
                        "added", "last_modified" -> {
                            val t = readStr(r)?.toLongOrNull() ?: 0L
                            if (t > added) added = t
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                val id = (if (section == Section.SERIES) seriesId else streamId) ?: continue
                val url = when (section) {
                    Section.LIVE -> "$server/live/$u/$p/$id.ts"
                    Section.MOVIES -> "$server/movie/$u/$p/$id.$ext"
                    Section.SERIES -> "series:$id"
                }
                rows.add(Row(index++, cat, Channel(name.trim().ifEmpty { "Item $id" }, url, icon, "", epgId, added * 1000, radio)))
            }
            r.endArray()
        }
        catThread.join()
        catError?.let { throw it }
        rows.sortWith(compareBy<Row>({ cats[it.catId]?.second ?: Int.MAX_VALUE }, { it.index }))
        return rows.map { row -> row.channel.copy(group = cats[row.catId]?.first ?: "Uncategorized") }
    }

    private fun getText(params: Map<String, String>): String {
        val req = Request.Builder().url(apiUrl(params)).header("User-Agent", USER_AGENT).build()
        return Net.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException(httpErrorMessage(res.code))
            res.body?.string() ?: ""
        }
    }

    private fun mediaInfo(info: JSONObject?): MediaInfo {
        if (info == null) return MediaInfo()
        fun str(vararg keys: String): String {
            for (k in keys) {
                val v = info.optString(k).trim()
                if (v.isNotEmpty() && v != "null") return v
            }
            return ""
        }
        val backdrop = when (val b = info.opt("backdrop_path")) {
            is JSONArray -> b.optString(0)
            is String -> b
            else -> ""
        }
        return MediaInfo(
            plot = str("plot", "description"),
            rating = str("rating").let { r -> r.toDoubleOrNull()?.let { d -> if (d > 0) "%.1f".format(d) else "" } ?: r },
            year = str("releasedate", "releaseDate", "release_date", "year").take(4),
            genre = str("genre"),
            duration = str("duration"),
            cast = str("cast", "actors"),
            director = str("director"),
            poster = str("movie_image", "cover_big", "cover"),
            backdrop = if (backdrop == "null") "" else backdrop,
            trailer = str("youtube_trailer", "trailer"),
            tmdbId = str("tmdb_id", "tmdb").filter { it.isDigit() },
        )
    }

    fun vodInfo(vodId: String): MediaInfo {
        val j = JSONTokener(getText(mapOf("action" to "get_vod_info", "vod_id" to vodId))).nextValue() as? JSONObject
            ?: return MediaInfo()
        return mediaInfo(j.optJSONObject("info"))
    }

    /** Programmes for one live channel (titles are base64 encoded by the API). */
    fun shortEpg(streamId: String, limit: Int = 6): List<EpgEntry> {
        val j = JSONTokener(
            getText(mapOf("action" to "get_short_epg", "stream_id" to streamId, "limit" to "$limit")),
        ).nextValue() as? JSONObject ?: return emptyList()
        val arr = j.optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<EpgEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val start = e.optString("start_timestamp").toLongOrNull() ?: continue
            val end = e.optString("stop_timestamp").toLongOrNull() ?: continue
            out.add(EpgEntry(b64(e.optString("title")), start * 1000, end * 1000, b64(e.optString("description"))))
        }
        return out
    }

    /**
     * Full guide of one channel (past days that are archived, today and the
     * next days), with the catch-up flag of each programme.
     */
    fun fullEpg(streamId: String): List<EpgEntry> {
        val j = JSONTokener(
            getText(mapOf("action" to "get_simple_data_table", "stream_id" to streamId)),
        ).nextValue() as? JSONObject ?: return emptyList()
        val arr = j.optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<EpgEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val start = e.optString("start_timestamp").toLongOrNull() ?: continue
            val end = e.optString("stop_timestamp").toLongOrNull() ?: continue
            if (end <= start) continue
            out.add(
                EpgEntry(
                    title = b64(e.optString("title")),
                    start = start * 1000,
                    end = end * 1000,
                    description = b64(e.optString("description")),
                    hasArchive = e.optString("has_archive") == "1",
                    serverStart = e.optString("start"),
                ),
            )
        }
        out.sortBy { it.start }
        return out
    }

    private fun b64(s: String): String =
        runCatching { String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8) }
            .getOrDefault(s).trim()

    fun seriesInfo(seriesId: String): SeriesDetails {
        val body = getText(mapOf("action" to "get_series_info", "series_id" to seriesId))
        val j = JSONTokener(body).nextValue() as? JSONObject ?: return SeriesDetails(MediaInfo(), emptyList())
        val details = mediaInfo(j.optJSONObject("info"))
        val cover = j.optJSONObject("info")?.optString("cover").orEmpty()
        val seasons = ArrayList<Season>()

        fun addSeason(key: String, arr: JSONArray?) {
            if (arr == null) return
            val eps = ArrayList<Channel>()
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val id = e.optString("id")
                if (id.isEmpty()) continue
                val ext = e.optString("container_extension").ifEmpty { "mp4" }
                val num = e.optString("episode_num")
                val title = e.optString("title").trim()
                val img = e.optJSONObject("info")?.optString("movie_image").orEmpty()
                eps.add(
                    Channel(
                        if (num.isNotEmpty()) "E$num · $title" else title,
                        "$server/series/$u/$p/$id.$ext",
                        img.ifEmpty { cover },
                        "Season $key",
                    ),
                )
            }
            if (eps.isNotEmpty()) seasons.add(Season("Season $key", eps))
        }

        when (val eps = j.opt("episodes")) {
            is JSONObject -> eps.keys().asSequence().toList()
                .sortedBy { it.toIntOrNull() ?: 0 }
                .forEach { addSeason(it, eps.optJSONArray(it)) }
            is JSONArray -> for (i in 0 until eps.length()) addSeason("${i + 1}", eps.optJSONArray(i))
        }
        return SeriesDetails(details, seasons)
    }
}
