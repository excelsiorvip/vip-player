package com.vipplayer.app.background

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.vipplayer.app.R
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.ui.continueItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.security.MessageDigest

/**
 * Deep links used by the TV home screen and voice search. They carry a hash of the
 * stream link, never the link itself, so no login ends up in the system's TV database.
 */
object DeepLink {
    const val SCHEME = "vipplayer"

    fun key(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).take(10).joinToString("") { "%02x".format(it) }

    fun open(pid: String, section: Section, ch: Channel): Uri =
        Uri.parse("$SCHEME://open?pid=${Uri.encode(pid)}&s=${section.name}&k=${key(ch.url)}")

    val home: Uri = Uri.parse("$SCHEME://home")
}

/**
 * Android TV home screen: a "VIP Player" row with your favourites, and your
 * unfinished movies in the system's "Continue watching" (Play Next) row.
 * Android TV 8+ only; Fire TV and phones are skipped.
 */
object TvHome {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val PREFS = "tv_home"

    fun supported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            !ctx.packageManager.hasSystemFeature("amazon.hardware.fire_tv")

    fun sync(ctx: Context) {
        if (!supported(ctx)) return
        val app = ctx.applicationContext
        scope.launch { runCatching { syncNow(app) } }
    }

    @SuppressLint("RestrictedApi")
    private suspend fun syncNow(ctx: Context) {
        val p = Store.playlist(Store.lastPlaylistId) ?: Store.playlists().firstOrNull() ?: return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val helper = PreviewChannelHelper(ctx)

        // ---- Our own row: favourites (live first, then movies and series).
        var channelId = prefs.getLong("channel", -1L)
        if (channelId < 0 || runCatching { helper.getPreviewChannel(channelId) }.getOrNull() == null) {
            val logo = BitmapFactory.decodeResource(ctx.resources, R.mipmap.ic_launcher)
            val ch = PreviewChannel.Builder()
                .setDisplayName("VIP Player")
                .setAppLinkIntentUri(DeepLink.home)
                .setLogo(logo)
                .build()
            channelId = helper.publishDefaultChannel(ch)
            prefs.edit().putLong("channel", channelId).apply()
        }
        prefs.getStringSet("programs", emptySet())?.forEach { id -> id.toLongOrNull()?.let { runCatching { helper.deletePreviewProgram(it) } } }
        val favs = Store.favorites(p.id)
        val published = HashSet<String>()
        if (favs.isNotEmpty()) {
            for (s in Section.entries) {
                if (!Store.hasCache(p.id, s)) continue
                val d = runCatching { Store.load(p, s) }.getOrNull() ?: continue
                val seen = HashSet<String>()
                // Parental control: nothing from locked categories on the TV home screen.
                val locked = if (Store.hasPin) Store.lockedCategories(p.id, s) else emptySet()
                for (c in d.channels) {
                    if (published.size >= 30) break
                    if (c.url !in favs || c.group in locked || !seen.add(c.url)) continue
                    val b = PreviewProgram.Builder()
                        .setChannelId(channelId)
                        .setType(
                            when (s) {
                                Section.LIVE -> TvContractCompat.PreviewPrograms.TYPE_CHANNEL
                                Section.MOVIES -> TvContractCompat.PreviewPrograms.TYPE_MOVIE
                                Section.SERIES -> TvContractCompat.PreviewPrograms.TYPE_TV_SERIES
                            },
                        )
                        .setTitle(c.name)
                        .setIntentUri(DeepLink.open(p.id, s, c))
                        .setInternalProviderId(DeepLink.key(c.url))
                    if (c.logo.startsWith("http")) {
                        b.setPosterArtUri(Uri.parse(c.logo))
                        b.setPosterArtAspectRatio(
                            if (s == Section.LIVE) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3,
                        )
                    }
                    published.add(helper.publishPreviewProgram(b.build()).toString())
                }
            }
        }
        prefs.edit().putStringSet("programs", published).apply()

        // ---- System "Play Next" row: unfinished movies.
        prefs.getStringSet("watchnext", emptySet())?.forEach { id ->
            id.toLongOrNull()?.let { runCatching { ctx.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null) } }
        }
        val next = HashSet<String>()
        for (item in continueItems(p, 10)) {
            if (item.section != Section.MOVIES) continue
            val prog = Store.progress(p.id, item.channel.url) ?: continue
            if (!prog.inProgress) continue
            val b = WatchNextProgram.Builder()
                .setType(TvContractCompat.WatchNextPrograms.TYPE_MOVIE)
                .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                .setLastEngagementTimeUtcMillis(prog.updatedAt)
                .setLastPlaybackPositionMillis(prog.position.toInt())
                .setDurationMillis(prog.duration.toInt())
                .setTitle(item.channel.name)
                .setIntentUri(DeepLink.open(p.id, Section.MOVIES, item.channel))
                .setInternalProviderId(DeepLink.key(item.channel.url))
            if (item.channel.logo.startsWith("http")) {
                b.setPosterArtUri(Uri.parse(item.channel.logo))
                b.setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_2_3)
            }
            runCatching {
                ctx.contentResolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues())
            }.getOrNull()?.let { next.add(android.content.ContentUris.parseId(it).toString()) }
        }
        prefs.edit().putStringSet("watchnext", next).apply()
    }
}
