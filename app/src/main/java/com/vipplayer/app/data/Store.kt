package com.vipplayer.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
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
    private val seasonCache = ConcurrentHashMap<String, List<Season>>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("vip", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "cache").apply { mkdirs() }
    }

    // ---------------------------------------------------------------- playlists

    fun playlists(): List<Playlist> {
        val raw = prefs.getString("playlists", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { Playlist.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<Playlist>) {
        val a = JSONArray()
        list.forEach { a.put(it.toJson()) }
        prefs.edit().putString("playlists", a.toString()).apply()
    }

    @Synchronized
    fun upsert(p: Playlist) {
        val l = playlists().toMutableList()
        val i = l.indexOfFirst { it.id == p.id }
        if (i < 0) l.add(p) else l[i] = p
        save(l)
    }

    @Synchronized
    fun delete(id: String) {
        save(playlists().filter { it.id != id })
        Section.entries.forEach {
            memory.remove(key(id, it))
            file(id, it).delete()
        }
        prefs.edit().remove("fav_$id").remove("recent_$id").apply()
    }

    // -------------------------------------------------------------------- lists

    private fun key(id: String, s: Section) = "$id/${s.name}"
    private fun file(id: String, s: Section) = File(dir, "${id}_${s.name}.tsv")

    fun cached(id: String, s: Section): ChannelData? = memory[key(id, s)]

    suspend fun load(p: Playlist, s: Section, refresh: Boolean = false): ChannelData = withContext(Dispatchers.IO) {
        if (!refresh) {
            memory[key(p.id, s)]?.let { return@withContext it }
            val f = file(p.id, s)
            if (f.exists()) {
                val d = ChannelData(readCache(f))
                memory[key(p.id, s)] = d
                return@withContext d
            }
        }
        val d = download(p, s)
        memory[key(p.id, s)] = d
        if (s == Section.LIVE) {
            p.updatedAt = System.currentTimeMillis()
            p.channelCount = d.channels.size
            upsert(p)
        }
        d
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

    private fun download(p: Playlist, s: Section): ChannelData = when (p.type) {
        PlaylistType.M3U -> {
            var all: List<Channel>? = null
            var lastCode = 0
            for (agent in FALLBACK_AGENTS) {
                val req = Request.Builder().url(p.url.trim()).header("User-Agent", agent).build()
                all = Net.client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        lastCode = res.code
                        null
                    } else {
                        val body = res.body ?: throw IOException("Empty playlist")
                        body.charStream().buffered(1 shl 16).use { M3uParser.parse(it) }
                    }
                }
                if (all != null) break
            }
            if (all == null) throw IOException(httpErrorMessage(lastCode))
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
                memory[key(p.id, sec)] = ChannelData(list)
            }
            memory.getValue(key(p.id, s))
        }
        PlaylistType.XTREAM -> {
            val list = XtreamClient(p.server, p.username, p.password).fetchSection(s)
            writeCache(file(p.id, s), list)
            ChannelData(list)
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
                    .append(clean(c.url)).append('\n')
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
                val a = line.split('\t', limit = 4)
                if (a.size == 4) out.add(Channel(a[0], a[3], a[1], a[2]))
            }
        }
        return out
    }

    suspend fun seasons(p: Playlist, seriesRef: String): List<Season> = withContext(Dispatchers.IO) {
        val k = "${p.id}/$seriesRef"
        seasonCache[k] ?: XtreamClient(p.server, p.username, p.password)
            .seriesInfo(seriesRef.removePrefix("series:"))
            .also { seasonCache[k] = it }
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
}
