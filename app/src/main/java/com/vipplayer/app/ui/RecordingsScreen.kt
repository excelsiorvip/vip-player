package com.vipplayer.app.ui

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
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
import com.vipplayer.app.background.RecStatus
import com.vipplayer.app.background.Recording
import com.vipplayer.app.background.Recordings
import com.vipplayer.app.data.Playlist
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Scheduled, running and finished recordings. */
@Composable
fun RecordingsScreen(playlist: Playlist, nav: Nav) {
    val ctx = LocalContext.current
    val all by Recordings.list.collectAsState()
    val list = remember(all) { all.sortedByDescending { it.start } }
    var menu by remember { mutableStateOf<Recording?>(null) }
    val first = remember { FocusRequester() }

    fun play(r: Recording) {
        val f = File(r.file)
        if (!f.exists()) return
        PlayerQueue.set(r.playlistId, listOf(r.channel.copy(name = "${r.channel.name} · ${r.title}", url = android.net.Uri.fromFile(f).toString())), 0, live = false)
        PlayerQueue.catchup = true
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java))
    }

    Shell(playlist, nav, ShellTab.RECORDINGS, "Recordings") {
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No recordings yet.\nOpen the TV guide and press OK on a programme to record it, or use Record in the player menu.",
                    color = VipColors.TextDim,
                )
            }
        } else {
            AutoFocus(first)
            Column(Modifier.fillMaxSize().padding(end = 16.dp, bottom = 12.dp)) {
                Text("Saved on this device in ${Recordings.dir().path}", fontSize = 12.sp, color = VipColors.TextDim, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(list, key = { _, r -> r.id }) { i, r ->
                        FocusBox(
                            onClick = { menu = r },
                            focusRequester = if (i == 0) first else null,
                            background = PanelColor,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Logo(r.channel.logo, r.channel.name, 40.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${r.channel.name}  ·  ${SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(r.start))} ${hm(r.start)} - ${hm(r.end)}",
                                        fontSize = 12.sp,
                                        color = if (it) VipColors.OnAccent else VipColors.TextDim,
                                        maxLines = 1,
                                    )
                                    if (r.error.isNotEmpty() && r.status != RecStatus.STOPPED) {
                                        Text(r.error, fontSize = 12.sp, color = if (it) VipColors.OnAccent else VipColors.Accent, maxLines = 2)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(statusText(ctx, r), fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    menu?.let { r ->
        val focus = remember { FocusRequester() }
        AutoFocus(focus)
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (File(r.file).exists() && r.status != RecStatus.SCHEDULED) actions.add("Play" to { play(r) })
        if (r.status == RecStatus.SCHEDULED || r.status == RecStatus.RECORDING) {
            actions.add((if (r.status == RecStatus.RECORDING) "Stop recording" else "Cancel") to { Recordings.stop(r.id) })
        }
        actions.add("Delete" to { Recordings.delete(r.id) })
        AlertDialog(
            onDismissRequest = { menu = null },
            containerColor = VipColors.Surface,
            confirmButton = {},
            title = { Text(r.title, maxLines = 2) },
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

private fun statusText(ctx: android.content.Context, r: Recording): String = when (r.status) {
    RecStatus.SCHEDULED -> "Scheduled"
    RecStatus.RECORDING -> "● Recording"
    RecStatus.DONE, RecStatus.STOPPED -> Formatter.formatShortFileSize(ctx, File(r.file).length())
    RecStatus.FAILED -> "Failed"
}
