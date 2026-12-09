package com.vipplayer.app.ui

import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.background.DlStatus
import com.vipplayer.app.background.Download
import com.vipplayer.app.background.Downloads
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import java.io.File

/** Movies and episodes saved on the device: progress, pause and resume, play, delete. */
@Composable
fun DownloadsScreen(playlist: Playlist, nav: Nav) {
    val ctx = LocalContext.current
    val all by Downloads.list.collectAsState()
    val list = remember(all) { all.sortedByDescending { it.addedAt } }
    var menu by remember { mutableStateOf<Download?>(null) }
    val first = remember { FocusRequester() }

    fun play(d: Download) {
        val f = File(d.file)
        if (!f.exists()) return
        PlayerQueue.set(d.playlistId, listOf(d.channel.copy(url = android.net.Uri.fromFile(f).toString())), 0, live = false)
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java))
    }

    Shell(playlist, nav, ShellTab.DOWNLOADS, "Downloads") {
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No downloads yet.\nOpen a movie or an episode and choose Download to watch it without internet.",
                    color = VipColors.TextDim,
                )
            }
        } else {
            AutoFocus(first)
            Column(Modifier.fillMaxSize().padding(end = 16.dp, bottom = 12.dp)) {
                val free = Downloads.freeSpace()
                Text(
                    "Saved on this device in ${Downloads.dir().path}" + if (free >= 0) "  ·  ${Formatter.formatShortFileSize(ctx, free)} free" else "",
                    fontSize = 12.sp,
                    color = VipColors.TextDim,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(list, key = { _, d -> d.id }) { i, d ->
                        FocusBox(
                            onClick = { if (d.status == DlStatus.DONE) play(d) else menu = d },
                            onLongClick = { menu = d },
                            focusRequester = if (i == 0) first else null,
                            background = PanelColor,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { focused ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Logo(d.channel.logo, d.channel.name, 44.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.channel.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val dim = if (focused) VipColors.OnAccent else VipColors.TextDim
                                    Text(statusLine(ctx, d), fontSize = 12.sp, color = dim, maxLines = 1)
                                    if (d.error.isNotEmpty() && d.status != DlStatus.DONE) {
                                        Text(d.error, fontSize = 12.sp, color = if (focused) VipColors.OnAccent else VipColors.Accent, maxLines = 2)
                                    }
                                    if (d.status != DlStatus.DONE) {
                                        Spacer(Modifier.height(4.dp))
                                        LinearProgressIndicator(
                                            progress = { d.fraction },
                                            color = VipColors.Accent,
                                            trackColor = Color.White.copy(alpha = 0.2f),
                                            modifier = Modifier.fillMaxWidth().height(3.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    when (d.status) {
                                        DlStatus.DONE -> "▶ Play"
                                        DlStatus.RUNNING -> "${(d.fraction * 100).toInt()}%"
                                        DlStatus.QUEUED -> "Waiting"
                                        DlStatus.PAUSED -> "Paused"
                                        DlStatus.FAILED -> "Failed"
                                    },
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    menu?.let { d ->
        val focus = remember { FocusRequester() }
        AutoFocus(focus)
        val actions = ArrayList<Pair<String, () -> Unit>>()
        val exists = File(d.file).exists()
        if (d.status == DlStatus.DONE && exists) actions.add("Play" to { play(d) })
        when (d.status) {
            DlStatus.RUNNING, DlStatus.QUEUED -> actions.add("Pause" to { Downloads.pause(d.id) })
            DlStatus.PAUSED, DlStatus.FAILED -> actions.add("Resume" to { Downloads.resume(d.id) })
            DlStatus.DONE -> Unit
        }
        actions.add("Delete" to {
            Downloads.delete(d.id)
            Toast.makeText(ctx, Lang.t("Download deleted"), Toast.LENGTH_SHORT).show()
        })
        AlertDialog(
            onDismissRequest = { menu = null },
            containerColor = VipColors.Surface,
            confirmButton = {},
            title = { Text(d.channel.name, maxLines = 2) },
            text = {
                Column {
                    actions.forEachIndexed { i, (label, run) ->
                        FocusBox(
                            onClick = {
                                menu = null
                                run()
                            },
                            focusRequester = if (i == 0) focus else null,
                            background = VipColors.SurfaceHigh,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            padding = PaddingValues(12.dp),
                        ) { Text(label) }
                    }
                }
            },
        )
    }
}

private fun statusLine(ctx: android.content.Context, d: Download): String {
    val have = Formatter.formatShortFileSize(ctx, d.bytes)
    return when {
        d.status == DlStatus.DONE -> Formatter.formatShortFileSize(ctx, File(d.file).length())
        d.total > 0 -> "$have / ${Formatter.formatShortFileSize(ctx, d.total)}"
        else -> have
    }
}

/** Download button state for a movie or episode page. */
fun downloadLabel(url: String, list: List<Download>): String {
    val d = list.firstOrNull { it.channel.url == url } ?: return "Download"
    return when (d.status) {
        DlStatus.DONE -> "Downloaded"
        DlStatus.RUNNING -> "Downloading ${(d.fraction * 100).toInt()}%"
        DlStatus.QUEUED -> "Download waiting"
        DlStatus.PAUSED -> "Download paused"
        DlStatus.FAILED -> "Download failed. Retry"
    }
}

/** Starts (or resumes) downloading [channel]; says so on screen. */
fun startDownload(ctx: android.content.Context, playlistId: String, channel: Channel) {
    val d = Downloads.add(playlistId, channel)
    val msg = if (d.status == DlStatus.DONE) "Already downloaded. Find it under Downloads." else "Downloading. Find it under Downloads."
    Toast.makeText(ctx, Lang.t(msg), Toast.LENGTH_SHORT).show()
}
