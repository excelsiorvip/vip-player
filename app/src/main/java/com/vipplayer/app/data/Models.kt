package com.vipplayer.app.data

import org.json.JSONObject

const val APP_NAME = "VIP Player"
/** Many IPTV panels reject unknown clients, so we identify like a common media player. */
const val USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

/** Tried in order when a panel refuses the playlist download. */
val FALLBACK_AGENTS = listOf(
    USER_AGENT,
    "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
    "IPTVSmartersPlayer",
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

/**
 * An M3U playlist whose link is an Xtream "get.php" link, switched to the Xtream API (as Add playlist does):
 * many panels refuse get.php downloads from apps but always answer the API, which is also faster
 * and brings Movies, Series, the TV guide and catch-up. Any other playlist is returned unchanged.
 */
fun Playlist.asXtreamIfPossible(): Playlist {
    if (type != PlaylistType.M3U) return this
    val (s, u, pw) = parseXtreamLink(url) ?: return this
    return copy(type = PlaylistType.XTREAM, url = "", server = s, username = u, password = pw)
}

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
    /** TV guide (XMLTV) link; for M3U lists it comes from the playlist header (url-tvg). */
    var epgUrl: String = "",
    /** The guide link the playlist itself gave, so a link typed in by hand is never replaced. */
    var autoEpgUrl: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("type", type.name)
        .put("url", url).put("server", server).put("username", username).put("password", password)
        .put("updatedAt", updatedAt).put("channelCount", channelCount).put("epgUrl", epgUrl).put("autoEpgUrl", autoEpgUrl)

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
            epgUrl = j.optString("epgUrl"),
            autoEpgUrl = j.optString("autoEpgUrl"),
        )
    }
}

/**
 * One playable item (channel, movie or episode), or a series reference ("series:<id>").
 * [epgId]: the channel's id in the provider's TV guide (tvg-id / epg_channel_id).
 * [added]: when the provider added a movie or series (epoch ms), 0 = unknown.
 */
data class Channel(
    val name: String,
    val url: String,
    val logo: String,
    val group: String,
    val epgId: String = "",
    val added: Long = 0,
    /** A radio station: the provider marked it (Xtream radio_streams, M3U radio="true"). */
    val radio: Boolean = false,
) {
    val isSeriesRef: Boolean get() = url.startsWith("series:")

    /** Radio, as marked by the provider or by the name of its category. */
    val isRadio: Boolean get() = radio || isRadioCategory(group)
}

private val radioWords = Regex("""\bradio|\bradyo|راديو|إذاعة|اذاعة|רדיו""", RegexOption.IGNORE_CASE)

/** True for a category that holds radio stations ("Radio", "Radios FR", "راديو"…). */
fun isRadioCategory(group: String): Boolean = radioWords.containsMatchIn(group)

/**
 * A prepared list: items plus a group index, built once off the UI thread.
 * [groups] is the category order shown: the provider's, or the one the person arranged.
 */
class ChannelData private constructor(
    val channels: List<Channel>,
    val byGroup: Map<String, List<Channel>>,
    val groups: List<String>,
) {
    constructor(channels: List<Channel>) : this(channels, index(channels))

    private constructor(channels: List<Channel>, m: Map<String, List<Channel>>) : this(channels, m, m.keys.toList())

    /** The same list with the categories in [order] first (others keep their place after them). */
    fun ordered(order: List<String>): ChannelData {
        if (order.isEmpty()) return this
        val seen = HashSet<String>()
        val first = order.filter { it in byGroup && seen.add(it) }
        return ChannelData(channels, byGroup, first + groups.filter { it !in seen })
    }

    private companion object {
        fun index(channels: List<Channel>): Map<String, List<Channel>> {
            val m = LinkedHashMap<String, ArrayList<Channel>>()
            for (c in channels) m.getOrPut(c.group) { ArrayList() }.add(c)
            return m
        }
    }
}

/**
 * [groups] with [group] moved one visible place up ([delta] = -1), down (+1) or to the top (0).
 * Hidden categories ([visible] false) are stepped over.
 */
fun moveGroup(groups: List<String>, group: String, delta: Int, visible: (String) -> Boolean = { true }): List<String> {
    val i = groups.indexOf(group)
    if (i < 0) return groups
    val l = groups.toMutableList()
    l.removeAt(i)
    val at = when {
        delta == 0 -> 0
        delta < 0 -> {
            var j = i - 1
            while (j >= 0 && !visible(l[j])) j--
            j.coerceAtLeast(0)
        }
        else -> {
            var j = i
            while (j < l.size && !visible(l[j])) j++
            (j + 1).coerceAtMost(l.size)
        }
    }
    l.add(at, group)
    return l
}

data class Season(val name: String, val episodes: List<Channel>)

/** Saved playback position of a movie or episode. */
data class Progress(val position: Long, val duration: Long, val updatedAt: Long) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    /** Counted as watched once 92% has been played (end credits). */
    val watched: Boolean get() = duration > 0 && fraction >= 0.92f

    /** Worth resuming: more than 30 seconds in and not finished. */
    val inProgress: Boolean get() = !watched && position > 30_000
}

/**
 * One programme from the provider's EPG. Times are epoch milliseconds.
 * [hasArchive]: the provider keeps a recording (catch-up). [serverStart]: the
 * start time as the provider wrote it ("2024-05-10 14:00:00"), needed for
 * catch-up links because providers use their own time zone.
 */
data class EpgEntry(
    val title: String,
    val start: Long,
    val end: Long,
    val description: String,
    val hasArchive: Boolean = false,
    val serverStart: String = "",
)

/**
 * Xtream catch-up link for a past programme:
 * {server}/timeshift/{user}/{pass}/{minutes}/{YYYY-MM-DD:HH-MM}/{streamId}.ts
 * Returns null when the programme has no usable start time.
 */
fun catchupUrl(server: String, user: String, pass: String, streamId: String, e: EpgEntry): String? {
    val m = Regex("""^(\d{4}-\d{2}-\d{2})[ T](\d{2}):(\d{2})""").find(e.serverStart.trim()) ?: return null
    val (date, hh, mm) = m.destructured
    val minutes = ((e.end - e.start + 59_999) / 60_000).coerceAtLeast(1)
    fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    return "${server.trimEnd('/')}/timeshift/${enc(user)}/${enc(pass)}/$minutes/$date:$hh-$mm/$streamId.ts"
}

/** Rounds [ms] down to the half hour, for the guide's time ruler. */
fun floorHalfHour(ms: Long): Long = ms - ms % (30 * 60_000L)

/** Picks the programme on now and the next one from a list. */
fun nowAndNext(list: List<EpgEntry>, now: Long): Pair<EpgEntry?, EpgEntry?> {
    val sorted = list.sortedBy { it.start }
    val i = sorted.indexOfFirst { now >= it.start && now < it.end }
    if (i >= 0) return sorted[i] to sorted.getOrNull(i + 1)
    return null to sorted.firstOrNull { it.start > now }
}

/** Details for a movie or a series, when the provider has them. */
data class MediaInfo(
    val plot: String = "",
    val rating: String = "",
    val year: String = "",
    val genre: String = "",
    val duration: String = "",
    val cast: String = "",
    val director: String = "",
    val poster: String = "",
    val backdrop: String = "",
    /** YouTube video id or link, from the provider. */
    val trailer: String = "",
    /** The Movie Database id, when the provider has it. */
    val tmdbId: String = "",
)

/** A YouTube link for [trailer] (an id or a full link), or null. */
fun trailerUrl(trailer: String): String? {
    val t = trailer.trim()
    if (t.isEmpty() || t == "null") return null
    if (t.startsWith("http")) return t
    if (!Regex("^[A-Za-z0-9_-]{6,20}$").matches(t)) return null
    return "https://www.youtube.com/watch?v=$t"
}

data class SeriesDetails(val info: MediaInfo, val seasons: List<Season>)

/** The numeric id at the end of an Xtream stream URL (".../123.ts" -> "123"). */
fun streamIdOf(url: String): String = url.substringAfterLast('/').substringBefore('.')

/** Xtream subscription details. Times are epoch milliseconds; null = unlimited or unknown. */
data class AccountInfo(
    val username: String,
    val status: String,
    val expires: Long?,
    val created: Long?,
    val trial: Boolean,
    val activeConnections: String,
    val maxConnections: String,
    val timezone: String,
)

private val sportsWords = Regex(
    "sport|\\bbein\\b|be ?in sport|\\bssc\\b|espn|dazn|eurosport|supersport|arena ?sport|\\bnba\\b|\\bnfl\\b|\\bnhl\\b|\\bmlb\\b|\\bufc\\b|\\bwwe\\b|" +
        "boxing|\\bf1\\b|formula ?1|motogp|tennis|golf|cricket|rugby|football|soccer|laliga|la liga|serie a|bundesliga|ligue 1|premier league|" +
        "champions league|\\buefa\\b|\\bfifa\\b|رياض|كرة",
    RegexOption.IGNORE_CASE,
)

/** True for a provider category that looks like sports (beIN, SSC, ESPN, "Sports"…). */
fun isSportsCategory(group: String): Boolean = sportsWords.containsMatchIn(group)
