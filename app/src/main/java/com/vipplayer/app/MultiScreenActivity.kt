package com.vipplayer.app

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import com.vipplayer.app.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.vipplayer.app.data.Channel
import com.vipplayer.app.ui.AutoFocus
import com.vipplayer.app.ui.FocusBox
import com.vipplayer.app.ui.Logo
import com.vipplayer.app.ui.VipColors
import com.vipplayer.app.ui.VipTheme

/**
 * Up to four live channels at once. The focused screen plays its sound;
 * OK picks the channel for that screen, Menu / long press removes it.
 * Each screen is capped at 720p to save bandwidth. Many providers allow only
 * one or two connections per account, so extra screens may not start.
 */
@OptIn(UnstableApi::class)
class MultiScreenActivity : ComponentActivity() {
    companion object {
        private var pending: List<Channel> = emptyList()
        private var first: Channel? = null

        fun start(ctx: Context, playlistId: String, channels: List<Channel>, current: Channel?) {
            pending = channels
            first = current
            ctx.startActivity(Intent(ctx, MultiScreenActivity::class.java))
        }
    }

    private val players = arrayOfNulls<ExoPlayer>(4)
    private val slots = mutableStateListOf<Channel?>(null, null, null, null)
    private val errors = mutableStateListOf<String?>(null, null, null, null)
    private var active by mutableIntStateOf(0)
    private var picking by mutableStateOf(-1)
    private var channels: List<Channel> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (com.vipplayer.app.data.Panel.blocksPlayback) {
            finish()
            return
        }
        channels = pending
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        for (i in 0 until 4) {
            val p = PlayerFactory.create(this, small = true)
            val slot = i
            p.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    errors[slot] = "Not playing. Your provider may allow fewer screens at once."
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) errors[slot] = null
                }
            })
            players[i] = p
        }
        first?.let { set(0, it) }
        setContent { VipTheme { Screen() } }
    }

    private fun set(slot: Int, ch: Channel?) {
        slots[slot] = ch
        errors[slot] = null
        val p = players[slot] ?: return
        if (ch == null) {
            p.stop()
            p.clearMediaItems()
        } else {
            p.setMediaItem(PlayerFactory.item(ch.url).build())
            p.prepare()
            p.playWhenReady = true
        }
        applyVolume()
    }

    private fun applyVolume() {
        players.forEachIndexed { i, p -> p?.volume = if (i == active) 1f else 0f }
    }

    override fun onStart() {
        super.onStart()
        slots.forEachIndexed { i, ch -> if (ch != null) players[i]?.let { it.prepare(); it.play() } }
    }

    override fun onStop() {
        super.onStop()
        players.forEach { it?.stop() }
    }

    override fun onDestroy() {
        players.forEach { it?.release() }
        super.onDestroy()
    }

    @Composable
    private fun Screen() {
        val focus0 = remember { FocusRequester() }
        AutoFocus(focus0)
        Column(Modifier.fillMaxSize().background(Color.Black).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in 0 until 2) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 2) {
                        val i = row * 2 + col
                        Tile(i, if (i == 0) focus0 else null, Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
        }
        if (picking >= 0) Picker()
    }

    @Composable
    private fun Tile(i: Int, focus: FocusRequester?, modifier: Modifier) {
        val ch = slots[i]
        FocusBox(
            onClick = { picking = i },
            onLongClick = { set(i, null) },
            onFocused = {
                active = i
                applyVolume()
            },
            focusRequester = focus,
            shape = RoundedCornerShape(6.dp),
            padding = PaddingValues(0.dp),
            modifier = modifier,
        ) { focused ->
            Box(
                Modifier.fillMaxSize().background(Color(0xFF0B0714))
                    .border(if (focused) 3.dp else 0.dp, if (focused) VipColors.Accent else Color.Transparent, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (ch == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(40.dp))
                        Text("Add a channel", color = VipColors.TextDim, fontSize = 13.sp)
                    }
                } else {
                    AndroidView(
                        factory = { c ->
                            PlayerView(c).apply {
                                useController = false
                                player = players[i]
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShutterBackgroundColor(AndroidColor.BLACK)
                                isFocusable = false
                                isClickable = false
                            }
                        },
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                    )
                    Row(
                        Modifier.align(Alignment.BottomStart).padding(8.dp)
                            .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (i == active) {
                            Icon(Icons.Filled.VolumeUp, "Sound on", tint = Color.White, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(ch.name, color = Color.White, fontSize = 12.sp, maxLines = 1)
                    }
                    errors[i]?.let { Text(it, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
                }
            }
        }
    }

    @Composable
    private fun Picker() {
        val slot = picking
        val current = slots[slot]
        val start = channels.indexOfFirst { it.url == current?.url }.coerceAtLeast(0)
        val focus = remember { FocusRequester() }
        AutoFocus(focus)
        AlertDialog(
            onDismissRequest = { picking = -1 },
            containerColor = VipColors.Surface,
            confirmButton = {},
            title = { Text("Screen ${slot + 1}") },
            text = {
                if (channels.isEmpty()) {
                    Text("No channels")
                } else {
                    LazyColumn(Modifier.heightIn(max = 420.dp), state = rememberLazyListState((start - 3).coerceAtLeast(0))) {
                        itemsIndexed(channels) { idx, c ->
                            FocusBox(
                                onClick = {
                                    picking = -1
                                    set(slot, c)
                                },
                                selected = c.url == current?.url,
                                focusRequester = if (idx == start) focus else null,
                                padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${idx + 1}", fontSize = 12.sp, color = VipColors.TextDim, modifier = Modifier.width(40.dp))
                                    Logo(c.logo, c.name, 30.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}
