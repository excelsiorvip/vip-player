package com.vipplayer.app.data

import org.json.JSONObject

const val APP_NAME = "VIP Player"
/** Many IPTV panels reject unknown clients, so we identify like a common media player. */
const val USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

/** Tried in order when a panel refuses the playlist download. */
val FALLBACK_AGENTS = listOf(
    USER_AGENT,
    "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
    "okhttp/4.12.0",
)

fun httpErrorMessage(code: Int): String = when (code) {
    401, 403 -> "The server refused access (HTTP $code). Check the username and password, or the subscription may have expired."
    404 -> "Playlist not found (HTTP 404). Check the link."
    in 500..599 -> "The provider's server has a problem (HTTP $code). Try again later."
    else -> "The provider refused the download (HTTP $code). The link may be expired, or the provider blocks playlist downloads. If it is an Xtream link, use the Xtream Codes login instead."
}

/** If [url] is an Xtream "get.php?username=..&password=.." link, returns (server, user, pass). */
fun parseXtreamLink(url: String): Triple<String, String, String>? {
    val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return null
    val path = uri.path ?: return null
    if (!path.endsWith("get.php") && !path.endsWith("player_api.php")) return null
    val q = (uri.rawQuery ?: return null).split('&').mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }.toMap()
    val user = q["username"] ?: return null
    val pass = q["password"] ?: return null
    val port = if (uri.port > 0) ":${uri.port}" else ""
    val base = path.substringBeforeLast('/')
    return Triple("${uri.scheme}://${uri.host}$port$base", user, pass)
}

enum class PlaylistType { M3U, XTREAM }

enum class Section(val label: String) {
    LIVE("Live TV"),
    MOVIES("Movies"),
    SERIES("Series"),
}

data class Playlist(
    val id: String,
    var name: String,
    val type: PlaylistType,
    var url: String = "",
    var server: String = "",
    var username: String = "",
    var password: String = "",
    var updatedAt: Long = 0,
    var channelCount: Int = -1,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("type", type.name)
        .put("url", url).put("server", server).put("username", username).put("password", password)
        .put("updatedAt", updatedAt).put("channelCount", channelCount)

    companion object {
        fun fromJson(j: JSONObject) = Playlist(
            id = j.getString("id"),
            name = j.optString("name", "Playlist"),
            type = runCatching { PlaylistType.valueOf(j.optString("type")) }.getOrDefault(PlaylistType.M3U),
            url = j.optString("url"),
            server = j.optString("server"),
            username = j.optString("username"),
            password = j.optString("password"),
            updatedAt = j.optLong("updatedAt"),
            channelCount = j.optInt("channelCount", -1),
        )
    }
}

/** One playable item (channel, movie or episode), or a series reference ("series:<id>"). */
data class Channel(val name: String, val url: String, val logo: String, val group: String) {
    val isSeriesRef: Boolean get() = url.startsWith("series:")
}

/** A prepared list: items plus a group index, built once off the UI thread. */
class ChannelData(val channels: List<Channel>) {
    val byGroup: Map<String, List<Channel>>
    val groups: List<String>

    init {
        val m = LinkedHashMap<String, ArrayList<Channel>>()
        for (c in channels) m.getOrPut(c.group) { ArrayList() }.add(c)
        byGroup = m
        groups = m.keys.toList()
    }
}

data class Season(val name: String, val episodes: List<Channel>)
