package com.vipplayer.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Playlists, the on-disk list cache, favorites and history.
 *
 * Speed: a playlist is downloaded and parsed once (streaming, off the UI
 * thread) and saved as a compact tab-separated cache. Opening it later only
 * reads that file, and after that it stays in memory.
 */
object Store {
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private val memory = ConcurrentHashMap<String, ChannelData>()
    private val seriesCache = ConcurrentHashMap<String, SeriesDetails>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Goes up each time a list is downloaded again (Refresh or the automatic update).
     * Open screens watch it and swap in the new list without reloading the screen.
     */
    val listsVersion = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Where saved lists and the TV guide are kept. */
    internal val cacheDir: File get() = dir

    fun init(context: Context) {
        prefs = context.getSharedPreferences("vip", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "cache").apply { mkdirs() }
    }

    // ---------------------------------------------------------------- playlists

    fun playlists(): List<Playlist> {
        val raw = prefs.getString("playlists", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                Playlist.fromJson(a.getJSONObject(i)).also { it.password = Crypto.decrypt(it.password) }
            }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<Playlist>) {
        val a = JSONArray()
        list.forEach { p -> a.put(p.toJson().put("password", Crypto.encrypt(p.password))) }
        prefs.edit().putString("playlists", a.toString()).apply()
    }

    @Synchronized
    fun upsert(p: Playlist) {
        val l = playlists().toMutableList()
        val i = l.indexOfFirst { it.id == p.id }
        if (i < 0) l.add(p) else l[i] = p
        save(l)
    }

    /**
     * Changes a saved playlist in place, only if it is still saved. A list download uses this
     * instead of [upsert], so a playlist deleted or edited while its list was downloading is
     * not brought back or overwritten with the old login.
     */
    @Synchronized
    private fun updateSaved(id: String, change: (Playlist) -> Unit) {
        val l = playlists()
        val cur = l.firstOrNull { it.id == id } ?: return
        change(cur)
        save(l)
    }

    /** Forgets the downloaded lists of a playlist (they are fetched again) but keeps favorites, history and positions. */
    @Synchronized
    fun dropLists(id: String) {
        Section.entries.forEach {
            memory.remove(key(id, it))
            file(id, it).delete()
        }
    }

    /**
     * Copies favorites, history, positions and last categories from one playlist to another, passing each
     * stream link through [map] (a new login changes the links). [from] and [to] may be the same playlist.
     */
    @Synchronized
    fun carryOver(from: String, to: String, map: (String) -> String) {
        val e = prefs.edit()
        val fav = favorites(from).map(map).toSet()
        if (fav.isNotEmpty()) e.putStringSet("fav_$to", if (from == to) fav else fav + favorites(to))
        val rec = recent(from).map(map)
        if (rec.isNotEmpty()) {
            val a = JSONArray()
            (rec + if (from == to) emptyList() else recent(to)).distinct().take(30).forEach { a.put(it) }
            e.putString("recent_$to", a.toString())
        }
        val pos = positions(from)
        if (pos.length() > 0) {
            val n = if (from == to) JSONObject() else JSONObject(positions(to).toString())
            pos.keys().forEach { k -> n.put(map(k), pos.get(k)) }
            e.putString("pos_$to", n.toString())
            posCache.remove(to)
        }
        if (from != to) {
            Section.entries.forEach { s ->
                prefs.getString("lastcat_${from}_${s.name}", null)?.let { e.putString("lastcat_${to}_${s.name}", it) }
            }
        }
        e.apply()
    }

    @Synchronized
    fun delete(id: String) {
        save(playlists().filter { it.id != id })
        Section.entries.forEach {
            memory.remove(key(id, it))
            file(id, it).delete()
        }
        posCache.remove(id)
        Xmltv.forget(id)
        prefs.edit().remove("fav_$id").remove("recent_$id").remove("pos_$id").apply()
    }

    // -------------------------------------------------------------------- lists

    private fun key(id: String, s: Section) = "$id/${s.name}"
    private fun file(id: String, s: Section) = File(dir, "${id}_${s.name}.tsv")

    fun cached(id: String, s: Section): ChannelData? = memory[key(id, s)]

    fun hasCache(id: String, s: Section): Boolean = memory.containsKey(key(id, s)) || file(id, s).exists()

    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Same list asked twice at once (two screens): the second waits for the first, no double download. */
    suspend fun load(p: Playlist, s: Section, refresh: Boolean = false): ChannelData =
        locks.getOrPut(key(p.id, s)) { Mutex() }.withLock { loadLocked(p, s, refresh) }

    private suspend fun loadLocked(p: Playlist, s: Section, refresh: Boolean): ChannelData = withContext(Dispatchers.IO) {
        if (!refresh) {
            memory[key(p.id, s)]?.let { return@withContext it }
            val f = file(p.id, s)
            if (f.exists()) {
                return@withContext put(p.id, s, ChannelData(readCache(f)))
            }
        }
        val d = try {
            download(p, s)
        } catch (e: Exception) {
            Reports.loadFailed(p, s, e)
            throw e
        }
        val shown = put(p.id, s, d)
        listsVersion.value++
        if (s == Section.LIVE) {
            val at = System.currentTimeMillis()
            p.updatedAt = at
            p.channelCount = d.channels.size
            updateSaved(p.id) {
                it.updatedAt = at
                it.channelCount = d.channels.size
            }
        }
        shown
    }

    /** Keeps [d] in memory with the person's category order applied, and returns that. */
    private fun put(id: String, s: Section, d: ChannelData): ChannelData =
        d.ordered(categoryOrder(id, s)).also { memory[key(id, s)] = it }

    fun categoryOrder(id: String, s: Section): List<String> {
        val raw = prefs.getString("catorder_${id}_${s.name}", null) ?: return emptyList()
        return runCatching { JSONArray(raw).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
    }

    /**
     * Moves a category up (-1), down (+1) or to the top (0), saved per playlist and section.
     * Open screens pick up the new order at once.
     */
    fun moveCategory(id: String, s: Section, group: String, delta: Int) {
        val d = memory[key(id, s)] ?: return
        val hidden = hiddenCategories(id, s)
        val order = moveGroup(d.groups, group, delta) { it !in hidden }
        prefs.edit().putString("catorder_${id}_${s.name}", JSONArray(order).toString()).apply()
        memory[key(id, s)] = d.ordered(order)
        listsVersion.value++
    }

    /** Back to the provider's category order. */
    fun resetCategoryOrder(id: String, s: Section) {
        prefs.edit().remove("catorder_${id}_${s.name}").apply()
        val d = memory[key(id, s)] ?: return
        memory[key(id, s)] = ChannelData(d.channels)
        listsVersion.value++
    }

    /** Reads saved lists from disk into memory in the background, so opening them is instant. */
    fun warm(playlists: List<Playlist>) {
        scope.launch {
            for (p in playlists) {
                for (s in Section.entries) {
                    if (memory[key(p.id, s)] == null && file(p.id, s).exists()) runCatching { load(p, s) }
                }
            }
        }
    }

    /** Fills the Movies and Series caches in the background. */
    fun prefetch(p: Playlist) {
        if (p.type != PlaylistType.XTREAM) return
        scope.launch {
            for (s in listOf(Section.MOVIES, Section.SERIES)) runCatching { load(p, s, refresh = true) }
        }
    }

    private fun download(p: Playlist, s: Section): ChannelData {
        return when (p.type) {
        PlaylistType.M3U -> {
            var all: List<Channel>? = null
            var lastCode = 0
            // The agent picked in Settings first, then the common ones.
            for (agent in (listOf(userAgent) + FALLBACK_AGENTS).filter { it.isNotBlank() }.distinct()) {
                val req = Request.Builder().url(p.url.trim()).header("User-Agent", agent).build()
                all = Net.client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        lastCode = res.code
                        null
                    } else {
                        val body = res.body ?: throw IOException("Empty playlist")
                        body.charStream().buffered(1 shl 16).use { reader ->
                            M3uParser.parse(reader) { guide ->
                                // The playlist names its TV guide: remember it (unless one was typed in).
                                if (p.epgUrl.isBlank() || p.epgUrl == p.autoEpgUrl) {
                                    p.epgUrl = guide
                                    p.autoEpgUrl = guide
                                }
                            }
                        }
                    }
                }
                if (all != null) break
            }
            if (all == null) {
                // Refused, but it is an Xtream link: the provider's API usually still answers.
                val x = p.asXtreamIfPossible()
                if (x.type == PlaylistType.XTREAM) {
                    val list = runCatching { XtreamClient(x.server, x.username, x.password).fetchSection(s) }
                        .getOrElse { throw IOException(httpErrorMessage(lastCode)) }
                    writeCache(file(p.id, s), list)
                    return ChannelData(list)
                }
                throw IOException(httpErrorMessage(lastCode))
            }
            if (all.isEmpty()) throw IOException("No channels found in this playlist")
            // One download fills all three sections.
            val split = Section.entries.associateWith { ArrayList<Channel>() }
            for (c in all) {
                val sec = when {
                    "/movie/" in c.url -> Section.MOVIES
                    "/series/" in c.url -> Section.SERIES
                    else -> Section.LIVE
                }
                split.getValue(sec).add(c)
            }
            for ((sec, list) in split) {
                writeCache(file(p.id, sec), list)
                put(p.id, sec, ChannelData(list))
            }
            if (p.epgUrl.isNotBlank()) {
                updateSaved(p.id) {
                    // Only the guide link the playlist gives; a link typed in by hand stays.
                    if (it.epgUrl.isBlank() || it.epgUrl == it.autoEpgUrl) it.epgUrl = p.epgUrl
                    it.autoEpgUrl = p.autoEpgUrl
                }
            }
            memory.getValue(key(p.id, s))
        }
        PlaylistType.XTREAM -> {
            val list = XtreamClient(p.server, p.username, p.password).fetchSection(s)
            writeCache(file(p.id, s), list)
            ChannelData(list)
        }
        }
    }

    private fun clean(s: String): String =
        if (s.indexOf('\t') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
        } else {
            s
        }

    private fun writeCache(f: File, list: List<Channel>) {
        val tmp = File(f.path + ".tmp")
        tmp.bufferedWriter(Charsets.UTF_8, 1 shl 16).use { w ->
            for (c in list) {
                w.append(clean(c.name)).append('\t')
                    .append(clean(c.logo)).append('\t')
                    .append(clean(c.group)).append('\t')
                    .append(clean(c.url)).append('\t')
                    .append(clean(c.epgId)).append('\t')
                    .append(c.added.toString()).append('\t')
                    .append(if (c.radio) "1" else "0").append('\n')
            }
        }
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
    }

    private fun readCache(f: File): List<Channel> {
        val out = ArrayList<Channel>(8192)
        f.bufferedReader(Charsets.UTF_8, 1 shl 16).use { r ->
            while (true) {
                val line = r.readLine() ?: break
                // name, logo, group, url[, guide id, date added[, radio]]: older caches have fewer.
                val a = line.split('\t', limit = 7)
                when {
                    a.size >= 6 -> out.add(Channel(a[0], a[3], a[1], a[2], a[4], a[5].toLongOrNull() ?: 0L, a.size >= 7 && a[6] == "1"))
                    a.size >= 4 -> out.add(Channel(a[0], a[3], a[1], a[2]))
                }
            }
        }
        return out
    }

    suspend fun series(p: Playlist, seriesRef: String): SeriesDetails = withContext(Dispatchers.IO) {
        val k = "${p.id}/$seriesRef"
        seriesCache[k] ?: XtreamClient(p.server, p.username, p.password)
            .seriesInfo(seriesRef.removePrefix("series:"))
            .also { seriesCache[k] = it }
    }

    private val movieCache = ConcurrentHashMap<String, MediaInfo>()

    suspend fun movieInfo(p: Playlist, movie: Channel): MediaInfo = withContext(Dispatchers.IO) {
        if (p.type != PlaylistType.XTREAM) return@withContext MediaInfo()
        val k = "${p.id}/${movie.url}"
        movieCache[k] ?: XtreamClient(p.server, p.username, p.password)
            .vodInfo(streamIdOf(movie.url))
            .also { movieCache[k] = it }
    }

    private class EpgCache(val at: Long, val list: List<EpgEntry>)
    private val epgCache = ConcurrentHashMap<String, EpgCache>()

    /**
     * Now/next programmes for a live channel. The downloaded TV guide (XMLTV) answers at once
     * when it has the channel; otherwise Xtream servers are asked (cached for 10 minutes).
     */
    suspend fun epg(p: Playlist, channel: Channel): List<EpgEntry> = shifted(epgRaw(p, channel))

    private suspend fun epgRaw(p: Playlist, channel: Channel): List<EpgEntry> = withContext(Dispatchers.IO) {
        Xmltv.peek(p)?.entries(channel)?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        if (p.type != PlaylistType.XTREAM) {
            // M3U: the guide file is the only source; it is loaded once in the background.
            if (!hasGuide(p)) return@withContext emptyList()
            return@withContext runCatching { Xmltv.get(p) }.getOrNull()?.entries(channel) ?: emptyList()
        }
        if (!channel.url.contains("/live/")) return@withContext emptyList()
        Xmltv.warm(p)
        val k = "${p.id}/${channel.url}"
        val now = System.currentTimeMillis()
        epgCache[k]?.takeIf { now - it.at < 10 * 60_000 }?.let { return@withContext it.list }
        val list = runCatching {
            XtreamClient(p.server, p.username, p.password).shortEpg(streamIdOf(channel.url))
        }.getOrDefault(emptyList())
        epgCache[k] = EpgCache(now, list)
        list
    }

    private val guideCache = ConcurrentHashMap<String, EpgCache>()
    private val guideGate = Semaphore(4)

    /**
     * What the guide grid can show right away: the server's own guide when it was already
     * fetched, otherwise the downloaded TV guide file. Null = nothing yet.
     */
    fun guideCached(p: Playlist, channel: Channel): List<EpgEntry>? =
        (guideCache["${p.id}/${channel.url}"]?.list ?: Xmltv.peek(p)?.entries(channel))?.let { shifted(it) }

    /** True when [guide] has nothing better to add to [guideCached] (no request needed). */
    fun guideComplete(p: Playlist, channel: Channel): Boolean =
        p.type != PlaylistType.XTREAM || guideCache.containsKey("${p.id}/${channel.url}")

    /** The guide can show this playlist: Xtream logins, and M3U lists with a TV guide link. */
    fun hasGuide(p: Playlist): Boolean = p.type == PlaylistType.XTREAM || p.epgUrl.isNotBlank()

    /**
     * Full guide of a live channel for the TV guide grid. Xtream servers are asked per channel
     * (that answer has the catch-up flags), at most 4 at a time, cached for 30 minutes; the
     * TV guide file fills in when the server has nothing.
     */
    suspend fun guide(p: Playlist, channel: Channel): List<EpgEntry> = shifted(guideRaw(p, channel))

    private suspend fun guideRaw(p: Playlist, channel: Channel): List<EpgEntry> {
        if (!hasGuide(p)) return emptyList()
        if (p.type != PlaylistType.XTREAM) {
            return withContext(Dispatchers.IO) { runCatching { Xmltv.get(p) }.getOrNull()?.entries(channel) ?: emptyList() }
        }
        if (!channel.url.contains("/live/")) return emptyList()
        val k = "${p.id}/${channel.url}"
        val now = System.currentTimeMillis()
        guideCache[k]?.takeIf { now - it.at < 30 * 60_000 }?.let { return it.list }
        return guideGate.withPermit {
            guideCache[k]?.takeIf { now - it.at < 30 * 60_000 }?.let { return@withPermit it.list }
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    XtreamClient(p.server, p.username, p.password).fullEpg(streamIdOf(channel.url))
                }.getOrDefault(emptyList())
            }.ifEmpty { Xmltv.peek(p)?.entries(channel) ?: emptyList() }
            guideCache[k] = EpgCache(System.currentTimeMillis(), list)
            list
        }
    }

    /**
     * TV guide time correction, in minutes (Settings). Some providers send the guide in the wrong
     * time zone; this moves every programme by that much. Catch-up links keep the provider's own times.
     */
    var epgOffsetMinutes: Int
        get() = prefs.getInt("epg_offset_min", 0)
        set(v) = prefs.edit().putInt("epg_offset_min", v).apply()

    private fun shifted(list: List<EpgEntry>): List<EpgEntry> {
        val off = epgOffsetMinutes * 60_000L
        if (off == 0L || list.isEmpty()) return list
        return list.map { it.copy(start = it.start + off, end = it.end + off) }
    }

    /** Catch-up link for a past programme of [channel], or null if not possible. */
    fun catchup(p: Playlist, channel: Channel, e: EpgEntry): String? {
        if (p.type != PlaylistType.XTREAM || !e.hasArchive || e.start > System.currentTimeMillis()) return null
        return catchupUrl(XtreamClient.normalize(p.server), p.username, p.password, streamIdOf(channel.url), e)
    }

    private val accountCache = ConcurrentHashMap<String, Pair<Long, AccountInfo>>()

    /** Xtream subscription details, cached for an hour. Null for M3U or on error. */
    suspend fun account(p: Playlist): AccountInfo? = withContext(Dispatchers.IO) {
        if (p.type != PlaylistType.XTREAM) return@withContext null
        accountCache[p.id]?.takeIf { System.currentTimeMillis() - it.first < 60 * 60_000 }?.let { return@withContext it.second }
        runCatching { XtreamClient(p.server, p.username, p.password).accountInfo() }.getOrNull()?.also {
            accountCache[p.id] = System.currentTimeMillis() to it
        }
    }

    fun playlist(id: String): Playlist? = playlists().firstOrNull { it.id == id }

    // ---------------------------------------------------- playback positions

    private val posCache = ConcurrentHashMap<String, JSONObject>()

    private fun positions(pid: String): JSONObject = posCache.getOrPut(pid) {
        runCatching { JSONObject(prefs.getString("pos_$pid", null) ?: "{}") }.getOrDefault(JSONObject())
    }

    fun progress(pid: String, url: String): Progress? {
        val a = positions(pid).optJSONArray(url) ?: return null
        return Progress(a.optLong(0), a.optLong(1), a.optLong(2))
    }

    @Synchronized
    fun saveProgress(pid: String, url: String, position: Long, duration: Long) {
        if (duration <= 0 || position < 0) return
        val o = positions(pid)
        o.put(url, JSONArray().put(position).put(duration).put(System.currentTimeMillis()))
        if (o.length() > 800) {
            val oldest = o.keys().asSequence().toList()
                .sortedBy { o.optJSONArray(it)?.optLong(2) ?: 0L }
                .take(100)
            oldest.forEach { o.remove(it) }
        }
        prefs.edit().putString("pos_$pid", o.toString()).apply()
    }

    // -------------------------------------------------- favorites and history

    fun favorites(id: String): Set<String> = HashSet(prefs.getStringSet("fav_$id", emptySet()) ?: emptySet())

    fun toggleFavorite(id: String, url: String): Boolean {
        val s = favorites(id).toMutableSet()
        val added = if (url in s) {
            s.remove(url)
            false
        } else {
            s.add(url)
            true
        }
        prefs.edit().putStringSet("fav_$id", s).apply()
        return added
    }

    fun recent(id: String): List<String> {
        val raw = prefs.getString("recent_$id", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
    }

    fun addRecent(id: String, url: String) {
        val l = listOf(url) + recent(id).filter { it != url }
        val a = JSONArray()
        l.take(30).forEach { a.put(it) }
        prefs.edit().putString("recent_$id", a.toString()).apply()
    }

    // ------------------------------------------------------------- settings

    var autoRefreshHours: Int
        get() = prefs.getInt("auto_refresh_h", 12)
        set(v) = prefs.edit().putInt("auto_refresh_h", v).apply()

    /** ISO language code, or "" for the stream's default. */
    var audioLanguage: String
        get() = prefs.getString("audio_lang", "") ?: ""
        set(v) = prefs.edit().putString("audio_lang", v).apply()

    /** "" = off, "auto" = stream default, or an ISO language code. */
    var subtitleLanguage: String
        get() = prefs.getString("sub_lang", "") ?: ""
        set(v) = prefs.edit().putString("sub_lang", v).apply()

    /** Subtitle text size in percent of normal (75, 100, 130, 160). */
    var subtitleSize: Int
        get() = prefs.getInt("sub_size", 100)
        set(v) = prefs.edit().putInt("sub_size", v).apply()

    /** "white" | "yellow" | "cyan". */
    var subtitleColor: String
        get() = prefs.getString("sub_color", "white") ?: "white"
        set(v) = prefs.edit().putString("sub_color", v).apply()

    /** Dark box behind subtitles. */
    var subtitleBackground: Boolean
        get() = prefs.getBoolean("sub_bg", false)
        set(v) = prefs.edit().putBoolean("sub_bg", v).apply()

    /** "" = VIP Player, "ask", or a package name (VLC, MX Player). */
    var externalPlayer: String
        get() = prefs.getString("ext_player", "") ?: ""
        set(v) = prefs.edit().putString("ext_player", v).apply()

    /** Open the app straight on the last live channel watched. */
    var openLastChannel: Boolean
        get() = prefs.getBoolean("open_last_channel", false)
        set(v) = prefs.edit().putBoolean("open_last_channel", v).apply()

    /** The last live channel watched: playlist id and channel, or null. */
    fun lastLive(): Pair<String, Channel>? {
        val j = runCatching { JSONObject(prefs.getString("last_live", null) ?: return null) }.getOrNull() ?: return null
        val url = j.optString("url").ifEmpty { return null }
        return j.optString("pid") to Channel(j.optString("name"), url, j.optString("logo"), j.optString("group"), j.optString("epg"))
    }

    fun saveLastLive(pid: String, ch: Channel) {
        val j = JSONObject().put("pid", pid).put("name", ch.name).put("url", ch.url)
            .put("logo", ch.logo).put("group", ch.group).put("epg", ch.epgId)
        prefs.edit().putString("last_live", j.toString()).apply()
    }

    /** Open the app when the device starts. */
    var startOnBoot: Boolean
        get() = prefs.getBoolean("start_on_boot", false)
        set(v) = prefs.edit().putBoolean("start_on_boot", v).apply()

    /** The person's own TMDB key (actor photos); empty = not used. */
    var tmdbKey: String
        get() = prefs.getString("tmdb_key", "") ?: ""
        set(v) = prefs.edit().putString("tmdb_key", v.trim()).apply()

    /** The person's own OpenSubtitles API key; empty = the built-in one. */
    var subtitlesKey: String
        get() = prefs.getString("opensubtitles_key", "") ?: ""
        set(v) = prefs.edit().putString("opensubtitles_key", v.trim()).apply()

    /** The playlist opened last (TV home rows and voice search use it). */
    var lastPlaylistId: String
        get() = prefs.getString("last_playlist", "") ?: ""
        set(v) = prefs.edit().putString("last_playlist", v).apply()

    // ------------------------------------------------------------ playback

    /** Play the next episode automatically, with a countdown. */
    var autoplayNext: Boolean
        get() = prefs.getBoolean("autoplay_next", true)
        set(v) = prefs.edit().putBoolean("autoplay_next", v).apply()

    /** "Skip intro" jumps to this many seconds into an episode; 0 = no button. */
    var introSkipSeconds: Int
        get() = prefs.getInt("intro_skip_s", 90)
        set(v) = prefs.edit().putInt("intro_skip_s", v).apply()

    /** "small" | "normal" | "large" | "xl": how much video is buffered ahead. */
    var bufferSize: String
        get() = prefs.getString("buffer_size", "normal") ?: "normal"
        set(v) = prefs.edit().putString("buffer_size", v).apply()

    /** How many times a dropped stream reconnects before giving up: 0 = off, -1 = keep trying. */
    var reconnectTries: Int
        get() = prefs.getInt("reconnect_tries", 8)
        set(v) = prefs.edit().putInt("reconnect_tries", v).apply()

    /** User agent sent to the streams; "" = the default. */
    var userAgent: String
        get() = prefs.getString("user_agent", "") ?: ""
        set(v) = prefs.edit().putString("user_agent", v.trim()).apply()

    val streamAgent: String get() = userAgent.ifBlank { USER_AGENT }

    /** Player engine: "auto" (ExoPlayer, VLC when it fails), "exo" or "vlc". */
    var engine: String
        get() = prefs.getString("engine", "auto") ?: "auto"
        set(v) = prefs.edit().putString("engine", v).apply()

    /** Proxy for every connection: "" = none, "http://host:port" or "socks://host:port". */
    var proxy: String
        get() = prefs.getString("proxy", "") ?: ""
        set(v) = prefs.edit().putString("proxy", v.trim()).apply()

    var proxyUser: String
        get() = prefs.getString("proxy_user", "") ?: ""
        set(v) = prefs.edit().putString("proxy_user", v.trim()).apply()

    var proxyPassword: String
        get() = Crypto.decrypt(prefs.getString("proxy_pass", "") ?: "")
        set(v) = prefs.edit().putString("proxy_pass", if (v.isEmpty()) "" else Crypto.encrypt(v)).apply()

    /** "auto" = hardware first, with fallback; "software" = the device's software decoders first. */
    var decoder: String
        get() = prefs.getString("decoder", "auto") ?: "auto"
        set(v) = prefs.edit().putString("decoder", v).apply()

    /** Switch the TV's refresh rate to match the video (24/25/30/50/60 Hz). */
    var autoFrameRate: Boolean
        get() = prefs.getBoolean("auto_frame_rate", false)
        set(v) = prefs.edit().putBoolean("auto_frame_rate", v).apply()

    /** App language: "" = the device's, or "en", "fr", "ar", "he". */
    var language: String
        get() = prefs.getString("app_lang", "") ?: ""
        set(v) = prefs.edit().putString("app_lang", v).apply()

    /** Colour theme name, see ui/Theme.kt. */
    var theme: String
        get() = prefs.getString("theme", "gold") ?: "gold"
        set(v) = prefs.edit().putString("theme", v).apply()

    /**
     * Everything worth keeping, as JSON: playlists (with their logins, so the
     * file must be kept private), favorites, history, positions, categories
     * and settings. The list caches are left out; they download again.
     */
    fun exportBackup(): String {
        val o = JSONObject().put("app", "VIP Player").put("format", 1).put("createdAt", System.currentTimeMillis())
        val pl = JSONArray()
        // Playlists from the provider's panel stay out: they hold the provider's login, and
        // the panel sends them again to this device anyway.
        playlists().filterNot { Panel.isPanelPlaylist(it) }.forEach { pl.put(it.toJson()) }
        o.put("playlists", pl)
        val p = JSONObject()
        for ((k, v) in prefs.all) {
            if (k == "playlists") continue
            when (v) {
                is String -> p.put(k, JSONObject().put("t", "s").put("v", v))
                is Int -> p.put(k, JSONObject().put("t", "i").put("v", v))
                is Long -> p.put(k, JSONObject().put("t", "l").put("v", v))
                is Boolean -> p.put(k, JSONObject().put("t", "b").put("v", v))
                is Float -> p.put(k, JSONObject().put("t", "f").put("v", v.toDouble()))
                is Set<*> -> p.put(k, JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() })))
            }
        }
        o.put("prefs", p)
        return o.toString()
    }

    /** Restores [exportBackup] output. Returns the number of playlists restored. */
    fun importBackup(text: String): Int {
        val o = JSONObject(text)
        if (o.optString("app") != "VIP Player") throw IllegalArgumentException("This is not a VIP Player backup file")
        val p = o.optJSONObject("prefs") ?: JSONObject()
        val e = prefs.edit()
        for (k in p.keys()) {
            val item = p.optJSONObject(k) ?: continue
            when (item.optString("t")) {
                "s" -> e.putString(k, item.optString("v"))
                "i" -> e.putInt(k, item.optInt("v"))
                "l" -> e.putLong(k, item.optLong("v"))
                "b" -> e.putBoolean(k, item.optBoolean("v"))
                "f" -> e.putFloat(k, item.optDouble("v").toFloat())
                "set" -> {
                    val a = item.optJSONArray("v") ?: JSONArray()
                    e.putStringSet(k, (0 until a.length()).map { a.optString(it) }.toSet())
                }
            }
        }
        e.commit()
        posCache.clear()
        val pl = o.optJSONArray("playlists") ?: JSONArray()
        var n = 0
        for (i in 0 until pl.length()) {
            val j = pl.optJSONObject(i) ?: continue
            val p = runCatching { Playlist.fromJson(j) }.getOrNull() ?: continue
            // Panel playlists only ever come from the panel itself (older backups held them).
            if (Panel.isPanelPlaylist(p)) continue
            runCatching { upsert(p) }.onSuccess { n++ }
        }
        return n
    }

    private val refreshing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Refreshes playlists older than the chosen interval, quietly in the background. */
    fun autoRefresh() {
        val hours = autoRefreshHours
        if (hours <= 0) return
        val now = System.currentTimeMillis()
        for (p in playlists()) {
            if (now - p.updatedAt < hours * 3_600_000L) continue
            if (!refreshing.add(p.id)) continue
            scope.launch {
                try {
                    runCatching { load(p, Section.LIVE, refresh = true) }
                    if (p.type == PlaylistType.XTREAM) {
                        for (s in listOf(Section.MOVIES, Section.SERIES)) runCatching { load(p, s, refresh = true) }
                    }
                } finally {
                    refreshing.remove(p.id)
                }
            }
        }
    }

    fun refreshAll() {
        for (p in playlists()) {
            scope.launch {
                runCatching { load(p, Section.LIVE, refresh = true) }
                prefetch(p)
            }
        }
    }

    /** Clears downloaded lists and pictures. Playlists, favorites and positions are kept. */
    fun clearCache(context: Context) {
        memory.clear()
        seriesCache.clear()
        movieCache.clear()
        epgCache.clear()
        guideCache.clear()
        Xmltv.clear()
        dir.listFiles()?.forEach { it.delete() }
        context.cacheDir.resolve("images").deleteRecursively()
        context.cacheDir.resolve("updates").deleteRecursively()
    }

    // ---------------------------------------------- parental control, hiding

    private fun catKey(pid: String, s: Section, group: String) = "$pid|${s.name}|$group"

    fun hiddenCategories(pid: String, s: Section): Set<String> {
        val prefix = "$pid|${s.name}|"
        return (prefs.getStringSet("hidden_cats", emptySet()) ?: emptySet())
            .filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
    }

    fun lockedCategories(pid: String, s: Section): Set<String> {
        val prefix = "$pid|${s.name}|"
        return (prefs.getStringSet("locked_cats", emptySet()) ?: emptySet())
            .filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
    }

    private fun toggleIn(prefKey: String, value: String): Boolean {
        val set = HashSet(prefs.getStringSet(prefKey, emptySet()) ?: emptySet())
        val added = if (value in set) {
            set.remove(value)
            false
        } else {
            set.add(value)
            true
        }
        prefs.edit().putStringSet(prefKey, set).apply()
        return added
    }

    fun toggleHidden(pid: String, s: Section, group: String) = toggleIn("hidden_cats", catKey(pid, s, group))
    fun toggleLocked(pid: String, s: Section, group: String) = toggleIn("locked_cats", catKey(pid, s, group))
    fun showAllCategories() = prefs.edit().remove("hidden_cats").apply()
    fun hiddenCount(): Int = prefs.getStringSet("hidden_cats", emptySet())?.size ?: 0

    val hasPin: Boolean get() = prefs.getString("pin_hash", null) != null

    fun setPin(pin: String?) {
        if (pin.isNullOrEmpty()) {
            prefs.edit().remove("pin_hash").remove("locked_cats").apply()
        } else {
            prefs.edit().putString("pin_hash", pinHash(pin)).apply()
        }
    }

    fun checkPin(pin: String): Boolean = prefs.getString("pin_hash", null) == pinHash(pin)

    private fun pinHash(pin: String): String {
        val salt = prefs.getString("pin_salt", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("pin_salt", it).apply()
        }
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Locked categories opened since the app started (PIN asked once per session). */
    val unlockedThisSession: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    fun lastCategory(pid: String, s: Section): String? = prefs.getString("lastcat_${pid}_${s.name}", null)
    fun setLastCategory(pid: String, s: Section, c: String) = prefs.edit().putString("lastcat_${pid}_${s.name}", c).apply()
}
