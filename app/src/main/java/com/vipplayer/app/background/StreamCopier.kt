package com.vipplayer.app.background

import com.vipplayer.app.data.Net
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/**
 * Saves a live stream as it arrives. Direct streams (.ts) are copied byte by
 * byte, reconnecting if the provider drops the connection; HLS (.m3u8) is
 * followed segment by segment. Encrypted HLS is refused. Used by recordings
 * and by live TV pause (timeshift).
 */
class StreamCopier(private val onCall: (Call) -> Unit = {}) {
    // ---------------------------------------------------------------- copying

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", com.vipplayer.app.data.Store.streamAgent).build()

    /** Copies [url] into [out] until the clock passes [until] (or the stream ends, or the job is cancelled). */
    suspend fun copy(url: String, until: Long, out: OutputStream) {
        if (url.contains(".m3u8")) hls(url, until, out) else direct(url, until, out)
    }

    /** Direct stream: copy bytes; reconnect if the provider drops the connection. */
    private suspend fun direct(url: String, until: Long, out: OutputStream) {
        var failures = 0
        val buf = ByteArray(64 * 1024)
        while (System.currentTimeMillis() < until) {
            coroutineContext.ensureActive()
            val call = Net.client.newCall(request(url))
            onCall(call)
            try {
                call.execute().use { res ->
                    if (!res.isSuccessful) throw IOException("The provider refused the stream (HTTP ${res.code})")
                    val type = res.header("Content-Type").orEmpty()
                    if (type.contains("mpegurl", ignoreCase = true)) {
                        // The link is really a playlist.
                        res.close()
                        hls(url, until, out)
                        return
                    }
                    val input = res.body?.byteStream() ?: throw IOException("Empty stream")
                    var total = 0L
                    while (System.currentTimeMillis() < until) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        if (total > 4 * 1024 * 1024) failures = 0
                    }
                }
            } catch (e: IOException) {
                if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("Stopped")
                if (++failures > 10) throw e
            }
            if (System.currentTimeMillis() < until) delay(2_000)
        }
    }

    private fun fetchText(url: String): String {
        val call = Net.client.newCall(request(url))
        onCall(call)
        call.execute().use { res ->
            if (!res.isSuccessful) throw IOException("The provider refused the stream (HTTP ${res.code})")
            return res.body?.string() ?: ""
        }
    }

    private fun resolve(base: String, ref: String): String =
        base.toHttpUrlOrNull()?.resolve(ref)?.toString() ?: ref

    /** HLS: follow the live playlist and append each new segment. */
    private suspend fun hls(url: String, until: Long, out: OutputStream) {
        var media = url
        var text = fetchText(media)
        if (text.contains("#EXT-X-STREAM-INF")) {
            // Master playlist: take the best quality.
            var best = -1L
            var pick: String? = null
            val lines = text.lines()
            for (i in lines.indices) {
                val l = lines[i]
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                    val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
                    if (bw > best) {
                        best = bw
                        pick = uri.trim()
                    }
                }
            }
            media = resolve(url, pick ?: throw IOException("No video in this playlist"))
            text = fetchText(media)
        }
        val seen = LinkedHashSet<String>()
        var wroteInit = false
        var failures = 0
        while (System.currentTimeMillis() < until) {
            coroutineContext.ensureActive()
            if (Regex("#EXT-X-KEY:.*METHOD=(?!NONE)").containsMatchIn(text)) {
                throw IOException("This channel is encrypted, so it can't be recorded")
            }
            if (!wroteInit) {
                Regex("#EXT-X-MAP:.*URI=\"([^\"]+)\"").find(text)?.groupValues?.get(1)?.let { download(resolve(media, it), out) }
                wroteInit = true
            }
            val target = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 6
            for (line in text.lines()) {
                val l = line.trim()
                if (l.isEmpty() || l.startsWith("#")) continue
                val seg = resolve(media, l)
                if (seen.add(seg)) {
                    download(seg, out)
                    if (seen.size > 200) seen.remove(seen.first())
                }
                if (System.currentTimeMillis() >= until) return
            }
            if (text.contains("#EXT-X-ENDLIST")) return
            delay((target * 1000 / 2).coerceIn(1_000, 10_000))
            text = try {
                fetchText(media).also { failures = 0 }
            } catch (e: IOException) {
                if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("Stopped")
                if (++failures > 10) throw e
                text
            }
        }
    }

    private fun download(url: String, out: OutputStream) {
        val call = Net.client.newCall(request(url))
        onCall(call)
        call.execute().use { res ->
            if (!res.isSuccessful) return
            res.body?.byteStream()?.copyTo(out, 64 * 1024)
        }
    }
}
