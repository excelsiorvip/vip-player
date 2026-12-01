package com.vipplayer.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Dark purple background used by the main browsing screens. */
val VipGradient = Brush.linearGradient(
    listOf(Color(0xFF170B2B), Color(0xFF23103A), Color(0xFF341033)),
    start = Offset(0f, 0f),
    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
)

/** Translucent panel colour on the purple background. */
val PanelColor = Color(0x33000000)
val PanelBorder = Color(0x1FFFFFFF)

/** Which sidebar entry is lit. */
enum class ShellTab { SEARCH, LIVE, MOVIES, SERIES, GUIDE, RECORDINGS }

/**
 * Screen frame: a slim icon sidebar on the left, a title bar with the date
 * and time on the right, and the screen content below.
 */
@Composable
fun Shell(
    playlist: Playlist,
    nav: Nav,
    tab: ShellTab,
    title: String,
    onRefresh: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxSize().background(VipGradient)) {
        Column(
            Modifier.width(68.dp).fillMaxHeight().padding(vertical = 10.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Filled.PlayCircle, null, tint = VipColors.Accent, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(10.dp))
            RailIcon(Icons.Filled.Search, "Search", tab == ShellTab.SEARCH) {
                if (tab != ShellTab.SEARCH) nav.push(Route.Search(playlist))
            }
            RailIcon(Icons.Filled.Home, "Home", false) { nav.popTo { it is Route.Dashboard } }
            RailIcon(Icons.Filled.LiveTv, "Live TV", tab == ShellTab.LIVE) {
                if (tab != ShellTab.LIVE) nav.replace(Route.Browse(playlist, Section.LIVE))
            }
            RailIcon(Icons.Filled.Movie, "Movies", tab == ShellTab.MOVIES) {
                if (tab != ShellTab.MOVIES) nav.replace(Route.Browse(playlist, Section.MOVIES))
            }
            RailIcon(Icons.Filled.VideoLibrary, "Series", tab == ShellTab.SERIES) {
                if (tab != ShellTab.SERIES) nav.replace(Route.Browse(playlist, Section.SERIES))
            }
            RailIcon(Icons.Filled.CalendarViewWeek, "TV guide", tab == ShellTab.GUIDE) {
                if (tab != ShellTab.GUIDE) nav.replace(Route.Guide(playlist, null))
            }
            RailIcon(Icons.Filled.Videocam, "Recordings", tab == ShellTab.RECORDINGS) {
                if (tab != ShellTab.RECORDINGS) nav.replace(Route.Recordings(playlist))
            }
            if (onRefresh != null) RailIcon(Icons.Filled.Refresh, "Update list", false, onRefresh)
            Spacer(Modifier.height(18.dp))
            RailIcon(Icons.Filled.AccountCircle, "Playlists", false) { nav.popTo { it is Route.Home } }
            RailIcon(Icons.Filled.Settings, "Settings", false) { nav.push(Route.Settings) }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 22.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                Clock()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun RailIcon(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        selected = selected,
        shape = RoundedCornerShape(14.dp),
        padding = PaddingValues(10.dp),
    ) {
        Icon(icon, label, modifier = Modifier.size(24.dp), tint = if (selected || it) Color.White else VipColors.TextDim)
    }
}

@Composable
private fun Clock() {
    val ctx = LocalContext.current
    fun read(): Pair<String, String> {
        val now = Date()
        val date = SimpleDateFormat("EEE, MMM dd", Locale.getDefault()).format(now)
        val time = DateFormat.getTimeFormat(ctx).format(now)
        return date to time
    }
    var value by remember { mutableStateOf(read()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            value = read()
        }
    }
    Text(value.first, fontSize = 16.sp, color = VipColors.Text)
    Spacer(Modifier.width(12.dp))
    Text(value.second, fontSize = 22.sp, fontWeight = FontWeight.Bold)
}

/** Rounded translucent column on the purple background. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(PanelColor, RoundedCornerShape(14.dp))) { content() }
}
