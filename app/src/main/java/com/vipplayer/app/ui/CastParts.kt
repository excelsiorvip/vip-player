package com.vipplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.CastMember
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.MediaInfo
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.Tmdb
import com.vipplayer.app.data.matchCredits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loads the cast from TMDB (cached). Null while loading; empty when not found. */
@Composable
fun rememberCast(tv: Boolean, title: String, info: MediaInfo, ready: Boolean): Pair<List<CastMember>?, String?> {
    var cast by remember(title) { mutableStateOf<List<CastMember>?>(null) }
    var error by remember(title) { mutableStateOf<String?>(null) }
    LaunchedEffect(title, ready, info.tmdbId) {
        if (!ready || !Tmdb.enabled) return@LaunchedEffect
        try {
            cast = withContext(Dispatchers.IO) { Tmdb.cast(tv, info.tmdbId, title, info.year) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
            cast = emptyList()
        }
    }
    return cast to error
}

/**
 * Cast row: actor photos from TMDB when a key is set in Settings (select one
 * to see their other titles in the playlist), otherwise the provider's names.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CastSection(playlist: Playlist, tv: Boolean, title: String, info: MediaInfo, ready: Boolean, nav: Nav) {
    val (cast, error) = rememberCast(tv, title, info, ready)
    if (Tmdb.enabled && !cast.isNullOrEmpty()) {
        Text("Cast", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(cast) { m -> ActorTile(m) { nav.push(Route.Actor(playlist, tv, m)) } }
        }
        return
    }
    val names = info.cast.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(12)
    if (names.isEmpty() && error == null) return
    Text("Cast", fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEach { name ->
            Text(
                name,
                fontSize = 13.sp,
                modifier = Modifier.background(PanelColor, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
    val hint = when {
        error != null -> error
        !Tmdb.enabled -> "Add a TMDB key in Settings to see actor photos and their other titles."
        else -> null
    }
    if (hint != null) {
        Spacer(Modifier.height(6.dp))
        Text(hint, fontSize = 12.sp, color = VipColors.TextDim)
    }
}

@Composable
fun ActorTile(m: CastMember, focus: FocusRequester? = null, onClick: () -> Unit) {
    FocusBox(onClick = onClick, focusRequester = focus, padding = PaddingValues(6.dp), modifier = Modifier.width(100.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            ActorPhoto(m, 76)
            Spacer(Modifier.height(6.dp))
            Text(m.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            if (m.character.isNotEmpty()) {
                Text(m.character, fontSize = 11.sp, color = VipColors.TextDim, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ActorPhoto(m: CastMember, sizeDp: Int) {
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape).background(VipColors.SurfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            m.name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""),
            color = VipColors.TextDim,
            fontWeight = FontWeight.Bold,
        )
        if (m.photo.isNotEmpty()) {
            AsyncImage(model = m.photo, contentDescription = m.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Cast in a dialog (series page, where the episode list needs the room). */
@Composable
fun CastDialog(playlist: Playlist, tv: Boolean, title: String, info: MediaInfo, nav: Nav, onDismiss: () -> Unit) {
    val (cast, error) = rememberCast(tv, title, info, true)
    val first = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VipColors.Surface,
        confirmButton = {},
        title = { Text("Cast") },
        text = {
            when {
                !Tmdb.enabled -> Text(info.cast.ifEmpty { "No cast information." } + "\n\nAdd a TMDB key in Settings to see actor photos and their other titles.")
                error != null -> Text(error)
                cast == null -> Text("Loading…")
                cast.isEmpty() -> Text(info.cast.ifEmpty { "No cast information." })
                else -> {
                    AutoFocus(first)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(cast.size) { i ->
                            ActorTile(cast[i], if (i == 0) first else null) {
                                onDismiss()
                                nav.push(Route.Actor(playlist, tv, cast[i]))
                            }
                        }
                    }
                }
            }
        },
    )
}

/** An actor and every movie (or series) of theirs that is in the playlist. */
@Composable
fun ActorScreen(playlist: Playlist, tv: Boolean, person: CastMember, nav: Nav) {
    val section = if (tv) Section.SERIES else Section.MOVIES
    var found by remember { mutableStateOf<List<Channel>?>(null) }
    var total by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(person.id) {
        try {
            val data = Store.load(playlist, section)
            val credits = withContext(Dispatchers.IO) { Tmdb.credits(person.id, tv) }
            total = credits.size
            found = withContext(Dispatchers.Default) { matchCredits(data.channels, credits) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (LocalBack.current != null) {
                BackChip()
                Spacer(Modifier.width(18.dp))
            }
            ActorPhoto(person, 84)
            Spacer(Modifier.width(18.dp))
            Column {
                Text(person.name, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                val f = found
                Text(
                    when {
                        error != null -> "Could not load: $error"
                        f == null -> "Looking in your playlist…"
                        else -> "${f.size} ${if (tv) "series" else "movies"} in your playlist (of $total)"
                    },
                    color = VipColors.TextDim,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        val f = found
        if (f == null) {
            if (error == null) Loading()
        } else if (f.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("None of their ${if (tv) "series" else "movies"} are in this playlist.", color = VipColors.TextDim)
            }
        } else {
            AutoFocus(first)
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(f) { i, ch ->
                    FocusBox(
                        onClick = { nav.push(if (ch.isSeriesRef) Route.Series(playlist, ch) else Route.Movie(playlist, ch)) },
                        focusRequester = if (i == 0) first else null,
                        padding = PaddingValues(4.dp),
                    ) {
                        Column {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(VipColors.SurfaceHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(ch.name, fontSize = 12.sp, color = VipColors.TextDim, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
                                if (ch.logo.startsWith("http")) {
                                    AsyncImage(model = ch.logo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(ch.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.White)
                        }
                    }
                }
            }
        }
    }
}
