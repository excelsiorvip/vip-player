package com.vipplayer.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.vipplayer.app.data.AppProxy
import com.vipplayer.app.data.EpgEntry
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.nowAndNext
import com.vipplayer.app.ui.AutoFocus
import com.vipplayer.app.ui.FocusBox
import com.vipplayer.app.ui.Lang
import com.vipplayer.app.ui.Logo
import com.vipplayer.app.ui.Text
import com.vipplayer.app.ui.VipColors
import com.vipplayer.app.ui.VipTheme
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * The second player engine, built on VLC. It plays what ExoPlayer cannot (some
 * codecs, odd containers, broken streams), and is used when Settings > Player engine
 * says so, or automatically when ExoPlayer gives up on a stream.
 *
 * Remote: same keys as the main player. Up/Down = channel, OK = channel list (live)
 * or pause, Left/Right = seek 10 s, Menu = audio, subtitles, picture and more.
 */
class VlcPlayerActivity : ComponentActivity() {
    companion object {
        fun start(ctx: Context) {
            ctx.startActivity(Intent(ctx, VlcPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private var libVlc: LibVLC? = null
    private var mp: MediaPlayer? = null
    private lateinit var videoLayout: VLCVideoLayout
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
    private var showList by mutableStateOf(false)
    private var hasVideo by mutableStateOf(true)
    private var numberEntry by mutableStateOf("")

    private var retries = 0
    private var resumeAt = 0L
    private var scale = 0
    private var tickCount = 0
    private var subtitleDelay = 0L

    private val live get() = PlayerQueue.live
    private val channel get() = PlayerQueue.channels[index]

    private val hideOverlay = Runnable { overlay = false }
    private val retry = Runnable { open() }
    private val commitNumber = Runnable {
        val n = numberEntry.toIntOrNull()
        numberEntry = ""
        if (n != null) {
            if (n in 1..PlayerQueue.channels.size) goTo(n - 1) else toast("No channel $n in this list")
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            val p = mp
            if (p != null) {
                position = p.time.coerceAtLeast(0)
                duration = p.length.coerceAtLeast(0)
                if (++tickCount % 10 == 0 && p.isPlaying) saveProgress()
            }
            clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PlayerQueue.channels.isEmpty() || com.vipplayer.app.data.Panel.blocksPlayback) {
            finish()
            return
        }
        index = PlayerQueue.index.coerceIn(0, PlayerQueue.channels.lastIndex)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
        videoLayout = VLCVideoLayout(this)
        val ok = runCatching { createPlayer() }.isSuccess
        setContent { VipTheme { Screen() } }
        if (!ok) {
            status = "The VLC engine could not start on this device"
            buffering = false
            return
        }
        open()
        handler.post(tick)
    }

    private fun createPlayer() {
        val args = arrayListOf(
            "--network-caching=" + when (Store.bufferSize) {
                "small" -> 1000
                "large" -> 5000
                "xl" -> 10000
                else -> 2500
            },
            "--http-reconnect",
            "--audio-time-stretch",
            "--no-stats",
            "--sub-autodetect-file",
        )
        AppProxy.current?.let { p ->
            if (p.scheme == "socks") args.add("--socks=${p.host}:${p.port}") else args.add("--http-proxy=${p.host}:${p.port}")
            if (Store.proxyUser.isNotEmpty()) {
                args.add("--socks-user=${Store.proxyUser}")
                args.add("--socks-pwd=${Store.proxyPassword}")
                args.add("--http-proxy-pwd=${Store.proxyPassword}")
            }
        }
        val lib = LibVLC(this, args)
        lib.setUserAgent(Store.streamAgent, Store.streamAgent)
        val player = MediaPlayer(lib)
        player.attachViews(videoLayout, null, true, false)
        player.setEventListener { e -> onEvent(e) }
        libVlc = lib
        mp = player
    }

    private fun onEvent(e: MediaPlayer.Event) {
        when (e.type) {
            MediaPlayer.Event.Buffering -> buffering = e.buffering < 100f
            MediaPlayer.Event.Playing -> {
                buffering = false
                paused = false
                retries = 0
                status = null
                applyScale()
            }
            MediaPlayer.Event.Paused -> paused = true
            MediaPlayer.Event.Vout -> hasVideo = e.voutCount > 0
            MediaPlayer.Event.EndReached -> onEnded()
            MediaPlayer.Event.EncounteredError -> reconnect("Stream error")
            else -> Unit
        }
    }

    private fun onEnded() {
        if (live) {
            reconnect("Connection lost")
            return
        }
        val d = duration
        if (d > 0 && !PlayerQueue.catchup) Store.saveProgress(PlayerQueue.playlistId, channel.url, d, d)
        if (PlayerQueue.autoNext && index < PlayerQueue.channels.lastIndex && Store.autoplayNext) {
            goTo(index + 1)
        } else {
            status = "Finished"
            buffering = false
            showOverlay()
        }
    }

    private fun open() {
        handler.removeCallbacks(retry)
        val p = mp ?: return
        val lib = libVlc ?: return
        val ch = channel
        if (!live && !PlayerQueue.catchup && resumeAt == 0L && !PlayerQueue.fromStart) {
            val saved = Store.progress(PlayerQueue.playlistId, ch.url)
            if (saved != null && saved.inProgress) {
                resumeAt = saved.position
                toast("Resuming from ${fmt(saved.position)}")
            }
        }
        PlayerQueue.fromStart = false
        buffering = true
        hasVideo = true
        val media = Media(lib, Uri.parse(ch.url))
        media.setHWDecoderEnabled(Store.decoder != "software", false)
        media.addOption(":http-user-agent=${Store.streamAgent}")
        if (resumeAt > 0) media.addOption(":start-time=${resumeAt / 1000}")
        resumeAt = 0
        p.media = media
        media.release()
        p.play()
        showOverlay()
        if (!PlayerQueue.catchup) Store.addRecent(PlayerQueue.playlistId, ch.url)
        if (live && !PlayerQueue.catchup) Store.saveLastLive(PlayerQueue.playlistId, ch)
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

    private fun reconnect(why: String) {
        if (isFinishing) return
        val max = Store.reconnectTries
        retries++
        if (max == 0 || (max > 0 && retries > max)) {
            status = "$why. The channel may be offline."
            buffering = false
            return
        }
        if (!live) resumeAt = mp?.time ?: 0L
        status = "$why, reconnecting ($retries)…"
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, if (retries < 3) 1_000L else if (retries < 10) 3_000L else 10_000L)
    }

    private fun saveProgress() {
        if (live || PlayerQueue.catchup) return
        val p = mp ?: return
        val d = p.length
        if (d > 0) Store.saveProgress(PlayerQueue.playlistId, channel.url, p.time, d)
    }

    private fun goTo(i: Int) {
        if (i !in PlayerQueue.channels.indices) return
        saveProgress()
        index = i
        PlayerQueue.index = i
        retries = 0
        status = null
        resumeAt = 0
        subtitleDelay = 0
        open()
    }

    private fun zap(delta: Int) {
        val n = PlayerQueue.channels.size
        goTo(((index + delta) % n + n) % n)
    }

    private fun seekBy(ms: Long) {
        val p = mp ?: return
        var t = p.time + ms
        if (t < 0) t = 0
        val d = p.length
        if (d > 0 && t > d) t = d
        p.setTime(t)
        showOverlay()
    }

    private fun togglePause() {
        val p = mp ?: return
        if (p.isPlaying) p.pause() else p.play()
        showOverlay()
    }

    private fun showOverlay() {
        overlay = true
        handler.removeCallbacks(hideOverlay)
        handler.postDelayed(hideOverlay, 4_000)
    }

    private val scales = listOf(
        MediaPlayer.ScaleType.SURFACE_BEST_FIT to "Fit (whole picture)",
        MediaPlayer.ScaleType.SURFACE_FILL to "Stretch",
        MediaPlayer.ScaleType.SURFACE_FIT_SCREEN to "Zoom (fill, may crop)",
        MediaPlayer.ScaleType.SURFACE_16_9 to "16:9",
        MediaPlayer.ScaleType.SURFACE_4_3 to "4:3",
        MediaPlayer.ScaleType.SURFACE_ORIGINAL to "Original size",
    )

    private fun applyScale() {
        runCatching { mp?.videoScale = scales[scale].first }
    }

    private fun cycleScale() {
        scale = (scale + 1) % scales.size
        applyScale()
        toast("Picture: ${scales[scale].second}")
    }

    private fun toast(msg: String) = Toast.makeText(this, Lang.t(msg), Toast.LENGTH_SHORT).show()

    private fun choose(title: String, labels: List<String>, current: Int, onPick: (Int) -> Unit) {
        handler.removeCallbacks(hideOverlay)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(Lang.t(title))
            .setSingleChoiceItems(labels.map { Lang.t(it) }.toTypedArray(), current) { d, which ->
                onPick(which)
                d.dismiss()
            }
            .setOnDismissListener { showOverlay() }
            .show()
    }

    private fun trackDialog(audio: Boolean) {
        val p = mp ?: return
        val tracks = (if (audio) p.audioTracks else p.spuTracks)?.toList().orEmpty()
        if (tracks.isEmpty()) {
            toast(if (audio) "No audio track options in this stream" else "No subtitles options in this stream")
            return
        }
        val cur = if (audio) p.audioTrack else p.spuTrack
        choose(if (audio) "Audio track" else "Subtitles", tracks.map { it.name ?: "Track ${it.id}" }, tracks.indexOfFirst { it.id == cur }) {
            if (audio) p.setAudioTrack(tracks[it].id) else p.setSpuTrack(tracks[it].id)
        }
    }

    /** Adds a subtitle file (downloaded from the internet) to what is playing. */
    fun addSubtitleFile(f: File) {
        mp?.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(f), true)
    }

    private fun showMenu() {
        handler.removeCallbacks(hideOverlay)
        val ch = channel
        val fav = ch.url in Store.favorites(PlayerQueue.playlistId)
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Audio track" to { trackDialog(true) })
        items.add("Subtitles" to { trackDialog(false) })
        if (!live) items.add("Subtitles from the internet" to { OnlineSubtitlesUi.show(this, ch) { addSubtitleFile(it) } })
        items.add("Subtitle delay" to {
            val delays = listOf(-2_000L, -1_000L, -500L, 0L, 500L, 1_000L, 2_000L, 3_000L)
            choose("Subtitle delay", delays.map { if (it == 0L) "No delay" else (if (it > 0) "+" else "") + (it / 1000.0).toString().removeSuffix(".0") + " s" }, delays.indexOf(subtitleDelay)) {
                subtitleDelay = delays[it]
                mp?.setSpuDelay(subtitleDelay * 1000)
            }
        })
        items.add("Picture size" to { cycleScale() })
        items.add(
            (if (fav) "Remove from favorites" else "Add to favorites") to {
                val added = Store.toggleFavorite(PlayerQueue.playlistId, ch.url)
                toast(if (added) "Added to favorites" else "Removed from favorites")
            },
        )
        if (!live || PlayerQueue.catchup) {
            items.add("Playback speed" to {
                val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                choose("Playback speed", speeds.map { if (it == 1f) "Normal" else "${it}×" }, speeds.indexOfFirst { abs(it - (mp?.rate ?: 1f)) < 0.01f }) {
                    mp?.rate = speeds[it]
                }
            })
        }
        items.add("Play with ExoPlayer" to { switchToExo() })
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(ch.name)
            .setItems(items.map { Lang.t(it.first) }.toTypedArray()) { _, which -> items[which].second() }
            .setOnDismissListener { showOverlay() }
            .show()
    }

    private fun switchToExo() {
        if (!live) resumeAt = mp?.time ?: 0L
        saveProgress()
        PlayerQueue.index = index
        PlayerQueue.noFallback = true
        mp?.stop()
        startActivity(Intent(this, PlayerActivity::class.java))
        finish()
    }

    private fun digitOf(code: Int): Int = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> -1
    }

    private val ourKeys = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE,
    )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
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
        if (code !in ourKeys) return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> zap(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> zap(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (live) showList = true else seekBy(-10_000)
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (live) showOverlay() else seekBy(-10_000)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (live) showOverlay() else seekBy(10_000)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (numberEntry.isNotEmpty()) {
                    handler.removeCallbacks(commitNumber)
                    commitNumber.run()
                } else if (event.repeatCount == 0) {
                    if (live) showList = true else togglePause()
                }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> togglePause()
            KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) showMenu()
            KeyEvent.KEYCODE_INFO -> showOverlay()
            KeyEvent.KEYCODE_GUIDE -> if (live) showList = true
        }
        return true
    }

    override fun onStop() {
        super.onStop()
        saveProgress()
        mp?.pause()
    }

    override fun onStart() {
        super.onStart()
        if (mp != null && !paused) mp?.play()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        mp?.let {
            it.setEventListener(null)
            it.stop()
            it.detachViews()
            it.release()
        }
        mp = null
        libVlc?.release()
        libVlc = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------- UI

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())
            if (!hasVideo && !buffering) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Logo(channel.logo, channel.name, 160.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(channel.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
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
                    if (buffering) CircularProgressIndicator(color = VipColors.Accent)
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
            if (numberEntry.isNotEmpty()) {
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
            if (showList) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { showList = false } })
                MiniList(Modifier.align(Alignment.CenterStart))
            }
        }
    }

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
                .padding(start = 24.dp, end = 24.dp, top = 40.dp, bottom = 20.dp),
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
                    (if (live) "${ch.group}  ·  $clock" else ch.group) + "  ·  VLC",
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
                    }
                    if (next != null) {
                        Spacer(Modifier.height(4.dp))
                        Text("Next ${hm(next.start)}  ${next.title}", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                Spacer(Modifier.height(6.dp))
                Text(
                    if (live) "OK: channels   ·   Menu: audio, subtitles, picture" else "OK: pause   ·   ◀ ▶: 10 s   ·   Menu: audio, subtitles",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                )
            }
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
