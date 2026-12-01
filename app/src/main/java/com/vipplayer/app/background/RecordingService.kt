package com.vipplayer.app.background

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.vipplayer.app.MainActivity
import com.vipplayer.app.R
import com.vipplayer.app.data.Net
import com.vipplayer.app.data.USER_AGENT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Saves live streams to files while it runs (foreground service, so Android
 * keeps it alive). Direct streams (.ts) are copied as they arrive; HLS
 * (.m3u8) is followed segment by segment. Encrypted streams are not recorded.
 */
class RecordingService : Service() {
    companion object {
        const val ACTION_START = "vip.rec.START"
        const val ACTION_STOP = "vip.rec.STOP"
        private const val NOTE_ID = 4242
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        when (intent?.action) {
            ACTION_START -> {
                goForeground()
                if (id != null && !jobs.containsKey(id)) start(id)
            }
            ACTION_STOP -> if (id != null) {
                jobs[id]?.cancel()
                calls[id]?.cancel()
            }
        }
        if (jobs.isEmpty()) stopSelfSoon()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        Alarms.channels(this)
        val n = note()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTE_ID, n, type)
    }

    private fun note(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val titles = jobs.keys.mapNotNull { Recordings.get(it)?.title }
        return NotificationCompat.Builder(this, Alarms.CH_RECORDING)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(if (titles.size > 1) "Recording ${titles.size} programmes" else "Recording")
            .setContentText(titles.joinToString(", ").ifEmpty { "Starting…" })
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    private fun start(id: String) {
        val r = Recordings.get(id) ?: return
        Recordings.update(id) { it.copy(status = RecStatus.RECORDING, error = "") }
        val job = scope.launch {
            var status = RecStatus.DONE
            var error = ""
            try {
                FileOutputStream(File(r.file), true).use { out ->
                    record(id, r.channel.url, r.end + Recordings.POST_ROLL, out)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                status = RecStatus.STOPPED
                error = "Stopped"
            } catch (e: Exception) {
                status = RecStatus.FAILED
                error = e.message ?: e.toString()
            }
            val size = File(r.file).length()
            if (status == RecStatus.FAILED && size > 512 * 1024) {
                // Something was saved: keep it, and say it is incomplete.
                status = RecStatus.DONE
                error = "Incomplete: $error"
            }
            Recordings.update(id) { it.copy(status = status, error = error, bytes = size) }
        }
        jobs[id] = job
        job.invokeOnCompletion {
            jobs.remove(id)
            calls.remove(id)
            if (jobs.isEmpty()) stopSelfSoon() else refreshNote()
        }
        refreshNote()
    }

    private fun refreshNote() {
        runCatching { androidx.core.app.NotificationManagerCompat.from(this).notify(NOTE_ID, note()) }
    }

    private fun stopSelfSoon() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        calls.values.forEach { it.cancel() }
        super.onDestroy()
    }

    // ---------------------------------------------------------------- copying

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()

    private suspend fun record(id: String, url: String, until: Long, out: OutputStream) {
        if (url.contains(".m3u8")) hls(id, url, until, out) else direct(id, url, until, out)
    }

    /** Direct stream: copy bytes; reconnect if the provider drops the connection. */
    private suspend fun direct(id: String, url: String, until: Long, out: OutputStream) {
        var failures = 0
        val buf = ByteArray(64 * 1024)
        while (System.currentTimeMillis() < until) {
            coroutineContext.ensureActive()
            val call = Net.client.newCall(request(url))
            calls[id] = call
            try {
                call.execute().use { res ->
                    if (!res.isSuccessful) throw IOException("The provider refused the stream (HTTP ${res.code})")
                    val type = res.header("Content-Type").orEmpty()
                    if (type.contains("mpegurl", ignoreCase = true)) {
                        // The link is really a playlist.
                        res.close()
                        hls(id, url, until, out)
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

    private fun fetchText(id: String, url: String): String {
        val call = Net.client.newCall(request(url))
        calls[id] = call
        call.execute().use { res ->
            if (!res.isSuccessful) throw IOException("The provider refused the stream (HTTP ${res.code})")
            return res.body?.string() ?: ""
        }
    }

    private fun resolve(base: String, ref: String): String =
        base.toHttpUrlOrNull()?.resolve(ref)?.toString() ?: ref

    /** HLS: follow the live playlist and append each new segment. */
    private suspend fun hls(id: String, url: String, until: Long, out: OutputStream) {
        var media = url
        var text = fetchText(id, media)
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
            text = fetchText(id, media)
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
                Regex("#EXT-X-MAP:.*URI=\"([^\"]+)\"").find(text)?.groupValues?.get(1)?.let { download(id, resolve(media, it), out) }
                wroteInit = true
            }
            val target = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 6
            for (line in text.lines()) {
                val l = line.trim()
                if (l.isEmpty() || l.startsWith("#")) continue
                val seg = resolve(media, l)
                if (seen.add(seg)) {
                    download(id, seg, out)
                    if (seen.size > 200) seen.remove(seen.first())
                }
                if (System.currentTimeMillis() >= until) return
            }
            if (text.contains("#EXT-X-ENDLIST")) return
            delay((target * 1000 / 2).coerceIn(1_000, 10_000))
            text = try {
                fetchText(id, media).also { failures = 0 }
            } catch (e: IOException) {
                if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("Stopped")
                if (++failures > 10) throw e
                text
            }
        }
    }

    private fun download(id: String, url: String, out: OutputStream) {
        val call = Net.client.newCall(request(url))
        calls[id] = call
        call.execute().use { res ->
            if (!res.isSuccessful) return
            res.body?.byteStream()?.copyTo(out, 64 * 1024)
        }
    }
}
