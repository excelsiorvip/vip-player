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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

/** One place that builds players, so the full screen player, the preview and multi-screen behave the same. */
@OptIn(UnstableApi::class)
object PlayerFactory {
    /**
     * [small]: a preview or multi-screen tile. It starts faster, uses less
     * memory, and is capped to the size it is shown at.
     */
    fun create(ctx: Context, small: Boolean = false): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Store.streamAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val loadControl = DefaultLoadControl.Builder()
            .apply {
                if (small) {
                    setBufferDurationsMs(4_000, 15_000, 1_000, 2_000)
                } else {
                    // min buffer, max buffer, needed to start, needed after a stall
                    when (Store.bufferSize) {
                        "small" -> setBufferDurationsMs(8_000, 25_000, 1_000, 2_000)
                        "large" -> setBufferDurationsMs(30_000, 90_000, 2_500, 5_000)
                        "xl" -> setBufferDurationsMs(60_000, 180_000, 4_000, 8_000)
                        else -> setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
                    }
                }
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
        val renderers = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(if (Store.decoder == "software") softwareFirst else MediaCodecSelector.DEFAULT)
        return ExoPlayer.Builder(ctx, renderers)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http)))
            .setLoadControl(loadControl)
            .build()
    }

    /** The device's software decoders first, hardware after: fixes some streams that glitch on weak chips. */
    private val softwareFirst = MediaCodecSelector { mime, secure, tunneling ->
        val all = MediaCodecUtil.getDecoderInfos(mime, secure, tunneling)
        all.filter { it.softwareOnly } + all.filter { !it.softwareOnly }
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

/**
 * The live preview's player, shared with the full screen player so that going
 * full screen (and back) keeps the same stream playing with no reload.
 */
@OptIn(UnstableApi::class)
object LivePlayer {
    var player: ExoPlayer? = null
        private set
    var url: String? = null
    var hls = false
    var channel: com.vipplayer.app.data.Channel? = null

    /** True while the full screen player is using it. */
    var inFullscreen = false

    /** The full screen player is in picture-in-picture with it. */
    var inPip = false

    fun obtain(ctx: Context): ExoPlayer =
        player ?: PlayerFactory.create(ctx.applicationContext, small = true).also { player = it }

    /** The shared player, if it is already playing [url] for the preview. */
    fun borrow(url: String): ExoPlayer? {
        val p = player ?: return null
        if (!inFullscreen || this.url != url) return null
        if (p.playbackState == androidx.media3.common.Player.STATE_IDLE || p.playbackState == androidx.media3.common.Player.STATE_ENDED) return null
        return p
    }

    /** Full screen: best quality. Preview: capped at 720p. */
    fun setFullQuality(full: Boolean) {
        val p = player ?: return
        val b = p.trackSelectionParameters.buildUpon()
        if (full) {
            b.clearVideoSizeConstraints().setForceHighestSupportedBitrate(true)
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, Store.subtitleLanguage.isEmpty())
        } else {
            b.setMaxVideoSize(1280, 720).setForceHighestSupportedBitrate(false)
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        p.trackSelectionParameters = b.build()
    }

    fun release() {
        player?.release()
        player = null
        url = null
        channel = null
        inFullscreen = false
    }
}
