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

    /**
     * Android 15 lets this kind of background work run about 6 hours a day. When that time is
     * used up the service must stop at once (otherwise Android closes the app with an error):
     * the recordings stop and what was saved is kept.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        jobs.values.forEach { it.cancel() }
        calls.values.forEach { it.cancel() }
        stopSelfSoon()
    }

    override fun onDestroy() {
        scope.cancel()
        calls.values.forEach { it.cancel() }
        super.onDestroy()
    }

    private suspend fun record(id: String, url: String, until: Long, out: OutputStream) =
        StreamCopier { calls[id] = it }.copy(url, until, out)
}
