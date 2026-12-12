package com.vipplayer.app.background

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vipplayer.app.MainActivity
import com.vipplayer.app.R
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Net
import com.vipplayer.app.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class DlStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED }

/** A movie or episode saved on the device to watch without internet. */
data class Download(
    val id: String,
    val playlistId: String,
    val channel: Channel,
    val file: String,
    val status: DlStatus,
    val bytes: Long = 0,
    val total: Long = -1,
    val error: String = "",
    val addedAt: Long = System.currentTimeMillis(),
) {
    val fraction: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("pid", playlistId).put("file", file).put("status", status.name)
        .put("bytes", bytes).put("total", total).put("error", error).put("added", addedAt)
        .put("cName", channel.name).put("cUrl", channel.url).put("cLogo", channel.logo).put("cGroup", channel.group)

    companion object {
        fun fromJson(j: JSONObject) = Download(
            j.getString("id"), j.optString("pid"),
            Channel(j.optString("cName"), j.optString("cUrl"), j.optString("cLogo"), j.optString("cGroup")),
            j.optString("file"),
            runCatching { DlStatus.valueOf(j.optString("status")) }.getOrDefault(DlStatus.FAILED),
            j.optLong("bytes"), j.optLong("total", -1), j.optString("error"), j.optLong("added"),
        )
    }
}

/**
 * Downloads of movies and episodes, one at a time, in a foreground service.
 * A download can be paused and resumed (it continues where it stopped), and
 * it also picks up again by itself after the connection drops.
 */
object Downloads {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val _list = MutableStateFlow<List<Download>>(emptyList())
    val list: StateFlow<List<Download>> = _list

    fun init(ctx: Context) {
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("downloads", Context.MODE_PRIVATE)
        _list.value = runCatching {
            val a = JSONArray(prefs.getString("list", "[]"))
            (0 until a.length()).map { Download.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList()).map {
            // The app was closed while downloading: it carries on from where it was when the app opens.
            if (it.status == DlStatus.RUNNING) it.copy(status = DlStatus.QUEUED) else it
        }
    }

    fun dir(): File {
        val base = app.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(app.filesDir, "downloads")
        return File(base, "VIP Downloads").apply { mkdirs() }
    }

    /** Free space where downloads are saved, in bytes. */
    fun freeSpace(): Long = runCatching { StatFs(dir().path).availableBytes }.getOrDefault(-1L)

    @Synchronized
    private fun write(l: List<Download>) {
        val a = JSONArray()
        l.forEach { a.put(it.toJson()) }
        prefs.edit().putString("list", a.toString()).apply()
        _list.value = l
    }

    fun get(id: String): Download? = _list.value.firstOrNull { it.id == id }

    /** The download of this movie or episode, if there is one. */
    fun find(url: String): Download? = _list.value.firstOrNull { it.channel.url == url }

    @Synchronized
    fun update(id: String, change: (Download) -> Download) {
        write(_list.value.map { if (it.id == id) change(it) else it })
    }

    /** Adds [channel] (a movie or an episode) to the downloads and starts it. */
    fun add(playlistId: String, channel: Channel): Download {
        find(channel.url)?.let { existing ->
            if (existing.status == DlStatus.PAUSED || existing.status == DlStatus.FAILED) resume(existing.id)
            return existing
        }
        val ext = channel.url.substringAfterLast('.', "mp4").substringBefore('?').take(5).ifEmpty { "mp4" }
        val safe = channel.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80).trim()
        var f = File(dir(), "$safe.$ext")
        var n = 2
        while (f.exists() || _list.value.any { it.file == f.path }) f = File(dir(), "$safe ($n).$ext").also { n++ }
        val d = Download("${channel.url.hashCode()}_${System.currentTimeMillis()}", playlistId, channel, f.path, DlStatus.QUEUED)
        write(_list.value + d)
        kick()
        return d
    }

    fun pause(id: String) {
        val d = get(id) ?: return
        if (d.status == DlStatus.QUEUED) update(id) { it.copy(status = DlStatus.PAUSED) }
        if (d.status == DlStatus.RUNNING) {
            app.startService(Intent(app, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE).putExtra("id", id))
        }
    }

    fun resume(id: String) {
        update(id) { it.copy(status = DlStatus.QUEUED, error = "") }
        kick()
    }

    fun delete(id: String) {
        pause(id)
        get(id)?.let { File(it.file).delete() }
        write(_list.value.filter { it.id != id })
    }

    /** Starts the service if something is waiting. */
    fun kick() {
        if (_list.value.none { it.status == DlStatus.QUEUED }) return
        val i = Intent(app, DownloadService::class.java).setAction(DownloadService.ACTION_RUN)
        try {
            ContextCompat.startForegroundService(app, i)
        } catch (e: Exception) {
            _list.value.filter { it.status == DlStatus.QUEUED }.forEach { d ->
                update(d.id) { it.copy(status = DlStatus.PAUSED, error = "Android did not allow the download to start. Open VIP Player and resume it.") }
            }
        }
    }

    internal fun next(): Download? = _list.value.firstOrNull { it.status == DlStatus.QUEUED }
}

class DownloadService : Service() {
    companion object {
        const val ACTION_RUN = "vip.dl.RUN"
        const val ACTION_PAUSE = "vip.dl.PAUSE"
        private const val NOTE_ID = 4343
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    private var currentId: String? = null
    private var call: Call? = null
    private val pauseRequested = HashSet<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_PAUSE -> intent.getStringExtra("id")?.let { id ->
                synchronized(pauseRequested) { pauseRequested.add(id) }
                if (id == currentId) call?.cancel()
            }
        }
        if (worker?.isActive != true) {
            worker = scope.launch { runQueue() }
            worker?.invokeOnCompletion { stopNow() }
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        Alarms.channels(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTE_ID, note(null), type)
    }

    private fun note(d: Download?): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, Alarms.CH_RECORDING)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(if (d == null) "Downloading" else "Downloading ${d.channel.name}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (d != null && d.total > 0) {
            b.setProgress(1000, (d.fraction * 1000).toInt(), false)
            b.setContentText("${(d.fraction * 100).toInt()}%")
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    private suspend fun runQueue() {
        while (true) {
            coroutineContext.ensureActive()
            val d = Downloads.next() ?: return
            currentId = d.id
            synchronized(pauseRequested) { pauseRequested.remove(d.id) }
            Downloads.update(d.id) { it.copy(status = DlStatus.RUNNING, error = "") }
            var tries = 0
            while (true) {
                val result = runCatching { fetch(d.id) }
                val paused = synchronized(pauseRequested) { pauseRequested.remove(d.id) }
                if (paused || Downloads.get(d.id) == null) {
                    if (Downloads.get(d.id) != null) Downloads.update(d.id) { it.copy(status = DlStatus.PAUSED) }
                    break
                }
                val e = result.exceptionOrNull()
                if (e == null) {
                    Downloads.update(d.id) { it.copy(status = DlStatus.DONE, total = File(it.file).length(), bytes = File(it.file).length()) }
                    break
                }
                // Connection dropped: wait a little and continue where it stopped.
                if (++tries > 8 || e is NoSpaceException) {
                    Downloads.update(d.id) { it.copy(status = DlStatus.FAILED, error = e.message ?: e.toString()) }
                    break
                }
                kotlinx.coroutines.delay(if (tries < 3) 2_000L else 10_000L)
            }
            currentId = null
        }
    }

    private class NoSpaceException : IOException("Not enough free space on the device")

    /** Downloads the rest of the file, using a range request when part of it is already saved. */
    private suspend fun fetch(id: String) {
        val d = Downloads.get(id) ?: return
        val f = File(d.file)
        var have = if (f.exists()) f.length() else 0L
        val req = Request.Builder().url(d.channel.url).header("User-Agent", Store.streamAgent)
        if (have > 0) req.header("Range", "bytes=$have-")
        val c = Net.client.newCall(req.build())
        call = c
        c.execute().use { res ->
            if (res.code == 416) return // Already complete.
            if (!res.isSuccessful) throw IOException("The server refused the download (HTTP ${res.code})")
            val body = res.body ?: throw IOException("Empty answer from the server")
            val append = res.code == 206 && have > 0
            if (!append) have = 0
            val total = if (body.contentLength() > 0) have + body.contentLength() else -1L
            val free = Downloads.freeSpace()
            if (total > 0 && free in 0 until (total - have)) throw NoSpaceException()
            Downloads.update(id) { it.copy(total = total, bytes = have) }
            var last = 0L
            FileOutputStream(f, append).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        val now = System.currentTimeMillis()
                        if (now - last > 1_000) {
                            last = now
                            Downloads.update(id) { it.copy(bytes = have) }
                            Downloads.get(id)?.let { cur ->
                                runCatching { NotificationManagerCompat.from(this).notify(NOTE_ID, note(cur)) }
                            }
                        }
                    }
                }
            }
            if (total > 0 && have < total) throw IOException("Connection lost")
        }
    }

    private fun stopNow() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Android 15 lets background downloads run about 6 hours a day. When that time is used up the
     * service must stop at once (otherwise Android closes the app with an error): the download is
     * paused where it is and can be resumed later.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        currentId?.let { id ->
            synchronized(pauseRequested) { pauseRequested.add(id) }
            Downloads.update(id) { it.copy(status = DlStatus.PAUSED, error = "Android paused the download. Resume it later.") }
        }
        call?.cancel()
        scope.cancel()
        stopNow()
    }

    override fun onDestroy() {
        call?.cancel()
        scope.cancel()
        // Stopped by Android: mark the running one paused so it can be resumed.
        currentId?.let { id -> if (Downloads.get(id)?.status == DlStatus.RUNNING) Downloads.update(id) { it.copy(status = DlStatus.PAUSED) } }
        super.onDestroy()
    }
}
