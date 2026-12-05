package com.vipplayer.app.data

import android.content.Context
import android.os.Build
import com.vipplayer.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.ConcurrentHashMap

/**
 * Problem reports for the admin panel's "Problems" page: app crashes, and playlists whose
 * server would not give the list. Reports wait in a small file on the device and are sent
 * with the next check-in. Logins and passwords are never included.
 */
object Reports {
    private const val MAX_WAITING = 40
    private lateinit var file: File
    private val lastSent = ConcurrentHashMap<String, Long>()

    fun init(context: Context) {
        file = File(context.filesDir, "reports.json")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { add(crash(e)) }
            previous?.uncaughtException(thread, e)
        }
    }

    private fun crash(e: Throwable): JSONObject {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        // Where in the app it happened: the first frame of our own code.
        val frame = (generateSequence(e) { it.cause }.flatMap { it.stackTrace.asSequence() })
            .firstOrNull { it.className.startsWith("com.vipplayer") }
        val where = frame?.let { " at ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: ""
        return base("crash")
            .put("message", "${e.javaClass.simpleName}$where".take(300))
            .put("detail", sw.toString().take(4000))
    }

    /** A list download failed. The same server and error is reported at most once an hour. */
    fun loadFailed(p: Playlist, section: Section, e: Throwable) {
        if (!Panel.enabled) return
        val host = runCatching {
            java.net.URI(if (p.type == PlaylistType.XTREAM) XtreamClient.normalize(p.server) else p.url.trim()).host
        }.getOrNull().orEmpty().lowercase()
        var msg = (e.message ?: e.javaClass.simpleName)
        for (secret in listOf(p.password, p.username)) if (secret.length >= 3) msg = msg.replace(secret, "***")
        msg = "${section.label}: ${e.javaClass.simpleName}: $msg".take(400)
        val key = "$host|$msg"
        val now = System.currentTimeMillis()
        if ((lastSent[key] ?: 0L) > now - 3_600_000L) return
        lastSent[key] = now
        runCatching { add(base("load_failed").put("host", host).put("message", msg)) }
    }

    private fun base(kind: String) = JSONObject()
        .put("kind", kind)
        .put("at", System.currentTimeMillis())
        .put("version", BuildConfig.VERSION_NAME)
        .put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())

    @Synchronized
    private fun read(): JSONArray = runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray())

    @Synchronized
    private fun add(r: JSONObject) {
        val a = read()
        a.put(r)
        val start = (a.length() - MAX_WAITING).coerceAtLeast(0)
        val kept = JSONArray()
        for (i in start until a.length()) kept.put(a.get(i))
        file.writeText(kept.toString())
    }

    /** Sends what is waiting (called with the panel check-in, off the main thread). */
    fun flush() {
        if (!::file.isInitialized || !Panel.enabled) return
        val waiting = synchronized(this) { if (file.exists()) read() else JSONArray() }
        if (waiting.length() == 0) return
        var i = 0
        while (i < waiting.length()) {
            val batch = JSONArray()
            for (j in i until minOf(i + 20, waiting.length())) batch.put(waiting.get(j))
            if (!Panel.sendReports(batch)) return
            i += 20
        }
        synchronized(this) {
            // Keep anything that arrived while sending.
            val now = read()
            val rest = JSONArray()
            for (j in waiting.length() until now.length()) rest.put(now.get(j))
            if (rest.length() == 0) file.delete() else file.writeText(rest.toString())
        }
    }
}
