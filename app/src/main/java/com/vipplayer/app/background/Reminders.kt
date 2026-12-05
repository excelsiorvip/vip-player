package com.vipplayer.app.background

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.R
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.EpgEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Reminder(
    val id: String,
    val playlistId: String,
    val channel: Channel,
    val title: String,
    val start: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("pid", playlistId).put("title", title).put("start", start)
        .put("cName", channel.name).put("cUrl", channel.url).put("cLogo", channel.logo).put("cGroup", channel.group)

    companion object {
        fun fromJson(j: JSONObject) = Reminder(
            j.getString("id"), j.optString("pid"),
            Channel(j.optString("cName"), j.optString("cUrl"), j.optString("cLogo"), j.optString("cGroup")),
            j.optString("title"), j.optLong("start"),
        )

        fun idOf(channelUrl: String, start: Long) = "${channelUrl.hashCode()}_$start"
    }
}

/** Programme reminders: a notification one minute before the programme starts. */
object Reminders {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val _list = MutableStateFlow<List<Reminder>>(emptyList())
    val list: StateFlow<List<Reminder>> = _list

    fun init(ctx: Context) {
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        _list.value = read().filter { it.start > System.currentTimeMillis() - 60 * 60_000 }
    }

    private fun read(): List<Reminder> = runCatching {
        val a = JSONArray(prefs.getString("list", "[]"))
        (0 until a.length()).map { Reminder.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun write(l: List<Reminder>) {
        val a = JSONArray()
        l.forEach { a.put(it.toJson()) }
        prefs.edit().putString("list", a.toString()).apply()
        _list.value = l
    }

    fun has(channelUrl: String, start: Long) = _list.value.any { it.id == Reminder.idOf(channelUrl, start) }

    fun add(playlistId: String, channel: Channel, e: EpgEntry) {
        val r = Reminder(Reminder.idOf(channel.url, e.start), playlistId, channel, e.title, e.start)
        write(_list.value.filter { it.id != r.id } + r)
        schedule(r)
    }

    fun remove(id: String) {
        Alarms.cancel(app, pending(id))
        write(_list.value.filter { it.id != id })
    }

    private fun pending(id: String): PendingIntent = Alarms.broadcast(app, ReminderReceiver::class.java, "vip.REMIND", id)

    private fun schedule(r: Reminder) {
        Alarms.set(app, (r.start - 60_000).coerceAtLeast(System.currentTimeMillis() + 1_000), pending(r.id))
    }

    fun rescheduleAll() {
        val now = System.currentTimeMillis()
        _list.value.filter { it.start > now }.forEach { schedule(it) }
    }

    fun get(id: String): Reminder? = _list.value.firstOrNull { it.id == id }
}

class ReminderReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val r = Reminders.get(intent.getStringExtra("id") ?: return) ?: return
        val open = PlayerActivity.intentFor(context, r.playlistId, r.channel)
        val pi = PendingIntent.getActivity(
            context, r.id.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        Alarms.channels(context)
        val text = "${r.title} starts on ${r.channel.name}"
        if (Alarms.canNotify(context)) {
            val n = NotificationCompat.Builder(context, Alarms.CH_REMINDERS)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Starting soon")
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .addAction(0, "Watch", pi)
                .build()
            NotificationManagerCompat.from(context).notify(r.id.hashCode(), n)
        }
        // TVs often hide notifications: also tell the viewer if the app is open.
        Toast.makeText(context, com.vipplayer.app.ui.Lang.t("Reminder: $text"), Toast.LENGTH_LONG).show()
        Reminders.remove(r.id)
    }
}

/** Alarms are cleared when the device restarts: set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.rescheduleAll()
        Recordings.afterBoot()
        if (com.vipplayer.app.data.Store.startOnBoot) {
            // Android 10+ only allows this when "Display over other apps" is on for VIP Player.
            runCatching {
                context.startActivity(
                    Intent(context, com.vipplayer.app.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
