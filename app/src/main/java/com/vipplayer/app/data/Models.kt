package com.vipplayer.app.data

import org.json.JSONObject

const val APP_NAME = "VIP Player"
const val USER_AGENT = "VIPPlayer/1.0"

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
