package com.vipplayer.app.ui

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.SeriesDetails
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.trailerUrl
import kotlinx.coroutines.CancellationException

/** Series details on top, seasons in a row, episodes below with watched marks. */
@Composable
fun SeriesScreen(playlist: Playlist, series: Channel, nav: com.vipplayer.app.Nav) {
    var showCast by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var details by remember { mutableStateOf<SeriesDetails?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(series.url) {
        Store.addRecent(playlist.id, series.url) // shows up in "Continue watching"
        try {
            details = Store.series(playlist, series.url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Column(Modifier.fillMaxSize()) {
        TopBar(series.name)
        val d = details
        val err = error
        when {
            err != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Could not load episodes: $err")
            }
            d == null -> Loading()
            d.seasons.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No episodes", color = VipColors.TextDim)
            }
            else -> {
                val s = d.seasons
                // Open on the season of the last episode watched, if any.
                val sel = if (selected >= 0) {
                    selected.coerceIn(0, s.lastIndex)
                } else {
                    remember(d) {
                        val last = s.indices.lastOrNull { si ->
                            s[si].episodes.any { Store.progress(playlist.id, it.url) != null }
                        }
                        last ?: 0
                    }
                }
                if (wide && (d.info.plot.isNotEmpty() || metaLine(d.info).isNotEmpty())) {
                    Row(Modifier.padding(horizontal = 20.dp)) {
                        PosterImage(d.info.poster.ifEmpty { series.logo }, 90.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            val meta = metaLine(d.info)
                            if (meta.isNotEmpty()) Text(meta, color = VipColors.TextDim, fontSize = 13.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(d.info.plot, maxLines = 4, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        }
                        trailerUrl(d.info.trailer)?.let { t ->
                            Spacer(Modifier.width(12.dp))
                            TrailerButton(t)
                        }
                        Spacer(Modifier.width(8.dp))
                        ActionButton(androidx.compose.material.icons.Icons.Filled.People, "Cast", { showCast = true })
                    }
                    if (showCast) {
                        CastDialog(playlist, true, series.name, d.info, nav) { showCast = false }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                val first = remember { FocusRequester() }
                AutoFocus(first)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(s) { i, season ->
                        FocusBox(
                            onClick = { selected = i },
                            onFocused = { selected = i },
                            selected = i == sel,
                            focusRequester = if (i == sel) first else null,
                            background = VipColors.Surface,
                        ) { Text(season.name, fontWeight = FontWeight.SemiBold) }
                    }
                }
                val eps = s[sel].episodes
                val downloads by com.vipplayer.app.background.Downloads.list.collectAsState()
                Text(
                    "Long-press an episode to download it",
                    fontSize = 12.sp,
                    color = VipColors.TextDim,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                LazyColumn(contentPadding = PaddingValues(8.dp)) {
                    itemsIndexed(eps) { i, ep ->
                        val prog = remember(ep.url, tick) { Store.progress(playlist.id, ep.url) }
                        FocusBox(
                            onClick = {
                                PlayerQueue.set(playlist.id, eps, i, live = false, autoNext = true)
                                com.vipplayer.app.PlayerLauncher.start(ctx)
                            },
                            // Long press: download the episode to watch without internet.
                            onLongClick = { startDownload(ctx, playlist.id, ep.copy(name = "${series.name} · ${ep.name}")) },
                            padding = PaddingValues(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box {
                                    Logo(ep.logo, ep.name, 52.dp)
                                    ProgressMark(prog, Modifier.align(Alignment.BottomCenter).width(52.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(ep.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                val dl = downloads.firstOrNull { it.channel.url == ep.url }
                                if (dl != null) {
                                    Text(downloadLabel(ep.url, downloads), fontSize = 12.sp, color = VipColors.TextDim)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Icon(Icons.Filled.PlayArrow, null)
                            }
                        }
                    }
                }
            }
        }
    }
}
