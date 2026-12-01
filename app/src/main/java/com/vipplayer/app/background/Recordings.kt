package com.vipplayer.app.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Environment
import androidx.core.content.ContextCompat
import com.vipplayer.app.data.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RecStatus { SCHEDULED, RECORDING, DONE, FAILED, STOPPED }

data class Recording(
    val id: String,
    val playlistId: String,
    val channel: Channel,
    val title: String,
    val start: Long,
    val end: Long,
    val file: String,
    val status: RecStatus,
    val error: String = "",
    val bytes: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("pid", playlistId).put("title", title).put("start", start).put("end", end)
        .put("file", file).put("status", status.name).put("error", error).put("bytes", bytes)
        .put("cName", channel.name).put("cUrl", channel.url).put("cLogo", channel.logo).put("cGroup", channel.group)

    companion object {
        fun fromJson(j: JSONObject) = Recording(
            j.getString("id"), j.optString("pid"),
            Channel(j.optString("cName"), j.optString("cUrl"), j.optString("cLogo"), j.optString("cGroup")),
            j.optString("title"), j.optLong("start"), j.optLong("end"), j.optString("file"),
            runCatching { RecStatus.valueOf(j.optString("status")) }.getOrDefault(RecStatus.FAILED),
            j.optString("error"), j.optLong("bytes"),
        )
    }
}

/**
 * Recordings of live channels, saved in the app's own storage on the device
 * (Android/data/<app>/files/Movies). Scheduled ones start from an alarm.
 */
object Recordings {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val _list = MutableStateFlow<List<Recording>>(emptyList())
    val list: StateFlow<List<Recording>> = _list

    /** Start one minute early and stop two minutes late, because guide times are approximate. */
    const val PRE_ROLL = 60_000L
    const val POST_ROLL = 120_000L

    fun init(ctx: Context) {
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("recordings", Context.MODE_PRIVATE)
        _list.value = runCatching {
            val a = JSONArray(prefs.getString("list", "[]"))
            (0 until a.length()).map { Recording.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun dir(): File {
        val base = app.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(app.filesDir, "recordings")
        return File(base, "VIP Recordings").apply { mkdirs() }
    }

    @Synchronized
    private fun write(l: List<Recording>) {
        val a = JSONArray()
        l.forEach { a.put(it.toJson()) }
        prefs.edit().putString("list", a.toString()).apply()
        _list.value = l
    }

    fun get(id: String): Recording? = _list.value.firstOrNull { it.id == id }

    @Synchronized
    fun update(id: String, change: (Recording) -> Recording) {
        write(_list.value.map { if (it.id == id) change(it) else it })
    }

    fun find(channelUrl: String, start: Long): Recording? =
        _list.value.firstOrNull { it.channel.url == channelUrl && it.start == start && it.status in setOf(RecStatus.SCHEDULED, RecStatus.RECORDING) }

    private fun fileName(channel: Channel, title: String, start: Long): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(start))
        val safe = "${channel.name} - $title".replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80)
        return "$safe $stamp.ts"
    }

    /**
     * Records [channel] from [start] to [end] (epoch ms). Starts now if
     * [start] has passed, otherwise sets an alarm.
     */
    fun add(playlistId: String, channel: Channel, title: String, start: Long, end: Long): Recording {
        val now = System.currentTimeMillis()
        val id = "${channel.url.hashCode()}_${start}_$now"
        val r = Recording(
            id, playlistId, channel, title, start, end,
            File(dir(), fileName(channel, title, maxOf(start, now))).path,
            RecStatus.SCHEDULED,
        )
        write(_list.value + r)
        if (start - PRE_ROLL <= now) startNow(r.id) else Alarms.set(app, start - PRE_ROLL, pending(r.id))
        return r
    }

    private fun pending(id: String) = Alarms.broadcast(app, RecordingReceiver::class.java, "vip.RECORD", id)

    fun startNow(id: String) {
        val i = Intent(app, RecordingService::class.java).setAction(RecordingService.ACTION_START).putExtra("id", id)
        try {
            ContextCompat.startForegroundService(app, i)
        } catch (e: Exception) {
            // Android 12+ blocks this from the background without the "Alarms & reminders" permission.
            update(id) { it.copy(status = RecStatus.FAILED, error = "Android did not allow the recording to start. Allow \"Alarms & reminders\" for VIP Player.") }
        }
    }

    fun stop(id: String) {
        val r = get(id) ?: return
        if (r.status == RecStatus.SCHEDULED) {
            Alarms.cancel(app, pending(id))
            update(id) { it.copy(status = RecStatus.STOPPED, error = "Cancelled") }
        } else if (r.status == RecStatus.RECORDING) {
            app.startService(Intent(app, RecordingService::class.java).setAction(RecordingService.ACTION_STOP).putExtra("id", id))
        }
    }

    fun delete(id: String) {
        stop(id)
        get(id)?.let { File(it.file).delete() }
        write(_list.value.filter { it.id != id })
    }

    fun afterBoot() {
        val now = System.currentTimeMillis()
        for (r in _list.value) {
            when {
                r.status == RecStatus.RECORDING -> update(r.id) { it.copy(status = RecStatus.FAILED, error = "Interrupted by a restart") }
                r.status == RecStatus.SCHEDULED && r.end > now ->
                    if (r.start - PRE_ROLL <= now) startNow(r.id) else Alarms.set(app, r.start - PRE_ROLL, pending(r.id))
                r.status == RecStatus.SCHEDULED -> update(r.id) { it.copy(status = RecStatus.FAILED, error = "The device was off") }
                else -> Unit
            }
        }
    }
}

class RecordingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Recordings.startNow(intent.getStringExtra("id") ?: return)
    }
}
