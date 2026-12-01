package com.vipplayer.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.MediaInfo
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.trailerUrl
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage

/** Movie details: poster, plot, rating, year, genre, and Play / Resume. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieScreen(playlist: Playlist, movie: Channel) {
    val ctx = LocalContext.current
    var info by remember { mutableStateOf(MediaInfo()) }
    LaunchedEffect(movie.url) { info = runCatching { Store.movieInfo(playlist, movie) }.getOrDefault(MediaInfo()) }
    var progress by remember { mutableStateOf(Store.progress(playlist.id, movie.url)) }
    var fav by remember { mutableStateOf(movie.url in Store.favorites(playlist.id)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        progress = Store.progress(playlist.id, movie.url)
        fav = movie.url in Store.favorites(playlist.id)
    }
    val first = remember { FocusRequester() }
    AutoFocus(first)
    val wide = LocalConfiguration.current.screenWidthDp >= 600

    fun play(fromStart: Boolean) {
        PlayerQueue.set(playlist.id, listOf(movie), 0, live = false, fromStart = fromStart)
        com.vipplayer.app.PlayerLauncher.start(ctx)
    }

    val details: @Composable () -> Unit = {
        Column {
            Text(movie.name, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            val meta = metaLine(info)
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(meta, color = VipColors.TextDim)
            }
            Spacer(Modifier.height(18.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val p = progress
                if (p != null && p.inProgress) {
                    ActionButton(Icons.Filled.PlayArrow, "Resume", { play(false) }, first, primary = true)
                    ActionButton(Icons.Filled.Replay, "Play from start", { play(true) })
                } else {
                    ActionButton(Icons.Filled.PlayArrow, "Play", { play(true) }, first, primary = true)
                }
                trailerUrl(info.trailer)?.let { TrailerButton(it) }
                ActionButton(
                    if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                    if (fav) "In favorites" else "Add to favorites",
                    { fav = Store.toggleFavorite(playlist.id, movie.url) },
                )
            }
            progress?.takeIf { it.inProgress || it.watched }?.let {
                Spacer(Modifier.height(10.dp))
                ProgressMark(it, Modifier.width(260.dp))
            }
            if (info.plot.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Text(info.plot, lineHeight = 22.sp)
            }
            if (info.director.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("Director: ${info.director}", color = VipColors.TextDim, fontSize = 13.sp)
            }
            if (info.cast.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("Cast", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    info.cast.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(12).forEach { name ->
                        Text(
                            name,
                            fontSize = 13.sp,
                            modifier = Modifier.background(PanelColor, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }

    val poster = info.poster.ifEmpty { movie.logo }
    // The provider's backdrop, dimmed behind the details.
    if (info.backdrop.startsWith("http")) {
        AsyncImage(
            model = info.backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.35f,
            modifier = Modifier.fillMaxSize(),
        )
        // Dark scrim so the text stays readable on bright pictures.
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(androidx.compose.ui.graphics.Color(0xE6000000), androidx.compose.ui.graphics.Color(0x99000000)),
                ),
            ),
        )
    }
    if (wide) {
        Row(Modifier.fillMaxSize().padding(28.dp)) {
            PosterImage(poster, 220.dp)
            Spacer(Modifier.width(28.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { details() }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            PosterImage(poster, 160.dp)
            Spacer(Modifier.height(16.dp))
            details()
        }
    }
}
