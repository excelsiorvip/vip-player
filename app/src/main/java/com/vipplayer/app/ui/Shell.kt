package com.vipplayer.app.ui

import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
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

/** Translucent panel colour on the purple background. */
val PanelColor = Color(0x33000000)
val PanelBorder = Color(0x1FFFFFFF)

/** Which sidebar entry is lit. */
enum class ShellTab { SEARCH, LIVE, MOVIES, SERIES, GUIDE, RECORDINGS, DOWNLOADS }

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
            Modifier.width(56.dp).fillMaxHeight().padding(vertical = 8.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(Icons.Outlined.PlayCircle, null, tint = VipColors.Accent, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            LocalBack.current?.let { back -> RailIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", false, tint = VipColors.Accent, onClick = back) }
            RailIcon(Icons.Outlined.Search, "Search", tab == ShellTab.SEARCH) {
                if (tab != ShellTab.SEARCH) nav.push(Route.Search(playlist))
            }
            RailIcon(Icons.Outlined.Home, "Home", false) { nav.popTo { it is Route.Dashboard } }
            RailIcon(Icons.Outlined.LiveTv, "Live TV", tab == ShellTab.LIVE) {
                if (tab != ShellTab.LIVE) nav.replace(Route.Browse(playlist, Section.LIVE))
            }
            RailIcon(Icons.Outlined.Movie, "Movies", tab == ShellTab.MOVIES) {
                if (tab != ShellTab.MOVIES) nav.replace(Route.Browse(playlist, Section.MOVIES))
            }
            RailIcon(Icons.Outlined.VideoLibrary, "Series", tab == ShellTab.SERIES) {
                if (tab != ShellTab.SERIES) nav.replace(Route.Browse(playlist, Section.SERIES))
            }
            RailIcon(Icons.Outlined.CalendarViewWeek, "TV guide", tab == ShellTab.GUIDE) {
                if (tab != ShellTab.GUIDE) nav.replace(Route.Guide(playlist, null))
            }
            RailIcon(Icons.Outlined.Videocam, "Recordings", tab == ShellTab.RECORDINGS) {
                if (tab != ShellTab.RECORDINGS) nav.replace(Route.Recordings(playlist))
            }
            RailIcon(Icons.Outlined.Download, "Downloads", tab == ShellTab.DOWNLOADS) {
                if (tab != ShellTab.DOWNLOADS) nav.replace(Route.Downloads(playlist))
            }
            if (onRefresh != null) RailIcon(Icons.Outlined.Refresh, "Update list", false, onClick = onRefresh)
            Spacer(Modifier.height(10.dp))
            RailIcon(Icons.Outlined.AccountCircle, "Playlists", false) { nav.push(Route.Home) }
            RailIcon(Icons.Outlined.Settings, "Settings", false) { nav.push(Route.Settings) }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                Clock()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun RailIcon(icon: ImageVector, label: String, selected: Boolean, tint: Color? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        selected = selected,
        shape = RoundedCornerShape(12.dp),
        padding = PaddingValues(8.dp),
    ) {
        Icon(icon, label, modifier = Modifier.size(22.dp), tint = if (it) VipColors.OnAccent else if (selected) Color.White else tint ?: VipColors.TextDim)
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
    Text(value.first, fontSize = 14.sp, color = VipColors.Text)
    Spacer(Modifier.width(12.dp))
    Text(value.second, fontSize = 18.sp, fontWeight = FontWeight.Bold)
}

/** Rounded translucent column on the purple background. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(PanelColor, RoundedCornerShape(14.dp))) { content() }
}
