package com.vipplayer.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.USER_AGENT

/** One place that builds players, so the full screen player, the preview and multi-screen behave the same. */
@OptIn(UnstableApi::class)
object PlayerFactory {
    /**
     * [small]: a preview or multi-screen tile. It starts faster, uses less
     * memory, and is capped to the size it is shown at.
     */
    fun create(ctx: Context, small: Boolean = false): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val loadControl = DefaultLoadControl.Builder()
            .apply {
                if (small) setBufferDurationsMs(4_000, 15_000, 1_000, 2_000) else setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
            }
            .build()
        val trackSelector = DefaultTrackSelector(ctx).apply {
            val b = buildUponParameters()
            if (small) {
                // A small tile does not need 4K; this saves bandwidth when 4 play at once.
                b.setMaxVideoSize(1280, 720)
            } else {
                // Always the best quality the stream and device support.
                b.setForceHighestSupportedBitrate(true)
                    .clearVideoSizeConstraints()
                    .setExceedRendererCapabilitiesIfNecessary(true)
            }
            Store.audioLanguage.takeIf { it.isNotEmpty() }?.let { b.setPreferredAudioLanguage(it) }
            when (val sub = Store.subtitleLanguage) {
                "" -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                "auto" -> b.setSelectUndeterminedTextLanguage(true)
                else -> b.setPreferredTextLanguage(sub).setSelectUndeterminedTextLanguage(true)
            }
            if (small) b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            setParameters(b)
        }
        return ExoPlayer.Builder(ctx)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http)))
            .setLoadControl(loadControl)
            .build()
    }

    fun item(url: String, forceHls: Boolean = false): MediaItem.Builder {
        val b = MediaItem.Builder().setUri(url)
        if (forceHls || url.contains(".m3u8")) {
            b.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (url.contains(".mpd")) {
            b.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        return b
    }
}
