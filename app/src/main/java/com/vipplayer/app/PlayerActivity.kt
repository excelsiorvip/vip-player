package com.vipplayer.app

import androidx.media3.common.MediaMetadata
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.cast.CastPlayer
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.vipplayer.app.background.GrowingFileDataSource
import com.vipplayer.app.background.Timeshift
import android.app.AlertDialog
import android.graphics.Color as AndroidColor
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.Rational
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.annotation.RequiresApi
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import com.vipplayer.app.ui.AutoFocus
import com.vipplayer.app.ui.FocusBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import androidx.lifecycle.lifecycleScope
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.EpgEntry
import com.vipplayer.app.data.nowAndNext
import kotlinx.coroutines.launch
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.USER_AGENT
import com.vipplayer.app.ui.Logo
import com.vipplayer.app.ui.VipColors
import com.vipplayer.app.ui.VipTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** What to play; set right before starting [PlayerActivity]. */
object PlayerQueue {
    var playlistId = ""
    var channels: List<Channel> = emptyList()
    var index = 0
    var live = true

    /** Play the next item when one ends (episodes). */
    var autoNext = false

    /** Ignore the saved position for the first item ("Play from start"). */
    var fromStart = false

    /** A catch-up programme: seekable, not saved in history. */
    var catchup = false

    fun set(
        playlistId: String,
        channels: List<Channel>,
        index: Int,
        live: Boolean,
        autoNext: Boolean = false,
        fromStart: Boolean = false,
    ) {
        this.playlistId = playlistId
        this.channels = channels
        this.index = index
        this.live = live
        this.autoNext = autoNext
        this.fromStart = fromStart
        this.catchup = false
    }
}

/**
 * Full screen player (ExoPlayer).
 *
 * Remote: Up/Down or Channel +/- = previous/next, OK = info (pause for
 * movies), Left/Right = seek 10 s for movies, Menu = audio, subtitles,
 * picture size and favorite. Touch: tap = info, swipe up/down = next/previous.
 */
private const val UP_NEXT_SECONDS = 15

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    companion object {
        /** Opens one live channel directly (from a reminder notification). */
        fun intentFor(ctx: android.content.Context, playlistId: String, channel: Channel): Intent =
            Intent(ctx, PlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("pid", playlistId)
                .putExtra("name", channel.name)
                .putExtra("url", channel.url)
                .putExtra("logo", channel.logo)
                .putExtra("group", channel.group)
    }

    /** A channel passed in the intent (reminder) replaces the queue. */
    private fun takeIntent(i: Intent?) {
        val url = i?.getStringExtra("url") ?: return
        val ch = Channel(i.getStringExtra("name") ?: "", url, i.getStringExtra("logo") ?: "", i.getStringExtra("group") ?: "")
        PlayerQueue.set(i.getStringExtra("pid") ?: "", listOf(ch), 0, live = true)
        i.removeExtra("url")
    }

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private val handler = Handler(Looper.getMainLooper())

    private var index by mutableIntStateOf(0)
    private var overlay by mutableStateOf(true)
    private var buffering by mutableStateOf(true)
    private var status by mutableStateOf<String?>(null)
    private var position by mutableLongStateOf(0L)
    private var duration by mutableLongStateOf(0L)
    private var paused by mutableStateOf(false)
    private var clock by mutableStateOf("")
    private var epg by mutableStateOf<List<EpgEntry>>(emptyList())
    private var tickCount = 0

    /** Digits typed on the remote, waiting to jump to that channel number. */
    private var numberEntry by mutableStateOf("")

    /** Channel list shown over the video (live). */
    private var showList by mutableStateOf(false)
    private var inPip by mutableStateOf(false)

    /** The channel watched before the current one (Last channel key). */
    private var previousIndex = -1

    private var retries = 0
    private var retryPending = false
    private var forceHls = false
    private var resumeAt = 0L
    private var resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

    /** 0 = Auto (default), 1 = Fit, 2 = Zoom, 3 = Stretch. */
    private var pictureMode = 0

    private val live get() = PlayerQueue.live
    private val channel get() = PlayerQueue.channels[index]

    private val hideOverlay = Runnable { overlay = false }
    private val stallCheck = Runnable { if (!(tsOn && Timeshift.writing)) reconnect("Stream stalled") }
    private val nextEpisode = Runnable { zap(1) }
    private val commitNumber = Runnable {
        val n = numberEntry.toIntOrNull()
        numberEntry = ""
        if (n != null) {
            if (n in 1..PlayerQueue.channels.size) {
                goTo(n - 1)
            } else {
                Toast.makeText(this, "No channel $n in this list", Toast.LENGTH_SHORT).show()
            }
        }
    }
    private val retry = Runnable {
        retryPending = false
        open()
    }
    private val tick = object : Runnable {
        override fun run() {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            // Save the position of movies/episodes every 5 seconds.
            if (++tickCount % 10 == 0 && player.isPlaying) saveProgress()
            if (showStats && tickCount % 2 == 0) stats = readStats()
            updateEpisodeHelpers()
            if (tsOn) {
                val playing = player.playbackState != Player.STATE_IDLE
                val cur = Timeshift.msAt(tsBase) + (if (playing) player.currentPosition else 0L)
                tsBehind = (Timeshift.savedMs - cur).coerceAtLeast(0L)
            }
            val sa = sleepAt
            if (sa > 0) {
                val left = sa - System.currentTimeMillis()
                if (left <= 0) {
                    sleepAt = 0
                    Toast.makeText(this@PlayerActivity, "Sleep timer: stopped", Toast.LENGTH_LONG).show()
                    finish()
                    return
                }
                sleepLeft = "${(left + 59_999) / 60_000} min"
            } else {
                sleepLeft = ""
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        takeIntent(intent)
        if (PlayerQueue.channels.isEmpty()) {
            finish()
            return
        }
        index = PlayerQueue.index.coerceIn(0, PlayerQueue.channels.lastIndex)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Use the whole screen, including the area beside a camera notch.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // Coming from the live preview: keep using its player, so nothing reloads.
        val shared = if (live && !PlayerQueue.catchup) LivePlayer.borrow(channel.url) else null
        if (shared != null) {
            borrowed = true
            player = shared
            LivePlayer.setFullQuality(true)
        } else {
            player = PlayerFactory.create(this)
        }
        player.addListener(listener)
        player.addAnalyticsListener(analytics)
        subtitles = SubtitleView(this).also { applySubtitleStyle(it) }
        buffering = player.playbackState != Player.STATE_READY

        playerView = PlayerView(this).apply {
            useController = false
            player = this@PlayerActivity.player
            resizeMode = this@PlayerActivity.resizeMode
            keepScreenOn = true
            setShutterBackgroundColor(AndroidColor.BLACK)
            isFocusable = false
            // Screen rotated or resized: recompute the automatic picture shape.
            addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                if (r - l != oldR - oldL || b - t != oldB - oldT) applyPicture()
            }
        }

        // Our own subtitle layer, so subtitles can be styled and delayed.
        playerView.subtitleView?.visibility = android.view.View.GONE

        setContent { VipTheme { Screen() } }
        open(reuse = borrowed)
        handler.post(tick)
    }

    // ---------------------------------------------------------------- extras

    private var showStats by mutableStateOf(false)
    private var stats by mutableStateOf("")
    private var sleepAt = 0L
    private var sleepLeft by mutableStateOf("")
    private var subtitleDelay = 0L
    private var bandwidth = 0L
    private var dropped = 0
    private lateinit var subtitles: SubtitleView

    private val analytics = object : AnalyticsListener {
        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            bandwidth = bitrateEstimate
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: androidx.media3.common.Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) {
            matchFrameRate(format.frameRate)
        }

        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            dropped += droppedFrames
        }

        override fun onCues(eventTime: AnalyticsListener.EventTime, cueGroup: CueGroup) {
            val cues = cueGroup.cues
            if (subtitleDelay <= 0) {
                subtitles.setCues(cues)
            } else {
                handler.postDelayed({ subtitles.setCues(cues) }, subtitleDelay)
            }
        }
    }

    /**
     * Auto frame rate: switch the screen to a refresh rate that is a whole multiple of
     * the video's frame rate (24 fps -> 24 Hz, 25 -> 50 Hz, 30 -> 60 Hz), same resolution.
     * Only when the setting is on and the TV offers such a mode.
     */
    private fun matchFrameRate(fps: Float) {
        if (!Store.autoFrameRate || Build.VERSION.SDK_INT < Build.VERSION_CODES.M || fps <= 1f) return
        runCatching {
            @Suppress("DEPRECATION")
            val display = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay) ?: return
            val cur = display.mode
            val best = display.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .mapNotNull { m ->
                    val ratio = m.refreshRate / fps
                    val k = Math.round(ratio)
                    if (k in 1..4 && abs(ratio - k) < 0.01f) m to k else null
                }
                .minByOrNull { it.second }?.first ?: return
            if (best.modeId != cur.modeId && window.attributes.preferredDisplayModeId != best.modeId) {
                window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
                Toast.makeText(this, "Screen set to %.0f Hz for this video".format(best.refreshRate), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun mbps(bits: Long) = if (bits > 0) "%.1f Mb/s".format(bits / 1_000_000.0) else "?"

    private fun readStats(): String {
        val v = player.videoFormat
        val a = player.audioFormat
        val vs = player.videoSize
        val lines = ArrayList<String>()
        if (v != null) {
            val fps = if (v.frameRate > 0) " · %.0f fps".format(v.frameRate) else ""
            val br = if (v.bitrate > 0) " · ${mbps(v.bitrate.toLong())}" else ""
            lines.add("Video: ${v.codecs ?: v.sampleMimeType?.substringAfter('/') ?: "?"} · ${vs.width}×${vs.height}$fps$br")
        }
        if (a != null) {
            val ch = if (a.channelCount > 0) " · ${a.channelCount} ch" else ""
            val hz = if (a.sampleRate > 0) " · ${a.sampleRate / 1000} kHz" else ""
            lines.add("Audio: ${a.codecs ?: a.sampleMimeType?.substringAfter('/') ?: "?"}$ch$hz${a.language?.let { " · $it" } ?: ""}")
        }
        lines.add("Connection: ${mbps(bandwidth)} · Buffer: %.1f s".format(player.totalBufferedDuration / 1000.0))
        lines.add("Dropped frames: $dropped")
        return lines.joinToString("\n")
    }

    private fun applySubtitleStyle(view: SubtitleView) {
        val fg = when (Store.subtitleColor) {
            "yellow" -> AndroidColor.YELLOW
            "cyan" -> AndroidColor.CYAN
            else -> AndroidColor.WHITE
        }
        val bg = if (Store.subtitleBackground) 0xAA000000.toInt() else AndroidColor.TRANSPARENT
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setStyle(CaptionStyleCompat(fg, bg, AndroidColor.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, AndroidColor.BLACK, null))
        view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * Store.subtitleSize / 100f)
    }

    private fun choose(title: String, labels: List<String>, current: Int, onPick: (Int) -> Unit) {
        handler.removeCallbacks(hideOverlay)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), current) { d, which ->
                onPick(which)
                d.dismiss()
            }
            .setOnDismissListener { showOverlay() }
            .show()
    }

    private fun speedDialog() {
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val cur = speeds.indexOfFirst { abs(it - player.playbackParameters.speed) < 0.01f }
        choose("Playback speed", speeds.map { if (it == 1f) "Normal" else "${it}×" }, cur) { player.setPlaybackSpeed(speeds[it]) }
    }

    private fun sleepDialog() {
        val mins = listOf(0, 15, 30, 45, 60, 90, 120)
        choose("Sleep timer", mins.map { if (it == 0) "Off" else "$it minutes" }, -1) {
            sleepAt = if (mins[it] == 0) 0 else System.currentTimeMillis() + mins[it] * 60_000L
            Toast.makeText(this, if (mins[it] == 0) "Sleep timer off" else "The player will stop in ${mins[it]} minutes", Toast.LENGTH_SHORT).show()
        }
    }

    private fun subtitleDelayDialog() {
        val delays = listOf(0L, 250L, 500L, 1_000L, 1_500L, 2_000L, 3_000L, 5_000L)
        choose(
            "Subtitles later by",
            delays.map { if (it == 0L) "No delay" else "+" + (it / 1000.0).toString().removeSuffix(".0") + " s" },
            delays.indexOf(subtitleDelay),
        ) { subtitleDelay = delays[it] }
    }

    /** Using the live preview's player (see [LivePlayer]). */
    private var borrowed = false

    // ------------------------------------------------- next episode and skip intro

    private val hasNextEpisode get() = PlayerQueue.autoNext && index < PlayerQueue.channels.lastIndex

    /** Seconds left on the "Up next" countdown; -1 = card hidden. */
    private var upNextLeft by mutableIntStateOf(-1)
    private var upNextCancelled = false

    /** The "Skip intro" button is showing. */
    private var showSkipIntro by mutableStateOf(false)
    private var introSkipped = false

    private fun updateEpisodeHelpers() {
        if (live || PlayerQueue.catchup || !PlayerQueue.autoNext) {
            upNextLeft = -1
            showSkipIntro = false
            return
        }
        val pos = player.currentPosition
        val dur = player.duration
        val intro = Store.introSkipSeconds * 1000L
        showSkipIntro = intro > 0 && !introSkipped && pos in 3_000L until intro - 5_000L && (dur <= 0 || dur > intro * 3)
        if (hasNextEpisode && Store.autoplayNext && !upNextCancelled && dur > 60_000) {
            val left = ((dur - pos) / 1000).toInt()
            if (left in 0..UP_NEXT_SECONDS) {
                upNextLeft = left
                if (left <= 0 && player.isPlaying) {
                    upNextLeft = -1
                    zap(1)
                }
            } else {
                upNextLeft = -1
            }
        } else {
            upNextLeft = -1
        }
    }

    private fun skipIntro() {
        introSkipped = true
        showSkipIntro = false
        val target = Store.introSkipSeconds * 1000L
        if (player.currentPosition < target) player.seekTo(target)
        Toast.makeText(this, "Intro skipped", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------ live TV pause (timeshift)

    /** Live TV is paused or playing from the local timeshift file. */
    private var tsOn by mutableStateOf(false)
    private var tsUsed = false
    private var tsBase = 0L
    private var tsBehind by mutableLongStateOf(0L)

    private val canTimeshift get() = live && !PlayerQueue.catchup

    private fun startTimeshift() {
        if (!canTimeshift) return
        handler.removeCallbacks(stallCheck)
        handler.removeCallbacks(retry)
        retryPending = false
        player.stop() // frees the provider connection; the saver uses it instead
        player.playWhenReady = false
        if (borrowed) LivePlayer.url = null
        Timeshift.start(applicationContext, channel.url)
        tsOn = true
        tsUsed = true
        tsBase = 0
        paused = true
        buffering = false
        status = null
        showOverlay()
        Toast.makeText(this, "Live TV paused. Press play (or OK) to continue from here", Toast.LENGTH_LONG).show()
    }

    private fun playFromTimeshift(offset: Long) {
        val f = Timeshift.file ?: return goLive()
        tsBase = offset
        val src = ProgressiveMediaSource.Factory(GrowingFileDataSource.Factory(f, offset))
            .createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(f)))
        player.setMediaSource(src)
        player.prepare()
        player.playWhenReady = true
        paused = false
        showOverlay()
    }

    /** Left/Right while live TV is paused: move inside what was saved; past the end = live. */
    private fun seekTimeshift(deltaMs: Long) {
        if (!tsOn) {
            if (canTimeshift) Toast.makeText(this, "Pause first, then you can rewind live TV", Toast.LENGTH_SHORT).show()
            showOverlay()
            return
        }
        val playing = player.playbackState != Player.STATE_IDLE
        val cur = Timeshift.msAt(tsBase) + (if (playing) player.currentPosition else 0L)
        val target = cur + deltaMs
        if (deltaMs > 0 && target >= Timeshift.savedMs - 3_000) {
            goLive()
            return
        }
        playFromTimeshift(Timeshift.offsetFor(target.coerceAtLeast(0)))
    }

    private fun goLive() {
        val wasOn = tsOn
        Timeshift.stop()
        tsOn = false
        if (wasOn) {
            Toast.makeText(this, "Back to live", Toast.LENGTH_SHORT).show()
            open()
        }
    }

    private fun stopTimeshiftQuietly() {
        if (tsOn) {
            Timeshift.stop()
            tsOn = false
        }
    }

    // ----------------------------------------------------------------- Chromecast

    private var castPlayer: CastPlayer? = null
    private var casting by mutableStateOf(false)

    private fun startCast() {
        val cc = CastSupport.context(this) ?: run {
            Toast.makeText(this, "Casting is not available on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val cp = castPlayer ?: CastPlayer(cc).also { castPlayer = it }
        cp.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() = sendToCast(cp)
            override fun onCastSessionUnavailable() = backFromCast(cp)
        })
        if (cp.isCastSessionAvailable) {
            sendToCast(cp)
            return
        }
        val selector = cc.mergedSelector ?: return
        handler.removeCallbacks(hideOverlay)
        MediaRouteChooserDialog(android.view.ContextThemeWrapper(this, androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)).apply {
            routeSelector = selector
            setOnDismissListener { showOverlay() }
            show()
        }
    }

    private fun sendToCast(cp: CastPlayer) {
        val ch = channel
        stopTimeshiftQuietly()
        val pos = if (!live) player.currentPosition else 0L
        player.pause()
        paused = true
        val url = CastSupport.castUrl(ch.url)
        val meta = MediaMetadata.Builder().setTitle(ch.name)
        if (ch.logo.startsWith("http")) meta.setArtworkUri(android.net.Uri.parse(ch.logo))
        val item = MediaItem.Builder().setUri(url).setMimeType(CastSupport.mime(url)).setMediaMetadata(meta.build()).build()
        cp.setMediaItem(item, pos)
        cp.playWhenReady = true
        cp.prepare()
        casting = true
        status = "Playing on your TV. Menu: stop casting"
    }

    private fun backFromCast(cp: CastPlayer) {
        if (!casting) return
        val pos = cp.currentPosition
        casting = false
        status = null
        if (!live && pos > 0) player.seekTo(pos)
        player.play()
        paused = false
    }

    private fun stopCast() {
        CastSupport.context(this)?.sessionManager?.endCurrentSession(true)
    }

    private fun resetEpisodeHelpers() {
        upNextLeft = -1
        upNextCancelled = false
        showSkipIntro = false
        introSkipped = false
    }

    private val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                handler.removeCallbacks(stallCheck)
                when (state) {
                    Player.STATE_BUFFERING -> handler.postDelayed(stallCheck, 15_000)
                    Player.STATE_READY -> {
                        retries = 0
                        status = null
                    }
                    Player.STATE_ENDED -> if (live && tsOn) {
                        Timeshift.error?.let { Toast.makeText(this@PlayerActivity, it, Toast.LENGTH_LONG).show() }
                        goLive()
                    } else if (live) {
                        reconnect("Connection lost")
                    } else {
                        val d = player.duration
                        if (d > 0 && !PlayerQueue.catchup) Store.saveProgress(PlayerQueue.playlistId, channel.url, d, d)
                        if (hasNextEpisode && Store.autoplayNext && !upNextCancelled) {
                            // The countdown already ran in the end credits, or the file ended early: go now.
                            upNextLeft = -1
                            zap(1)
                            return
                        } else if (hasNextEpisode) {
                            status = "Next: ${PlayerQueue.channels[index + 1].name}. Press Down to play it"
                        } else {
                            status = "Finished"
                        }
                        showOverlay()
                    }
                    else -> Unit
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                applyPicture()
                updatePipParams()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                paused = !isPlaying && !player.playWhenReady
                updatePipParams()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Links without an extension are often HLS: try that once.
                if (!forceHls && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                    forceHls = true
                    open()
                    return
                }
                if (tsOn) {
                    goLive()
                    return
                }
                reconnect("Stream error")
            }
    }

    /** Another channel picked in the app while this player is still open (picture-in-picture). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeIntent(intent)
        if (PlayerQueue.channels.isEmpty()) return
        saveProgress()
        previousIndex = -1
        index = PlayerQueue.index.coerceIn(0, PlayerQueue.channels.lastIndex)
        retries = 0
        retryPending = false
        status = null
        forceHls = false
        resumeAt = 0
        pictureMode = 0
        showList = false
        applyPicture()
        open()
    }

    private fun open(reuse: Boolean = false) {
        resetEpisodeHelpers()
        stopTimeshiftQuietly()
        handler.removeCallbacks(retry)
        handler.removeCallbacks(stallCheck)
        val ch = channel
        if (!live && !PlayerQueue.catchup && resumeAt == 0L && !PlayerQueue.fromStart) {
            val saved = Store.progress(PlayerQueue.playlistId, ch.url)
            if (saved != null && saved.inProgress) {
                resumeAt = saved.position
                Toast.makeText(this, "Resuming from ${fmt(saved.position)}", Toast.LENGTH_SHORT).show()
            }
        }
        PlayerQueue.fromStart = false
        if (!reuse) {
            val item = PlayerFactory.item(ch.url, forceHls)
            if (resumeAt > 0) player.setMediaItem(item.build(), resumeAt) else player.setMediaItem(item.build())
            resumeAt = 0
            player.prepare()
        }
        player.playWhenReady = true
        if (borrowed) {
            LivePlayer.url = ch.url
            LivePlayer.hls = forceHls
            LivePlayer.channel = ch
        }
        showOverlay()
        if (!PlayerQueue.catchup) Store.addRecent(PlayerQueue.playlistId, ch.url)
        epg = emptyList()
        if (live) {
            val pl = Store.playlist(PlayerQueue.playlistId)
            if (pl != null) {
                lifecycleScope.launch {
                    val list = Store.epg(pl, ch)
                    if (channel.url == ch.url) epg = list
                }
            }
        }
    }

    private fun saveProgress() {
        if (live || PlayerQueue.catchup || !::player.isInitialized) return
        val d = player.duration
        if (d > 0) Store.saveProgress(PlayerQueue.playlistId, channel.url, player.currentPosition, d)
    }

    private fun reconnect(why: String) {
        if (retryPending || isFinishing) return
        val max = Store.reconnectTries
        retries++
        if (max == 0 || (max > 0 && retries > max)) {
            status = "$why. The channel may be offline."
            return
        }
        if (!live) resumeAt = player.currentPosition
        status = "$why, reconnecting ($retries)…"
        retryPending = true
        handler.postDelayed(retry, if (retries < 3) 1_000L else if (retries < 10) 3_000L else 10_000L)
    }

    private fun zap(delta: Int) {
        val n = PlayerQueue.channels.size
        goTo(((index + delta) % n + n) % n)
    }

    private fun lastChannel() {
        if (previousIndex in PlayerQueue.channels.indices && previousIndex != index) {
            goTo(previousIndex)
        } else {
            Toast.makeText(this, "No previous channel yet", Toast.LENGTH_SHORT).show()
        }
    }

    private fun goTo(i: Int) {
        if (i !in PlayerQueue.channels.indices) return
        handler.removeCallbacks(nextEpisode)
        saveProgress()
        if (i != index) previousIndex = index
        index = i
        retries = 0
        retryPending = false
        status = null
        forceHls = false
        resumeAt = 0
        // Every channel starts in Auto, which adapts to that channel's real shape.
        pictureMode = 0
        applyPicture()
        open()
    }

    private fun showOverlay() {
        overlay = true
        handler.removeCallbacks(hideOverlay)
        handler.postDelayed(hideOverlay, 4_000)
    }

    private fun seekBy(ms: Long) {
        var t = player.currentPosition + ms
        if (t < 0) t = 0
        val d = player.duration
        if (d > 0 && t > d) t = d
        player.seekTo(t)
        showOverlay()
    }

    private fun togglePause() {
        if (canTimeshift) {
            when {
                !tsOn -> startTimeshift()
                player.playbackState == Player.STATE_IDLE -> playFromTimeshift(tsBase)
                else -> {
                    player.playWhenReady = !player.playWhenReady
                    paused = !player.playWhenReady
                    showOverlay()
                }
            }
            return
        }
        player.playWhenReady = !player.playWhenReady
        paused = !player.playWhenReady
        showOverlay()
    }

    /**
     * Auto picks the best shape per channel from its real aspect ratio
     * (including non-square pixels):
     * - shape within 12% of the screen: fill the screen, adjusting by at most
     *   12% (invisible), so there are no black bars and nothing is cut;
     * - very different shape (e.g. 4:3 on a 16:9 TV): show the whole picture
     *   as large as possible, with bars, never cropped or distorted.
     */
    private fun applyPicture() {
        val mode = when (pictureMode) {
            1 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> {
                val v = player.videoSize
                val w = playerView.width
                val h = playerView.height
                if (v.width <= 0 || v.height <= 0 || w <= 0 || h <= 0) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                } else {
                    val videoRatio = v.width * v.pixelWidthHeightRatio / v.height
                    val screenRatio = w.toFloat() / h
                    val diff = abs(videoRatio / screenRatio - 1f)
                    if (diff <= 0.12f) AspectRatioFrameLayout.RESIZE_MODE_FILL else AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            }
        }
        if (mode != resizeMode) {
            resizeMode = mode
            playerView.resizeMode = mode
        }
    }

    private fun cycleResize() {
        pictureMode = (pictureMode + 1) % 4
        applyPicture()
        val name = when (pictureMode) {
            1 -> "Fit (whole picture)"
            2 -> "Zoom (fill, may crop)"
            3 -> "Stretch"
            else -> "Auto"
        }
        Toast.makeText(this, "Picture: $name", Toast.LENGTH_SHORT).show()
    }

    private fun showMenu() {
        handler.removeCallbacks(hideOverlay)
        val ch = channel
        val fav = ch.url in Store.favorites(PlayerQueue.playlistId)
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Audio track" to { trackDialog(C.TRACK_TYPE_AUDIO, "Audio track") })
        items.add("Subtitles" to { trackDialog(C.TRACK_TYPE_TEXT, "Subtitles") })
        items.add("Picture size" to { cycleResize() })
        items.add(
            (if (fav) "Remove from favorites" else "Add to favorites") to {
                val added = Store.toggleFavorite(PlayerQueue.playlistId, ch.url)
                Toast.makeText(this, if (added) "Added to favorites" else "Removed from favorites", Toast.LENGTH_SHORT).show()
            },
        )
        if (canTimeshift) {
            if (tsOn) {
                items.add("Back to live" to { goLive() })
            } else {
                items.add("Pause live TV" to { startTimeshift() })
            }
        }
        if (live && !PlayerQueue.catchup) {
            items.add("Last channel" to { lastChannel() })
            items.add("Record this programme" to { recordNow() })
            items.add(
                "Multi-screen" to {
                    player.stop()
                    MultiScreenActivity.start(this, PlayerQueue.playlistId, PlayerQueue.channels, ch)
                    finish()
                },
            )
        }
        items.add("Subtitle delay" to { subtitleDelayDialog() })
        if (!live || PlayerQueue.catchup) items.add("Playback speed" to { speedDialog() })
        items.add((if (sleepAt > 0) "Sleep timer ($sleepLeft left)" else "Sleep timer") to { sleepDialog() })
        items.add(
            (if (showStats) "Hide stream info" else "Show stream info") to {
                showStats = !showStats
                if (showStats) stats = readStats()
            },
        )
        if (canPip) items.add("Picture-in-picture" to { enterPip() })
        if (casting) {
            items.add("Stop casting" to { stopCast() })
        } else if (CastSupport.available(this)) {
            items.add("Cast to TV (Chromecast)" to { startCast() })
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(ch.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setOnDismissListener { showOverlay() }
            .show()
    }

    /** Records the current channel until the programme on now ends (or one hour without a guide). */
    private fun recordNow() {
        val ch = channel
        val now = System.currentTimeMillis()
        val (cur, _) = nowAndNext(epg, now)
        val title = cur?.title ?: ch.name
        val start = cur?.start ?: now
        val end = cur?.end ?: (now + 60 * 60_000L)
        com.vipplayer.app.background.Recordings.add(PlayerQueue.playlistId, ch, title, start, end)
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        Toast.makeText(this, "Recording until ${fmt.format(Date(end))}. Find it under Recordings.", Toast.LENGTH_LONG).show()
    }

    private fun trackDialog(type: Int, title: String) {
        val hasTracks = player.currentTracks.groups.any { it.type == type }
        if (!hasTracks) {
            Toast.makeText(this, "No ${title.lowercase()} options in this stream", Toast.LENGTH_SHORT).show()
            return
        }
        TrackSelectionDialogBuilder(this, title, player, type)
            .setTheme(android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setAllowAdaptiveSelections(false)
            .build()
            .show()
    }

    private val ourKeys = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_T,
        KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_GUIDE,
    )

    private fun digitOf(code: Int): Int = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> -1
    }

    private fun openList() {
        handler.removeCallbacks(hideOverlay)
        overlay = false
        showList = true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        // The channel list over the video handles its own keys; Back closes it.
        if (showList) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP) showList = false
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        val digit = digitOf(code)
        if (digit >= 0 && live) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && numberEntry.length < 5) {
                numberEntry += digit
                handler.removeCallbacks(commitNumber)
                handler.postDelayed(commitNumber, 1_500)
            }
            return true
        }
        // "Up next" card: OK plays it now, Back hides it. "Skip intro": OK skips.
        if (upNextLeft >= 0 && (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE)) {
            if (event.action == KeyEvent.ACTION_UP) {
                upNextCancelled = true
                upNextLeft = -1
            }
            return true
        }
        val isOk = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (isOk && (upNextLeft >= 0 || showSkipIntro)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (upNextLeft >= 0) {
                    upNextLeft = -1
                    zap(1)
                } else {
                    skipIntro()
                }
            }
            return true
        }
        if (code !in ourKeys) return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> zap(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> zap(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (tsOn) seekTimeshift(-30_000) else if (live) openList() else seekBy(-10_000)
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (live) seekTimeshift(-30_000) else seekBy(-10_000)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (tsOn) seekTimeshift(30_000) else if (live) showOverlay() else seekBy(10_000)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (numberEntry.isNotEmpty()) {
                    handler.removeCallbacks(commitNumber)
                    commitNumber.run()
                } else if (event.repeatCount > 0) {
                    Unit
                } else if (tsOn) {
                    togglePause()
                } else if (live) {
                    // OK opens the channel list, like most TV players.
                    openList()
                } else {
                    togglePause()
                }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> togglePause()
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_T -> if (event.repeatCount == 0) showMenu()
            KeyEvent.KEYCODE_INFO -> showOverlay()
            KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.KEYCODE_L -> if (event.repeatCount == 0) lastChannel()
            KeyEvent.KEYCODE_GUIDE -> if (event.repeatCount == 0 && live) openList()
        }
        return true
    }

    // ------------------------------------------------------------ Picture-in-picture

    private val canPip: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    @RequiresApi(Build.VERSION_CODES.O)
    private fun pipParams(): PictureInPictureParams {
        val v = player.videoSize
        var ratio = if (v.width > 0 && v.height > 0) v.width * v.pixelWidthHeightRatio / v.height else 16f / 9f
        ratio = ratio.coerceIn(1f / 2.39f, 2.39f)
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setAutoEnterEnabled(player.isPlaying)
        return b.build()
    }

    fun enterPip() {
        if (!canPip) {
            Toast.makeText(this, "Picture-in-picture is not available on this device", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { enterPictureInPictureMode(pipParams()) }
        }
    }

    private fun updatePipParams() {
        if (canPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Home pressed while watching on a phone: keep playing in a small window.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S && canPip && player.isPlaying) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (borrowed) LivePlayer.inPip = isInPictureInPictureMode
        if (inPip) {
            overlay = false
            showList = false
        }
    }

    override fun onStop() {
        super.onStop()
        saveProgress()
        com.vipplayer.app.background.TvHome.sync(this)
        // Going back to the preview: leave the shared player playing.
        if (::player.isInitialized && !(borrowed && isFinishing)) player.pause()
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized && !paused && !casting) player.play()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        castPlayer?.let {
            it.setSessionAvailabilityListener(null)
            it.release()
        }
        if (tsUsed) {
            Timeshift.stop()
            if (borrowed && ::player.isInitialized) {
                // The preview must reconnect to the live stream, not the deleted pause file.
                player.stop()
                LivePlayer.url = null
            }
        }
        if (::player.isInitialized) {
            player.removeListener(listener)
            player.removeAnalyticsListener(analytics)
            if (borrowed) {
                playerView.player = null
                LivePlayer.setFullQuality(false)
            } else {
                player.release()
            }
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------- UI

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { playerView }, modifier = Modifier.fillMaxSize())
            AndroidView(factory = { subtitles }, modifier = Modifier.fillMaxSize())
            if (showStats && !inPip) {
                Text(
                    stats,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(8.dp)).padding(10.dp),
                )
            }
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { if (overlay) overlay = false else showOverlay() })
                    }
                    .pointerInput(Unit) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = { if (abs(total) > 150f) zap(if (total < 0) 1 else -1) },
                        ) { _, amount -> total += amount }
                    },
            )
            val st = status
            if (buffering || st != null) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (buffering && st?.startsWith("Finished") != true) CircularProgressIndicator(color = VipColors.Accent)
                    if (st != null) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            st,
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(10.dp),
                        )
                    }
                }
            }
            if (showSkipIntro && !inPip) {
                EpisodeChip("Skip intro  ›", "OK", Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (overlay) 150.dp else 40.dp)) { skipIntro() }
            }
            if (upNextLeft >= 0 && !inPip && hasNextEpisode) {
                UpNextCard(Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (overlay) 150.dp else 40.dp))
            }
            AnimatedVisibility(
                visible = overlay && !inPip,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { InfoBar() }
            if (numberEntry.isNotEmpty() && !inPip) {
                Text(
                    numberEntry,
                    color = Color.White,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(28.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(12.dp))
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            if (showList && !inPip) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { showList = false } })
                MiniList(Modifier.align(Alignment.CenterStart))
            }
        }
    }

    @Composable
    private fun EpisodeChip(label: String, key: String, modifier: Modifier, onClick: () -> Unit) {
        Row(
            modifier
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFFFFE9A8), Color(0xFFFFB300))))
                .pointerInput(Unit) { detectTapGestures { onClick() } }
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.width(10.dp))
            Text(key, color = Color.Black.copy(alpha = 0.6f), fontSize = 12.sp)
        }
    }

    /** End credits: the next episode starts by itself when the countdown reaches 0. */
    @Composable
    private fun UpNextCard(modifier: Modifier) {
        val next = PlayerQueue.channels.getOrNull(index + 1) ?: return
        Column(
            modifier.width(340.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xE6101010))
                .border(1.dp, Brush.horizontalGradient(listOf(Color(0xFFFFE9A8), Color(0xFFFFB300))), RoundedCornerShape(16.dp))
                .pointerInput(Unit) { detectTapGestures { upNextLeft = -1; zap(1) } }
                .padding(18.dp),
        ) {
            Text("Up next in $upNextLeft s", color = VipColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(next.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { 1f - upNextLeft / UP_NEXT_SECONDS.toFloat() },
                color = VipColors.Accent,
                trackColor = Color.White.copy(alpha = 0.2f),
                modifier = Modifier.fillMaxWidth().height(3.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text("OK: play now   ·   Back: keep watching", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
        }
    }

    /** Channel list over the video: pick another channel without leaving the player. */
    @Composable
    private fun MiniList(modifier: Modifier) {
        val list = PlayerQueue.channels
        val current = index
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 4).coerceAtLeast(0))
        val focus = remember { FocusRequester() }
        AutoFocus(focus)
        Column(
            modifier.fillMaxHeight().width(380.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xF2140A24), Color(0xD9140A24)))),
        ) {
            Text(
                channel.group.ifEmpty { "Channels" },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
            )
            LazyColumn(state = state, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                itemsIndexed(list, contentType = { _, _ -> "ch" }) { i, ch ->
                    FocusBox(
                        onClick = {
                            showList = false
                            if (i != index) goTo(i) else showOverlay()
                        },
                        selected = i == current,
                        focusRequester = if (i == current) focus else null,
                        padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp).padding(vertical = 2.dp),
                    ) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.width(40.dp))
                            Logo(ch.logo, ch.name, 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun InfoBar() {
        val ch = channel
        Row(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 24.dp, end = 16.dp, top = 40.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo(ch.logo, ch.name, 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${index + 1}  ${ch.name}",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    (if (live) "${ch.group}  ·  $clock" else ch.group) + (if (sleepLeft.isNotEmpty()) "  ·  Sleep in $sleepLeft" else ""),
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                )
                if (tsOn) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        (if (paused || player.playbackState == Player.STATE_IDLE) "⏸ Paused" else "▶ Timeshift") +
                            "  ·  ${fmt(tsBehind)} behind live  ·  ◀ ▶ 30 s  ·  Menu: back to live",
                        color = VipColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                if (live && epg.isNotEmpty()) {
                    val (now, next) = nowAndNext(epg, System.currentTimeMillis())
                    if (now != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${hm(now.start)}–${hm(now.end)}", color = VipColors.Accent, fontSize = 13.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(now.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val total = (now.end - now.start).coerceAtLeast(1)
                        val f = ((System.currentTimeMillis() - now.start).toFloat() / total).coerceIn(0f, 1f)
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { f },
                            color = VipColors.Accent,
                            trackColor = Color.White.copy(alpha = 0.2f),
                            modifier = Modifier.fillMaxWidth(0.6f).height(3.dp),
                        )
                    }
                    if (next != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Next ${hm(next.start)}  ${next.title}",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!live) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(position), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                        LinearProgressIndicator(
                            progress = { fraction },
                            color = VipColors.Accent,
                            trackColor = Color.White.copy(alpha = 0.25f),
                            modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(fmt(duration), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
            }
            if (canTimeshift) {
                Btn(if (tsOn && !paused && player.playbackState != Player.STATE_IDLE) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Pause or play") { togglePause() }
                if (tsOn) Btn(Icons.Filled.FiberManualRecord, "Back to live") { goLive() }
            }
            if (live) {
                Btn(Icons.Filled.Menu, "Channel list") { openList() }
                Btn(Icons.Filled.History, "Last channel") { lastChannel() }
            }
            Btn(Icons.Filled.KeyboardArrowUp, "Previous") { zap(-1) }
            Btn(Icons.Filled.KeyboardArrowDown, "Next") { zap(1) }
            if (!live) {
                Btn(Icons.Filled.Replay10, "Back 10 seconds") { seekBy(-10_000) }
                Btn(Icons.Filled.Forward10, "Forward 10 seconds") { seekBy(10_000) }
            }
            Btn(Icons.Filled.AspectRatio, "Picture size") { cycleResize() }
            if (canPip) Btn(Icons.Filled.PictureInPictureAlt, "Picture-in-picture") { enterPip() }
            Btn(Icons.Filled.Tune, "Audio, subtitles and more") { showMenu() }
        }
    }

    @Composable
    private fun Btn(icon: ImageVector, label: String, onClick: () -> Unit) {
        IconButton(onClick = onClick, modifier = Modifier.focusProperties { canFocus = false }) {
            Icon(icon, label, tint = Color.White)
        }
    }

    private fun hm(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    private fun fmt(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
