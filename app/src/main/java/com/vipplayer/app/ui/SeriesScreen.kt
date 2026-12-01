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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Season
import com.vipplayer.app.data.Store
import kotlinx.coroutines.CancellationException

/** Seasons across the top, episodes below. */
@Composable
fun SeriesScreen(playlist: Playlist, series: Channel) {
    val ctx = LocalContext.current
    var seasons by remember { mutableStateOf<List<Season>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(series.url) {
        try {
            seasons = Store.seasons(playlist, series.url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(series.name)
        val s = seasons
        val err = error
        when {
            err != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Could not load episodes: $err")
            }
            s == null -> Loading()
            s.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No episodes", color = VipColors.TextDim)
            }
            else -> {
                val sel = selected.coerceIn(0, s.lastIndex)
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
                            focusRequester = if (i == 0) first else null,
                            background = VipColors.Surface,
                        ) { Text(season.name) }
                    }
                }
                val eps = s[sel].episodes
                LazyColumn(contentPadding = PaddingValues(8.dp)) {
                    itemsIndexed(eps) { i, ep ->
                        FocusBox(
                            onClick = {
                                PlayerQueue.set(playlist.id, eps, i, live = false)
                                ctx.startActivity(Intent(ctx, PlayerActivity::class.java))
                            },
                            padding = PaddingValues(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Logo(ep.logo, ep.name, 52.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(ep.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Icon(Icons.Filled.PlayArrow, null)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
