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
            if (!res.isSuccessful) throw IOException("Server answered ${res.code}")
            val body = res.body ?: throw IOException("Empty answer from server")
            JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { r ->
                r.isLenient = true
                return parse(r)
            }
        }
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

    private class Row(val order: Int, val index: Int, val channel: Channel)

    fun fetchSection(section: Section): List<Channel> {
        val (catAction, listAction) = when (section) {
            Section.LIVE -> "get_live_categories" to "get_live_streams"
            Section.MOVIES -> "get_vod_categories" to "get_vod_streams"
            Section.SERIES -> "get_series_categories" to "get_series"
        }
        val cats = HashMap<String, Pair<String, Int>>()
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
                val c = cats[cat]
                rows.add(
                    Row(
                        c?.second ?: Int.MAX_VALUE,
                        index++,
                        Channel(name.trim().ifEmpty { "Item $id" }, url, icon, c?.first ?: "Uncategorized"),
                    ),
                )
            }
            r.endArray()
        }
        rows.sortWith(compareBy<Row>({ it.order }, { it.index }))
        return rows.map { it.channel }
    }

    fun seriesInfo(seriesId: String): List<Season> {
        val req = Request.Builder()
            .url(apiUrl(mapOf("action" to "get_series_info", "series_id" to seriesId)))
            .header("User-Agent", USER_AGENT)
            .build()
        val body = Net.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Server answered ${res.code}")
            res.body?.string() ?: ""
        }
        val j = JSONTokener(body).nextValue() as? JSONObject ?: return emptyList()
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
        return seasons
    }
}
