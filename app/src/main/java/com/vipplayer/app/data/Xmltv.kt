package com.vipplayer.app.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * The provider's whole TV guide (an XMLTV file), downloaded once and kept on the device.
 *
 * The guide grid and the now/next lines read it from memory, so they show at once
 * instead of asking the server channel by channel. It also gives M3U playlists a guide.
 * Only the programmes of the playlist's own channels, from 3 hours ago to 2 days ahead,
 * are kept; the file is fetched again after 12 hours.
 */
object Xmltv {
    private const val MAX_AGE = 12 * 3_600_000L
    private const val BACK = 3 * 3_600_000L
    private const val AHEAD = 48 * 3_600_000L
    private const val DESC_MAX = 400

    /** A loaded guide: programmes by channel id (lower case), and channel ids by display name. */
    class Guide(val at: Long, val byId: Map<String, List<EpgEntry>>, val idByName: Map<String, String>) {
        /** The programmes of [ch], matched by its guide id, else by its name. Null = not in the guide. */
        fun entries(ch: Channel): List<EpgEntry>? {
            if (ch.epgId.isNotEmpty()) byId[ch.epgId.lowercase()]?.let { return it }
            val id = idByName[normName(ch.name)] ?: return null
            return byId[id]
        }

        val isEmpty: Boolean get() = byId.isEmpty()
    }

    private val memory = ConcurrentHashMap<String, Guide>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val failedAt = ConcurrentHashMap<String, Long>()

    /** The guide link of a playlist: Xtream servers publish it at xmltv.php. */
    fun url(p: Playlist): String? = when {
        p.epgUrl.isNotBlank() -> p.epgUrl.trim()
        p.type == PlaylistType.XTREAM -> runCatching {
            "${XtreamClient.normalize(p.server)}/xmltv.php".toHttpUrl().newBuilder()
                .addQueryParameter("username", p.username)
                .addQueryParameter("password", p.password)
                .build().toString()
        }.getOrNull()
        else -> null
    }

    /** The guide if it is already in memory; never downloads. */
    fun peek(p: Playlist): Guide? = memory[p.id]

    /** Loads the guide in the background, so it is ready when the guide or the preview needs it. */
    fun warm(p: Playlist) {
        if (memory[p.id] != null || url(p) == null) return
        Store.scope.launch { runCatching { get(p) } }
    }

    fun clear() {
        memory.clear()
        failedAt.clear()
    }

    fun forget(id: String) {
        memory.remove(id)
        file(id).delete()
    }

    private fun file(id: String) = File(Store.cacheDir, "${id}_EPG.tsv")

    /**
     * The guide of [p]: from memory, else the saved file, else downloaded. A guide older
     * than 12 hours is downloaded again; if that fails the old one is still used.
     * Null when the playlist has no guide or it could not be loaded.
     */
    suspend fun get(p: Playlist): Guide? {
        val now = System.currentTimeMillis()
        memory[p.id]?.takeIf { now - it.at < MAX_AGE }?.let { return it }
        return locks.getOrPut(p.id) { Mutex() }.withLock {
            memory[p.id]?.takeIf { System.currentTimeMillis() - it.at < MAX_AGE }?.let { return@withLock it }
            val f = file(p.id)
            if (memory[p.id] == null && f.exists()) {
                runCatching { read(f) }.getOrNull()?.let { memory[p.id] = it }
            }
            val have = memory[p.id]
            if (have != null && System.currentTimeMillis() - have.at < MAX_AGE) return@withLock have
            // After a failed download wait 30 minutes before trying again.
            if ((failedAt[p.id] ?: 0L) > System.currentTimeMillis() - 30 * 60_000L) return@withLock have
            val fresh = runCatching { download(p) }.onFailure { failedAt[p.id] = System.currentTimeMillis() }.getOrNull()
            if (fresh != null && !fresh.isEmpty) {
                runCatching { write(f, fresh) }
                memory[p.id] = fresh
                fresh
            } else {
                have
            }
        }
    }

    private suspend fun download(p: Playlist): Guide? {
        val link = url(p) ?: return null
        // Only the playlist's own channels are kept, which keeps memory small.
        val live = runCatching { Store.load(p, Section.LIVE) }.getOrNull()
        val ids = HashSet<String>()
        val names = HashSet<String>()
        live?.channels?.forEach { c ->
            if (c.epgId.isNotEmpty()) ids.add(c.epgId.lowercase())
            names.add(normName(c.name))
        }
        val req = Request.Builder().url(link).header("User-Agent", USER_AGENT).build()
        return Net.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException(httpErrorMessage(res.code))
            val body = res.body ?: throw IOException("Empty guide")
            val parser = android.util.Xml.newPullParser()
            parser.setInput(unzip(body.byteStream()), null)
            parse(parser, System.currentTimeMillis(), if (live == null) null else ids, if (live == null) null else names)
        }
    }

    /** Guide files are often gzip-compressed (.xml.gz): detected from the first bytes. */
    internal fun unzip(raw: InputStream): InputStream {
        val b = BufferedInputStream(raw, 1 shl 16)
        b.mark(2)
        val m1 = b.read()
        val m2 = b.read()
        b.reset()
        return if (m1 == 0x1f && m2 == 0x8b) BufferedInputStream(GZIPInputStream(b, 1 shl 16), 1 shl 16) else b
    }

    /**
     * Reads an XMLTV document. [wantIds] / [wantNames]: keep only these channels (null = all).
     * Programmes outside 3 hours ago .. 2 days ahead of [now] are skipped.
     */
    fun parse(x: XmlPullParser, now: Long, wantIds: Set<String>?, wantNames: Set<String>?): Guide {
        val from = now - BACK
        val to = now + AHEAD
        val idByName = HashMap<String, String>()
        val keep = HashSet<String>()
        val byId = HashMap<String, ArrayList<EpgEntry>>()
        var event = x.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (x.name) {
                    "channel" -> {
                        val id = (x.getAttributeValue(null, "id") ?: "").trim().lowercase()
                        val names = ArrayList<String>()
                        val depth = x.depth
                        while (true) {
                            val e = x.next()
                            if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && x.depth == depth)) break
                            if (e == XmlPullParser.START_TAG && x.name == "display-name") names.add(normName(x.nextText()))
                        }
                        if (id.isNotEmpty()) {
                            var wanted = wantIds == null || id in wantIds
                            for (n in names) {
                                if (n.isEmpty()) continue
                                if (wantNames == null || n in wantNames) {
                                    idByName.putIfAbsent(n, id)
                                    wanted = true
                                }
                            }
                            if (wanted) keep.add(id)
                        }
                    }
                    "programme" -> {
                        val id = (x.getAttributeValue(null, "channel") ?: "").trim().lowercase()
                        val start = parseTime(x.getAttributeValue(null, "start"))
                        val stop = parseTime(x.getAttributeValue(null, "stop"))
                        val wanted = id.isNotEmpty() && (wantIds == null || id in keep || id in wantIds)
                        if (!wanted || start == null || stop == null || stop <= from || start >= to || stop <= start) {
                            skip(x)
                        } else {
                            var title = ""
                            var desc = ""
                            val depth = x.depth
                            while (true) {
                                val e = x.next()
                                if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && x.depth == depth)) break
                                if (e == XmlPullParser.START_TAG) {
                                    when (x.name) {
                                        "title" -> if (title.isEmpty()) title = x.nextText().trim()
                                        "desc" -> if (desc.isEmpty()) desc = x.nextText().trim().take(DESC_MAX)
                                        else -> skip(x)
                                    }
                                }
                            }
                            byId.getOrPut(id) { ArrayList() }.add(EpgEntry(title.ifEmpty { "No title" }, start, stop, desc))
                        }
                    }
                }
            }
            event = x.next()
        }
        for (l in byId.values) l.sortBy { it.start }
        return Guide(now, byId, idByName)
    }

    private fun skip(x: XmlPullParser) {
        if (x.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth > 0) {
            when (x.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /** XMLTV time: "20240510143000 +0200" (the offset is optional, UTC when missing). */
    fun parseTime(s: String?): Long? {
        val t = s?.trim() ?: return null
        if (t.length < 12 || !t.substring(0, 12).all { it.isDigit() }) return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(
            t.substring(0, 4).toInt(), t.substring(4, 6).toInt() - 1, t.substring(6, 8).toInt(),
            t.substring(8, 10).toInt(), t.substring(10, 12).toInt(),
            if (t.length >= 14 && t[12].isDigit() && t[13].isDigit()) t.substring(12, 14).toInt() else 0,
        )
        var ms = cal.timeInMillis
        val m = Regex("""([+-])(\d{2}):?(\d{2})$""").find(t)
        if (m != null) {
            val (sign, hh, mm) = m.destructured
            val off = (hh.toInt() * 60 + mm.toInt()) * 60_000L
            ms -= if (sign == "+") off else -off
        }
        return ms
    }

    /** Channel names compared without case, spaces, punctuation or "HD"/"FHD" marks. */
    fun normName(s: String): String {
        val b = StringBuilder(s.length)
        for (ch in s.lowercase()) if (ch.isLetterOrDigit()) b.append(ch)
        var r = b.toString()
        for (suffix in listOf("uhd", "fhd", "hd", "sd", "4k")) {
            if (r.length > suffix.length + 1 && r.endsWith(suffix)) {
                r = r.dropLast(suffix.length)
                break
            }
        }
        return r
    }

    // ------------------------------------------------------------ saved copy

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    private fun write(f: File, g: Guide) {
        val tmp = File(f.path + ".tmp")
        tmp.bufferedWriter(Charsets.UTF_8, 1 shl 16).use { w ->
            w.append("T\t").append(g.at.toString()).append('\n')
            for ((n, id) in g.idByName) w.append("N\t").append(clean(n)).append('\t').append(clean(id)).append('\n')
            for ((id, list) in g.byId) {
                for (e in list) {
                    w.append("P\t").append(clean(id)).append('\t').append(e.start.toString()).append('\t')
                        .append(e.end.toString()).append('\t').append(clean(e.title)).append('\t')
                        .append(clean(e.description)).append('\n')
                }
            }
        }
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
    }

    private fun read(f: File): Guide {
        var at = 0L
        val idByName = HashMap<String, String>()
        val byId = HashMap<String, ArrayList<EpgEntry>>()
        val from = System.currentTimeMillis() - BACK
        f.bufferedReader(Charsets.UTF_8, 1 shl 16).use { r ->
            while (true) {
                val line = r.readLine() ?: break
                when {
                    line.startsWith("T\t") -> at = line.substring(2).toLongOrNull() ?: 0L
                    line.startsWith("N\t") -> {
                        val a = line.split('\t', limit = 3)
                        if (a.size == 3) idByName[a[1]] = a[2]
                    }
                    line.startsWith("P\t") -> {
                        val a = line.split('\t', limit = 6)
                        if (a.size < 5) continue
                        val start = a[2].toLongOrNull() ?: continue
                        val end = a[3].toLongOrNull() ?: continue
                        if (end <= from) continue
                        byId.getOrPut(a[1]) { ArrayList() }.add(EpgEntry(a[4], start, end, a.getOrElse(5) { "" }))
                    }
                }
            }
        }
        return Guide(at, byId, idByName)
    }
}
