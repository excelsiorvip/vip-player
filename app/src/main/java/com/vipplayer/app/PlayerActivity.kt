package com.vipplayer.app

import android.app.AlertDialog
import android.graphics.Color as AndroidColor
import android.os.Build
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
    }
}

/**
 * Full screen player (ExoPlayer).
 *
 * Remote: Up/Down or Channel +/- = previous/next, OK = info (pause for
 * movies), Left/Right = seek 10 s for movies, Menu = audio, subtitles,
 * picture size and favorite. Touch: tap = info, swipe up/down = next/previous.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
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
    private val stallCheck = Runnable { reconnect("Stream stalled") }
    private val nextEpisode = Runnable { zap(1) }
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
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
            .build()
        // Always pick the best quality the stream and device support,
        // instead of starting low and climbing.
        val trackSelector = DefaultTrackSelector(this).apply {
            val b = buildUponParameters()
                .setForceHighestSupportedBitrate(true)
                .clearVideoSizeConstraints()
                .setExceedRendererCapabilitiesIfNecessary(true)
            // Preferred languages from Settings.
            Store.audioLanguage.takeIf { it.isNotEmpty() }?.let { b.setPreferredAudioLanguage(it) }
            when (val sub = Store.subtitleLanguage) {
                "" -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                "auto" -> b.setSelectUndeterminedTextLanguage(true)
                else -> b.setPreferredTextLanguage(sub).setSelectUndeterminedTextLanguage(true)
            }
            setParameters(b)
        }
        player = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setLoadControl(loadControl)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                handler.removeCallbacks(stallCheck)
                when (state) {
                    Player.STATE_BUFFERING -> handler.postDelayed(stallCheck, 15_000)
                    Player.STATE_READY -> {
                        retries = 0
                        status = null
                    }
                    Player.STATE_ENDED -> if (live) {
                        reconnect("Connection lost")
                    } else {
                        val d = player.duration
                        if (d > 0) Store.saveProgress(PlayerQueue.playlistId, channel.url, d, d)
                        if (PlayerQueue.autoNext && index < PlayerQueue.channels.lastIndex) {
                            status = "Next: ${PlayerQueue.channels[index + 1].name}"
                            handler.postDelayed(nextEpisode, 3_000)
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
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                paused = !isPlaying && !player.playWhenReady
            }

            override fun onPlayerError(error: PlaybackException) {
                // Links without an extension are often HLS: try that once.
                if (!forceHls && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                    forceHls = true
                    open()
                    return
                }
                reconnect("Stream error")
            }
        })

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

        setContent { VipTheme { Screen() } }
        open()
        handler.post(tick)
    }

    private fun open() {
        handler.removeCallbacks(retry)
        handler.removeCallbacks(stallCheck)
        val ch = channel
        if (!live && resumeAt == 0L && !PlayerQueue.fromStart) {
            val saved = Store.progress(PlayerQueue.playlistId, ch.url)
            if (saved != null && saved.inProgress) {
                resumeAt = saved.position
                Toast.makeText(this, "Resuming from ${fmt(saved.position)}", Toast.LENGTH_SHORT).show()
            }
        }
        PlayerQueue.fromStart = false
        val item = MediaItem.Builder().setUri(ch.url)
        if (forceHls || ch.url.contains(".m3u8")) {
            item.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (ch.url.contains(".mpd")) {
            item.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        if (resumeAt > 0) player.setMediaItem(item.build(), resumeAt) else player.setMediaItem(item.build())
        resumeAt = 0
        player.prepare()
        player.playWhenReady = true
        showOverlay()
        Store.addRecent(PlayerQueue.playlistId, ch.url)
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
        if (live || !::player.isInitialized) return
        val d = player.duration
        if (d > 0) Store.saveProgress(PlayerQueue.playlistId, channel.url, player.currentPosition, d)
    }

    private fun reconnect(why: String) {
        if (retryPending || isFinishing) return
        retries++
        if (retries > 8) {
            status = "$why. The channel may be offline."
            return
        }
        if (!live) resumeAt = player.currentPosition
        status = "$why, reconnecting ($retries)…"
        retryPending = true
        handler.postDelayed(retry, if (retries < 3) 1_000L else 3_000L)
    }

    private fun zap(delta: Int) {
        handler.removeCallbacks(nextEpisode)
        saveProgress()
        val n = PlayerQueue.channels.size
        index = ((index + delta) % n + n) % n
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
        val items = arrayOf(
            "Audio track",
            "Subtitles",
            "Picture size",
            if (fav) "Remove from favorites" else "Add to favorites",
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(ch.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> trackDialog(C.TRACK_TYPE_AUDIO, "Audio track")
                    1 -> trackDialog(C.TRACK_TYPE_TEXT, "Subtitles")
                    2 -> cycleResize()
                    3 -> {
                        val added = Store.toggleFavorite(PlayerQueue.playlistId, ch.url)
                        Toast.makeText(this, if (added) "Added to favorites" else "Removed from favorites", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setOnDismissListener { showOverlay() }
            .show()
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
    )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code !in ourKeys) return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> zap(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> zap(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> if (live) showOverlay() else seekBy(-10_000)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (live) showOverlay() else seekBy(10_000)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (event.repeatCount > 0) {
                    Unit
                } else if (live) {
                    if (overlay) overlay = false else showOverlay()
                } else {
                    togglePause()
                }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> togglePause()
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_T -> if (event.repeatCount == 0) showMenu()
            KeyEvent.KEYCODE_INFO -> showOverlay()
        }
        return true
    }

    override fun onStop() {
        super.onStop()
        saveProgress()
        if (::player.isInitialized) player.pause()
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized && !paused) player.play()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------- UI

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { playerView }, modifier = Modifier.fillMaxSize())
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
            AnimatedVisibility(
                visible = overlay,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { InfoBar() }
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
                    if (live) "${ch.group}  ·  $clock" else ch.group,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                )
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
            Btn(Icons.Filled.KeyboardArrowUp, "Previous") { zap(-1) }
            Btn(Icons.Filled.KeyboardArrowDown, "Next") { zap(1) }
            if (!live) {
                Btn(Icons.Filled.Replay10, "Back 10 seconds") { seekBy(-10_000) }
                Btn(Icons.Filled.Forward10, "Forward 10 seconds") { seekBy(10_000) }
            }
            Btn(Icons.Filled.AspectRatio, "Picture size") { cycleResize() }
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
