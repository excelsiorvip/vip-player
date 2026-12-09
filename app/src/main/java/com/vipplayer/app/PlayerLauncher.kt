package com.vipplayer.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.vipplayer.app.data.Store

/** Starts playback of [PlayerQueue] in VIP Player, or in the external player chosen in Settings. */
object PlayerLauncher {
    val choices = listOf(
        "" to "VIP Player (built in)",
        "ask" to "Ask every time",
        "org.videolan.vlc" to "VLC",
        "com.mxtech.videoplayer.ad" to "MX Player",
        "com.mxtech.videoplayer.pro" to "MX Player Pro",
    )

    val usesExternal: Boolean get() = Store.externalPlayer.isNotEmpty()

    /** Settings > Player engine is VLC: the live preview's player is not handed over. */
    val usesVlc: Boolean get() = Store.engine == "vlc"

    /** Settings > Player engine. */
    val engines = listOf(
        "auto" to "Automatic (ExoPlayer, VLC when a stream fails)",
        "exo" to "ExoPlayer only",
        "vlc" to "VLC",
    )

    fun start(ctx: Context) {
        val ext = Store.externalPlayer
        val ch = PlayerQueue.channels.getOrNull(PlayerQueue.index)
        if (ext.isEmpty() || ch == null || ch.url.startsWith("file:")) {
            internal(ctx)
            return
        }
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(ch.url), "video/*")
            .putExtra("title", ch.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (ext == "ask") ctx.startActivity(Intent.createChooser(i, "Play with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else ctx.startActivity(i.setPackage(ext))
            if (!PlayerQueue.catchup) Store.addRecent(PlayerQueue.playlistId, ch.url)
        } catch (e: ActivityNotFoundException) {
            val name = choices.firstOrNull { it.first == ext }?.second ?: ext
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("$name is not installed. Playing in VIP Player."), Toast.LENGTH_LONG).show()
            internal(ctx)
        }
    }

    private fun internal(ctx: Context) {
        val ch = PlayerQueue.channels.getOrNull(PlayerQueue.index)
        if (usesVlc && ch != null && !ch.url.startsWith("file:")) {
            VlcPlayerActivity.start(ctx)
            return
        }
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java))
    }
}
