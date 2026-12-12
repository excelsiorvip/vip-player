package com.vipplayer.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vipplayer.app.data.Net
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * In-app updates: every GitHub build publishes version.json next to the APK in
 * the "latest" release. At start-up the app compares versionCode and offers
 * the new APK, which it downloads and hands to the system installer.
 */
object Updater {
    /** Bumped by Settings > Check for updates; the dialog checks again and says when there is nothing new. */
    var manualChecks by androidx.compose.runtime.mutableIntStateOf(0)
    private const val BASE = "https://github.com/excelsiorvip/vip-player/releases/download/latest"
    private const val VERSION_URL = "$BASE/version.json"

    data class Update(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String = "",
        /** Set by the admin panel: the update cannot be skipped. */
        val force: Boolean = false,
    )

    suspend fun check(): Update? {
        // The admin panel decides when it is in use and has published an update.
        if (com.vipplayer.app.data.Panel.enabled) {
            com.vipplayer.app.data.Panel.ensureFresh()
            com.vipplayer.app.data.Panel.status?.update?.let { u ->
                return if (u.versionCode > BuildConfig.VERSION_CODE && u.apk.isNotBlank()) {
                    Update(u.versionCode, u.versionName.ifBlank { "${u.versionCode}" }, u.apk, u.notes, u.force)
                } else null
            }
        }
        return checkGitHub()
    }

    private suspend fun checkGitHub(): Update? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(VERSION_URL).header("Cache-Control", "no-cache").build()
            Net.client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val j = JSONObject(res.body?.string() ?: return@use null)
                val code = j.optInt("versionCode", 0)
                if (code <= BuildConfig.VERSION_CODE) return@use null
                // "apk" is the universal APK; download() picks the small one for this device next to it.
                Update(code, j.optString("versionName", "$code"), j.optString("apk", "$BASE/VIP-Player.apk"))
            }
        }.getOrNull()
    }

    /**
     * The CPU type this device's APK is built for: each build has a small APK per type next to the
     * universal VIP-Player.apk. Null (use the universal APK) on x86 devices and anything else.
     */
    fun deviceAbi(): String? {
        val abis = Build.SUPPORTED_ABIS.orEmpty()
        return when (abis.firstOrNull()) {
            "arm64-v8a" -> "arm64-v8a"
            "armeabi-v7a", "armeabi" -> if ("armeabi-v7a" in abis) "armeabi-v7a" else null
            else -> null
        }
    }

    /**
     * Links to try, best first: for a link to the universal VIP-Player.apk (GitHub, or the link the
     * panel published), the small APK for this device in the same place, then the link itself.
     */
    internal fun candidates(url: String, abi: String?): List<String> {
        val m = Regex("""^(.*/)VIP-Player\.apk(\?.*)?$""").find(url) ?: return listOf(url)
        if (abi == null) return listOf(url)
        return listOf("${m.groupValues[1]}VIP-Player-$abi.apk${m.groupValues[2]}", url)
    }

    /** Downloads the APK, reporting progress from 0 to 1 (or -1 when the size is unknown). */
    suspend fun download(context: Context, update: Update, progress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "VIP-Player-${update.versionCode}.apk")
            val urls = candidates(update.apkUrl, deviceAbi())
            var lastError: IOException? = null
            for ((i, url) in urls.withIndex()) {
                try {
                    fetch(url, file, progress)
                    return@withContext file
                } catch (e: IOException) {
                    // The small APK may be missing (an older build, or a link hosted elsewhere): use the next link.
                    lastError = e
                    file.delete()
                    if (i == urls.lastIndex) throw e
                }
            }
            throw lastError ?: IOException("Download failed")
        }

    private suspend fun fetch(url: String, file: File, progress: (Float) -> Unit) {
        val req = Request.Builder().url(url).build()
        Net.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Download failed (HTTP ${res.code})")
            val body = res.body ?: throw IOException("Empty download")
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 128 * 1024) {
                            lastReport = done
                            val f = if (total > 0) done.toFloat() / total else -1f
                            withContext(Dispatchers.Main) { progress(f) }
                        }
                    }
                }
            }
        }
    }

    /** Android 8+ asks once to allow installing from this app. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun install(context: Context, apk: File) {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        } else {
            apk.setReadable(true, false)
            apk.parentFile?.setExecutable(true, false)
            Uri.fromFile(apk)
        }
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
