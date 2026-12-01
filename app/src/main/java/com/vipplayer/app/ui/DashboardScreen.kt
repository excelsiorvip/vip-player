package com.vipplayer.app.ui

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
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.APP_NAME
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class Tile(val section: Section, val icon: ImageVector, val colors: List<Color>)

private val tiles = listOf(
    Tile(Section.LIVE, Icons.Filled.LiveTv, listOf(Color(0xFFFF6A3D), Color(0xFFE0423A))),
    Tile(Section.MOVIES, Icons.Filled.Movie, listOf(Color(0xFF3D8BFF), Color(0xFF2B5FD9))),
    Tile(Section.SERIES, Icons.Filled.VideoLibrary, listOf(Color(0xFF9B5CFF), Color(0xFF6B3BD9))),
)

private fun clock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

/** Playlist home: three big section tiles (Live TV, Movies, Series). */
@Composable
fun DashboardScreen(playlist: Playlist, nav: Nav) {
    var now by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = clock()
            delay(15_000)
        }
    }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val first = remember { FocusRequester() }
    AutoFocus(first)

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PlayCircle, null, tint = VipColors.Accent, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(APP_NAME, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text(playlist.name, color = VipColors.TextDim)
            }
            FocusBox(onClick = { nav.push(Route.Search(playlist)) }, padding = PaddingValues(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Search")
                }
            }
            Spacer(Modifier.width(8.dp))
            FocusBox(onClick = { nav.push(Route.Guide(playlist, null)) }, padding = PaddingValues(10.dp)) {
                Icon(Icons.Filled.CalendarViewWeek, "TV guide")
            }
            Spacer(Modifier.width(8.dp))
            FocusBox(onClick = { nav.push(Route.Recordings(playlist)) }, padding = PaddingValues(10.dp)) {
                Icon(Icons.Filled.Videocam, "Recordings")
            }
            Spacer(Modifier.width(8.dp))
            FocusBox(onClick = { nav.push(Route.Settings) }, padding = PaddingValues(10.dp)) {
                Icon(Icons.Filled.Settings, "Settings")
            }
            Spacer(Modifier.width(16.dp))
            Text(now, fontSize = 26.sp, fontWeight = FontWeight.Light)
        }
        Spacer(Modifier.height(20.dp))
        val open = { s: Section -> nav.push(Route.Browse(playlist, s)) }
        if (wide) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                tiles.forEachIndexed { i, t ->
                    SectionTile(t, playlist, if (i == 0) first else null, { open(t.section) }, Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                tiles.forEachIndexed { i, t ->
                    SectionTile(t, playlist, if (i == 0) first else null, { open(t.section) }, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun SectionTile(t: Tile, playlist: Playlist, focus: FocusRequester?, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val count = if (t.section == Section.LIVE && playlist.channelCount >= 0) {
        playlist.channelCount
    } else {
        Store.cached(playlist.id, t.section)?.channels?.size
    }
    FocusBox(onClick = onClick, modifier = modifier, focusRequester = focus, shape = shape, padding = PaddingValues(0.dp)) { focused ->
        Box(
            Modifier.fillMaxSize()
                .background(Brush.linearGradient(t.colors), shape)
                .then(if (focused) Modifier.border(4.dp, Color.White, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(t.icon, null, tint = Color.White, modifier = Modifier.size(if (focused) 72.dp else 64.dp))
                Spacer(Modifier.height(10.dp))
                Text(t.section.label, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                if (count != null) Text("$count", color = Color.White.copy(alpha = 0.75f))
            }
        }
    }
}
