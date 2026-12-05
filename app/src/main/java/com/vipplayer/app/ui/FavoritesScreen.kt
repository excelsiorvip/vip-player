package com.vipplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.vipplayer.app.Nav
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.Route
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.PlaylistType
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Favorites from Live TV, Movies and Series on one page. */
@Composable
fun FavoritesScreen(playlist: Playlist, nav: Nav) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var favs by remember { mutableStateOf(Store.favorites(playlist.id)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { favs = Store.favorites(playlist.id) }
    var lists by remember { mutableStateOf<Map<Section, List<Channel>>?>(null) }
    LaunchedEffect(favs) {
        val out = LinkedHashMap<Section, List<Channel>>()
        for (s in Section.entries) {
            val d = runCatching { Store.load(playlist, s) }.getOrNull() ?: continue
            out[s] = withContext(Dispatchers.Default) {
                val seen = HashSet<String>()
                d.channels.filter { it.url in favs && seen.add(it.url) }
            }
        }
        lists = out
    }
    val first = remember { FocusRequester() }

    fun open(s: Section, list: List<Channel>, i: Int) {
        val ch = list[i]
        when {
            ch.isSeriesRef -> nav.push(Route.Series(playlist, ch))
            s == Section.MOVIES && playlist.type == PlaylistType.XTREAM -> nav.push(Route.Movie(playlist, ch))
            else -> {
                PlayerQueue.set(playlist.id, list, i, live = s == Section.LIVE)
                com.vipplayer.app.PlayerLauncher.start(ctx)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Favorites")
        val l = lists
        when {
            l == null -> Loading()
            l.values.all { it.isEmpty() } -> Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No favorites yet.\nLong-press (or press Menu on) a channel, movie or series to add it.",
                    color = VipColors.TextDim,
                    textAlign = TextAlign.Center,
                )
            }
            else -> {
                AutoFocus(first)
                var firstUsed = false
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    for ((s, list) in l) {
                        if (list.isEmpty()) continue
                        val focusHere = if (!firstUsed) first else null
                        firstUsed = true
                        Text("${s.label}  ·  ${list.size}", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 20.dp)) {
                            itemsIndexed(list) { i, ch ->
                                val live = s == Section.LIVE
                                FocusBox(
                                    onClick = { open(s, list, i) },
                                    zoom = true,
                                    onLongClick = {
                                        Store.toggleFavorite(playlist.id, ch.url)
                                        favs = Store.favorites(playlist.id)
                                    },
                                    focusRequester = if (i == 0) focusHere else null,
                                    padding = PaddingValues(6.dp),
                                    modifier = Modifier.width(if (live) 150.dp else 120.dp),
                                ) {
                                    Column {
                                        Box(
                                            Modifier.fillMaxWidth().aspectRatio(if (live) 16f / 10f else 2f / 3f)
                                                .clip(RoundedCornerShape(10.dp)).background(VipColors.SurfaceHigh),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(ch.name, fontSize = 12.sp, color = VipColors.TextDim, textAlign = TextAlign.Center, maxLines = 3, modifier = Modifier.padding(6.dp))
                                            if (ch.logo.startsWith("http")) {
                                                AsyncImage(
                                                    model = ch.logo,
                                                    contentDescription = null,
                                                    contentScale = if (live) ContentScale.Fit else ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize().padding(if (live) 12.dp else 0.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(ch.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}
