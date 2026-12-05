package com.vipplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One entry of the home "Continue watching" row. */
data class ContinueItem(val section: Section, val channel: Channel, val fraction: Float?)

/**
 * Builds the row from the playback history (newest first): unfinished movies with
 * their progress, series you were watching, and recently watched channels.
 */
suspend fun continueItems(playlist: Playlist, limit: Int = 24): List<ContinueItem> {
    val recent = Store.recent(playlist.id)
    if (recent.isEmpty()) return emptyList()
    val wanted = recent.toHashSet()
    val found = HashMap<String, ContinueItem>()
    for (s in Section.entries) {
        val d = try {
            if (Store.hasCache(playlist.id, s)) Store.load(playlist, s) else continue
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            continue
        }
        withContext(Dispatchers.Default) {
            for (c in d.channels) {
                if (c.url in wanted && !found.containsKey(c.url)) {
                    val p = if (s == Section.MOVIES) Store.progress(playlist.id, c.url) else null
                    if (p?.watched == true) continue
                    found[c.url] = ContinueItem(s, c, p?.takeIf { it.position > 0 }?.fraction)
                }
            }
        }
    }
    return recent.mapNotNull { found[it] }.take(limit)
}

/** Opens an entry: details page for movies and series, straight to the player for channels. */
fun openContinue(ctx: android.content.Context, playlist: Playlist, nav: Nav, items: List<ContinueItem>, i: Int) {
    val it = items[i]
    when {
        it.channel.isSeriesRef -> nav.push(Route.Series(playlist, it.channel))
        it.section == Section.MOVIES && playlist.type == PlaylistType.XTREAM -> nav.push(Route.Movie(playlist, it.channel))
        else -> {
            val same = items.filter { x -> x.section == it.section }.map { x -> x.channel }
            PlayerQueue.set(playlist.id, same, same.indexOf(it.channel).coerceAtLeast(0), live = it.section == Section.LIVE)
            com.vipplayer.app.PlayerLauncher.start(ctx)
        }
    }
}

/** Horizontal row of history cards with a gold progress line. Shows nothing while history is empty. */
@Composable
fun rememberContinueItems(playlist: Playlist): List<ContinueItem> {
    var items by remember { mutableStateOf<List<ContinueItem>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(playlist.id, tick) { items = runCatching { continueItems(playlist) }.getOrDefault(items) }
    return items
}

@Composable
fun ContinueWatchingRow(playlist: Playlist, nav: Nav, items: List<ContinueItem>, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    if (items.isEmpty()) return
    Column(modifier) {
        Text("Continue watching", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 20.dp)) {
            itemsIndexed(items, key = { _, x -> x.channel.url }) { i, x ->
                val live = x.section == Section.LIVE
                FocusBox(
                    onClick = { openContinue(ctx, playlist, nav, items, i) },
                    zoom = true,
                    padding = PaddingValues(5.dp),
                    modifier = Modifier.width(if (live) 190.dp else 112.dp),
                ) { focused ->
                    Column {
                        Box(
                            Modifier.fillMaxWidth().height(if (live) 107.dp else 160.dp)
                                .clip(RoundedCornerShape(10.dp)).background(Color(0xFF15130E)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(x.channel.name, fontSize = 12.sp, color = VipColors.TextDim, textAlign = TextAlign.Center, maxLines = 3, modifier = Modifier.padding(6.dp))
                            if (x.channel.logo.startsWith("http")) {
                                AsyncImage(
                                    model = x.channel.logo,
                                    contentDescription = null,
                                    contentScale = if (live) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().padding(if (live) 16.dp else 0.dp),
                                )
                            }
                            val f = x.fraction
                            if (f != null) {
                                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x88000000))) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Brush.horizontalGradient(MetalGold)))
                                }
                            }
                            if (live) {
                                Text(
                                    "LIVE",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                        .background(Color(0xCCD32F2F), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            x.channel.name,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (focused) VipColors.OnAccent else Color.White,
                        )
                    }
                }
            }
        }
    }
}
