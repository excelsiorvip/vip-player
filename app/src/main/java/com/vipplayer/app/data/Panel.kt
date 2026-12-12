package com.vipplayer.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vipplayer.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The reseller's admin panel (panel/ in the repo). At start-up and every 30 minutes the
 * app checks in with its MAC; the panel answers with the device's status and expiry, the
 * playlists assigned to it, offers, messages and the app update to offer.
 *
 * Without a panel address (none built in and none set in Settings) all of this is off and
 * the app works on its own as before.
 */
object Panel {
    data class Offer(val id: Long, val title: String, val body: String, val image: String, val link: String)
    data class Message(val id: Long, val title: String, val body: String)
    data class Update(val versionCode: Int, val versionName: String, val apk: String, val notes: String, val force: Boolean)

    data class Status(
        /** active | trial | expired | blocked | inactive */
        val state: String,
        val locked: Boolean,
        val expires: Long?,
        val name: String,
        /** 6-digit activation code the customer gives to the reseller. */
        val code: String,
        val support: String,
        /** Reseller's WhatsApp number (digits with country code), or empty. */
        val whatsapp: String,
        val offers: List<Offer>,
        val messages: List<Message>,
        val update: Update?,
        val checkedAt: Long,
        /** The time that ran out was a free trial. */
        val wasTrial: Boolean = false,
    ) {
        /** Locked by the panel, or the cached expiry has passed while offline. */
        val isLocked: Boolean get() = locked || (expires != null && expires < System.currentTimeMillis())
        val lockState: String get() = if (!locked && isLocked) "expired" else state
        /** A free trial that has ended: the TV asks the customer to get a subscription. */
        val trialOver: Boolean get() = lockState == "expired" && (state == "trial" || wasTrial)
    }

    private const val PLAYLIST_PREFIX = "panel_"
    private lateinit var prefs: SharedPreferences
    private val mutex = Mutex()

    /** The last answer from the panel (cached across restarts), or null. */
    var status by mutableStateOf<Status?>(null)
        private set

    /** Bumped whenever the panel changes the playlists, so lists reload. */
    var revision by mutableIntStateOf(0)
        private set

    /** Set when the last check-in failed and there is no cached answer. */
    var lastError by mutableStateOf<String?>(null)
        private set

    lateinit var mac: String
        private set
    private lateinit var secret: String

    fun init(context: Context) {
        prefs = context.getSharedPreferences("vip_panel", Context.MODE_PRIVATE)
        val savedMac = prefs.getString("mac", null)
        val savedSecret = prefs.getString("secret", null)
        if (savedMac != null && savedSecret != null) {
            mac = savedMac
            secret = savedSecret
        } else {
            newIdentity(androidId(context))
        }
        status = prefs.getString("last", null)?.let { runCatching { parse(JSONObject(it)) }.getOrNull() }
    }

    /**
     * The MAC and secret come from the Android ID, so reinstalling the app keeps the same MAC
     * (and the playlists assigned to it). Only a factory reset changes it.
     */
    @SuppressLint("HardwareIds")
    private fun androidId(context: Context): String? =
        runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull()
            ?.takeIf { it.length >= 8 && it != "9774d56d682e549c" }

    private fun newIdentity(seed: String?) {
        val base = seed ?: ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val m = sha256("vip-mac:$base")
        // Locally administered, unicast: a valid-looking MAC that never matches real hardware.
        m[0] = ((m[0].toInt() and 0xFC) or 0x02).toByte()
        mac = m.take(6).joinToString(":") { "%02X".format(it) }
        secret = sha256("vip-secret:$base").joinToString("") { "%02x".format(it) }
        prefs.edit().putString("mac", mac).putString("secret", secret).apply()
    }

    private fun sha256(s: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())

    /** The panel's address: the one set in Settings, otherwise the one built into the app. */
    val url: String
        get() = (prefs.getString("url", null) ?: BuildConfig.PANEL_URL).trim().trimEnd('/')

    val enabled: Boolean get() = url.isNotEmpty()

    fun setUrl(value: String?) {
        val v = value?.trim()?.trimEnd('/')
        prefs.edit().apply { if (v == null) remove("url") else putString("url", v) }.apply()
        if (!enabled) clear()
    }

    /** Forgets the panel's answer and removes the playlists it assigned. */
    private fun clear() {
        prefs.edit().remove("last").apply()
        status = null
        if (applyPlaylists(JSONArray())) revision++
    }

    /** Checks in now. Returns false when the panel could not be reached. */
    suspend fun sync(): Boolean = mutex.withLock {
        if (!enabled) return@withLock false
        withContext(Dispatchers.IO) {
            try {
                val j = hello()
                val s = parse(j)
                prefs.edit().putString("last", j.toString()).apply()
                // A locked device gets no playlists from the panel. Keep the ones on the TV (the activation
                // screen covers them) so favorites and history are still there after a renewal.
                val changed = if (s.locked) false else applyPlaylists(j.optJSONArray("playlists") ?: JSONArray())
                withContext(Dispatchers.Main) {
                    status = s
                    lastError = null
                    if (changed) revision++
                }
                true
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { lastError = e.message ?: "Could not reach the server" }
                false
            }
        }
    }

    /** Checks in unless the last answer is recent. */
    suspend fun ensureFresh(maxAgeMs: Long = 60_000) {
        val s = status
        if (s == null || System.currentTimeMillis() - s.checkedAt > maxAgeMs) sync()
    }

    private fun hello(retry: Boolean = true): JSONObject {
        val body = JSONObject()
            .put("mac", mac)
            .put("secret", secret)
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("version", BuildConfig.VERSION_NAME)
            .put("versionCode", BuildConfig.VERSION_CODE)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("$url/api/v1/hello").post(body).header("Cache-Control", "no-cache").build()
        Net.client.newCall(req).execute().use { res ->
            if (res.code == 409 && retry) {
                // Another device already uses this MAC (for example, restored from a backup).
                newIdentity(null)
                return hello(retry = false)
            }
            if (!res.isSuccessful) throw java.io.IOException("Server error (HTTP ${res.code})")
            return JSONObject(res.body?.string() ?: throw java.io.IOException("Empty answer"))
        }
    }

    /** Sends problem reports (crashes, failed list loads) to the panel. True when they were accepted. */
    internal fun sendReports(reports: JSONArray): Boolean {
        if (!enabled || reports.length() == 0) return false
        val body = JSONObject().put("mac", mac).put("secret", secret).put("reports", reports)
            .toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("$url/api/v1/report").post(body).build()
        return runCatching { Net.client.newCall(req).execute().use { it.isSuccessful } }.getOrDefault(false)
    }

    private fun parse(j: JSONObject): Status {
        fun <T> list(name: String, f: (JSONObject) -> T): List<T> {
            val a = j.optJSONArray(name) ?: return emptyList()
            return (0 until a.length()).mapNotNull { runCatching { f(a.getJSONObject(it)) }.getOrNull() }
        }
        val u = j.optJSONObject("update")
        return Status(
            state = j.optString("state", "active"),
            locked = j.optBoolean("locked"),
            expires = if (j.isNull("expires")) null else j.optLong("expires").takeIf { it > 0 },
            name = j.optString("name"),
            code = j.optString("code"),
            support = j.optString("support"),
            whatsapp = j.optString("whatsapp").filter { it.isDigit() },
            offers = list("offers") { Offer(it.optLong("id"), it.optString("title"), it.optString("body"), it.optString("image"), it.optString("link")) },
            messages = list("messages") { Message(it.optLong("id"), it.optString("title"), it.optString("body")) },
            update = u?.let {
                Update(it.optInt("versionCode"), it.optString("versionName"), it.optString("apk"), it.optString("notes"), it.optBoolean("force"))
            },
            checkedAt = System.currentTimeMillis(),
            wasTrial = j.optBoolean("trial"),
        )
    }

    /** Makes the app's panel playlists match the panel. Returns true if anything changed. */
    private fun applyPlaylists(a: JSONArray): Boolean {
        val existing = Store.playlists().filter { it.id.startsWith(PLAYLIST_PREFIX) }.associateBy { it.id }
        val wanted = (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Playlist(
                id = PLAYLIST_PREFIX + o.optLong("id"),
                name = o.optString("name", "VIP"),
                type = if (o.optString("type") == "M3U") PlaylistType.M3U else PlaylistType.XTREAM,
                url = o.optString("url"),
                server = o.optString("server"),
                username = o.optString("username"),
                password = o.optString("password"),
            ).asXtreamIfPossible()
        }
        val ids = wanted.map { it.id }.toSet()
        // Playlists the panel took away; a new one of the same kind takes over their favorites and history.
        val leaving = existing.values.filter { it.id !in ids }.toMutableList()
        var changed = false
        for (p in wanted) {
            val old = existing[p.id]
            val sameLogin = old != null && old.type == p.type && old.url == p.url && old.server == p.server &&
                old.username == p.username && old.password == p.password
            if (sameLogin && old!!.name == p.name) continue
            if (old == null) {
                Store.upsert(p)
                val prev = leaving.firstOrNull { it.type == p.type && sameHost(it, p) } ?: leaving.firstOrNull { it.type == p.type }
                if (prev != null) {
                    Store.carryOver(prev.id, p.id, linkMapper(prev, p))
                    leaving.remove(prev)
                }
            } else if (!sameLogin) {
                // A new login means new lists, but the customer keeps favorites and history.
                Store.dropLists(old.id)
                Store.carryOver(old.id, old.id, linkMapper(old, p))
                Store.upsert(p)
            } else {
                Store.upsert(p.copy(updatedAt = old.updatedAt, channelCount = old.channelCount))
            }
            changed = true
        }
        for (id in existing.keys - ids) {
            Store.delete(id)
            changed = true
        }
        return changed
    }

    private fun host(s: String) = runCatching { java.net.URI(s.trim()).host?.lowercase() }.getOrNull() ?: s.trim().lowercase()

    private fun sameHost(a: Playlist, b: Playlist) =
        if (a.type == PlaylistType.XTREAM) host(a.server) == host(b.server) else host(a.url) == host(b.url)

    /** Rewrites a saved stream link from the old login to the new one (Xtream links hold the username and password). */
    private fun linkMapper(old: Playlist, new: Playlist): (String) -> String {
        if (old.type != PlaylistType.XTREAM || new.type != PlaylistType.XTREAM) return { it }
        val oldBase = old.server.trimEnd('/')
        val newBase = new.server.trimEnd('/')
        val oldLogin = "/${old.username}/${old.password}/"
        val newLogin = "/${new.username}/${new.password}/"
        return { link ->
            var l = link
            if (oldBase.isNotEmpty() && l.startsWith(oldBase)) l = newBase + l.removePrefix(oldBase)
            if (old.username.isNotEmpty()) l = l.replace(oldLogin, newLogin)
            l
        }
    }

    /** The code as "824 619". */
    fun prettyCode(code: String) = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code

    /**
     * What the QR code on the TV holds: a WhatsApp chat with the reseller and a ready message,
     * or just the message when no WhatsApp number is set.
     */
    fun contactLink(s: Status, renew: Boolean): String {
        val text = (if (s.trialOver) "Hi, my VIP Player free trial ended. I want a subscription." else if (renew) "Hi, I want to renew VIP Player." else "Hi, please activate VIP Player.") +
            " Code: ${prettyCode(s.code)} · MAC: $mac"
        return if (s.whatsapp.isNotEmpty()) {
            "https://wa.me/${s.whatsapp}?text=" + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        } else {
            text
        }
    }

    // Reminder before the subscription ends: once a day during the last 3 days.
    fun reminderDue(): Boolean {
        val s = status ?: return false
        val exp = s.expires ?: return false
        if (s.isLocked) return false
        val left = exp - System.currentTimeMillis()
        if (left <= 0 || left > 3 * 86_400_000L) return false
        val today = System.currentTimeMillis() / 86_400_000L
        return prefs.getLong("reminded_day", -1) != today
    }

    fun markReminded() {
        prefs.edit().putLong("reminded_day", System.currentTimeMillis() / 86_400_000L).apply()
    }

    /**
     * The panel has locked this device (waiting for activation, expired or blocked): nothing plays,
     * however playback is asked for (TV home screen rows, voice search, a reminder, the last channel).
     */
    val blocksPlayback: Boolean get() = enabled && status?.isLocked == true

    fun isPanelPlaylist(p: Playlist) = p.id.startsWith(PLAYLIST_PREFIX)

    // Messages pop up once each.
    fun unseenMessages(): List<Message> {
        val seen = prefs.getStringSet("seen", emptySet()) ?: emptySet()
        return status?.messages.orEmpty().filter { it.id.toString() !in seen }
    }

    fun markSeen(m: Message) {
        val seen = HashSet(prefs.getStringSet("seen", emptySet()) ?: emptySet())
        seen.add(m.id.toString())
        prefs.edit().putStringSet("seen", seen).apply()
    }
}
