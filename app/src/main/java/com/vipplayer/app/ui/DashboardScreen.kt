package com.vipplayer.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.APP_NAME
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun clock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
private fun today(): String = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date())

/**
 * Playlist home: a big Live TV tile, Movies and Series beside it, and small
 * buttons for search, guide, recordings, reload, account and settings.
 */
@Composable
fun DashboardScreen(playlist: Playlist, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = clock()
            delay(15_000)
        }
    }
    var reloading by remember { mutableStateOf(false) }
    var counts by remember { mutableIntStateOf(0) } // bumped after a reload to re-read counts
    val first = remember { FocusRequester() }
    AutoFocus(first)

    fun reload() {
        if (reloading) return
        reloading = true
        Toast.makeText(ctx, "Updating ${playlist.name}…", Toast.LENGTH_SHORT).show()
        scope.launch {
            var failed: String? = null
            for (s in Section.entries) {
                try {
                    Store.load(playlist, s, refresh = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = e.message
                }
            }
            reloading = false
            counts++
            Toast.makeText(ctx, failed?.let { "Update failed: $it" } ?: "Playlist updated", Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PlayCircle, null, tint = VipColors.Accent, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(APP_NAME, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text(playlist.name, color = VipColors.TextDim, fontSize = 13.sp)
            }
            SmallButton(Icons.Filled.Search, "Search") { nav.push(Route.Search(playlist)) }
            SmallButton(Icons.Filled.CalendarViewWeek, "TV guide") { nav.push(Route.Guide(playlist, null)) }
            SmallButton(Icons.Filled.Videocam, "Recordings") { nav.push(Route.Recordings(playlist)) }
            SmallButton(Icons.Filled.Refresh, if (reloading) "Updating" else "Reload", busy = reloading) { reload() }
            SmallButton(Icons.Filled.AccountCircle, "Account") { nav.push(Route.Account(playlist)) }
            SmallButton(Icons.Filled.Settings, "Settings") { nav.push(Route.Settings) }
            Spacer(Modifier.width(14.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(now, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(today(), fontSize = 12.sp, color = VipColors.TextDim)
            }
        }
        Spacer(Modifier.height(14.dp))
        val open = { s: Section -> nav.push(Route.Browse(playlist, s)) }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionTile(
                Section.LIVE, Icons.Filled.LiveTv, playlist, counts, big = true,
                colors = listOf(Color(0xFF000000), Color(0xFF3A2D0C), Color(0xFFD4AF37)),
                focus = first,
                onClick = { open(Section.LIVE) },
                modifier = Modifier.weight(1.35f).fillMaxHeight(),
            )
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SectionTile(
                    Section.MOVIES, Icons.Filled.Movie, playlist, counts, big = false,
                    colors = listOf(Color(0xFF000000), Color(0xFF2A2A2A), Color(0xFFBDBDBD)),
                    focus = null,
                    onClick = { open(Section.MOVIES) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                SectionTile(
                    Section.SERIES, Icons.Filled.VideoLibrary, playlist, counts, big = false,
                    colors = listOf(Color(0xFF000000), Color(0xFF2B220C), Color(0xFF9C7A1E)),
                    focus = null,
                    onClick = { open(Section.SERIES) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, busy: Boolean = false, onClick: () -> Unit) {
    FocusBox(onClick = onClick, padding = PaddingValues(horizontal = 6.dp, vertical = 6.dp), shape = RoundedCornerShape(12.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp)) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = VipColors.Accent)
            } else {
                Icon(icon, label, Modifier.size(24.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun SectionTile(
    section: Section,
    icon: ImageVector,
    playlist: Playlist,
    countsVersion: Int,
    big: Boolean,
    colors: List<Color>,
    focus: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    val count = remember(countsVersion) {
        if (section == Section.LIVE && playlist.channelCount >= 0 && countsVersion == 0) {
            playlist.channelCount
        } else {
            Store.cached(playlist.id, section)?.channels?.size
        }
    }
    FocusBox(onClick = onClick, modifier = modifier, focusRequester = focus, shape = shape, padding = PaddingValues(0.dp)) { focused ->
        Box(
            Modifier.fillMaxSize()
                .background(Brush.linearGradient(colors), shape)
                .border(if (focused) 4.dp else 1.dp, if (focused) Color(0xFFF3DC8A) else Color(0x33FFFFFF), shape),
        ) {
            Column(
                Modifier.align(if (big) Alignment.Center else Alignment.CenterStart).padding(horizontal = 26.dp),
                horizontalAlignment = if (big) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                val iconSize = if (big) (if (focused) 96.dp else 84.dp) else (if (focused) 54.dp else 48.dp)
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(iconSize))
                Spacer(Modifier.height(10.dp))
                Text(section.label, color = Color.White, fontSize = if (big) 32.sp else 22.sp, fontWeight = FontWeight.ExtraBold)
                if (count != null) Text("$count", color = Color.White.copy(alpha = 0.85f), fontSize = if (big) 16.sp else 13.sp)
            }
        }
    }
}
