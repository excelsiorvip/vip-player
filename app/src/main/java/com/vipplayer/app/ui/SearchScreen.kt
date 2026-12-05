package com.vipplayer.app.ui

import androidx.compose.material.icons.filled.Mic
import android.speech.RecognizerIntent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.Intent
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.Route
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.PlaylistType
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val MAX_PER_SECTION = 150

private sealed interface Row2 {
    data class Header(val section: Section, val total: Int) : Row2
    data class Item(val section: Section, val channel: Channel, val list: List<Channel>, val index: Int) : Row2
}

/** One search box across Live TV, Movies and Series of a playlist. */
@Composable
fun SearchScreen(playlist: Playlist, nav: Nav, initial: String = "") {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf(initial) }
    var rows by remember { mutableStateOf<List<Row2>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    AutoFocus(focus)

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            rows = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        searching = true
        rows = withContext(Dispatchers.Default) {
            val out = ArrayList<Row2>()
            for (s in Section.entries) {
                // Uses lists already saved on the device; nothing is downloaded here.
                val d = Store.cached(playlist.id, s)
                    ?: runCatching { if (Store.hasCache(playlist.id, s)) Store.load(playlist, s) else null }.getOrNull()
                    ?: continue
                // Any word order, accents ignored, small typos accepted; best matches first.
                val hits = com.vipplayer.app.data.Fuzzy.search(d.channels, q) { it.name }
                if (hits.isEmpty()) continue
                out.add(Row2.Header(s, hits.size))
                val shown = hits.take(MAX_PER_SECTION)
                shown.forEachIndexed { i, c -> out.add(Row2.Item(s, c, shown, i)) }
            }
            out
        }
        searching = false
    }

    fun open(r: Row2.Item) {
        when {
            r.channel.isSeriesRef -> nav.push(Route.Series(playlist, r.channel))
            r.section == Section.MOVIES && playlist.type == PlaylistType.XTREAM -> nav.push(Route.Movie(playlist, r.channel))
            else -> {
                PlayerQueue.set(playlist.id, r.list, r.index, live = r.section == Section.LIVE)
                com.vipplayer.app.PlayerLauncher.start(ctx)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Search · ${playlist.name}")
        // Voice search with the remote's or phone's speech recognizer, when the device has one.
        val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it }
        }
        val voiceIntent = remember {
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a channel, movie or series")
        }
        val canVoice = remember { voiceIntent.resolveActivity(ctx.packageManager) != null }
        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TvTextField(
                query, { query = it }, "Channels, movies, series",
                modifier = Modifier.weight(1f).focusRequester(focus),
                leadingIcon = { Icon(Icons.Filled.Search, null) },
            )
            if (canVoice) {
                Spacer(Modifier.width(10.dp))
                FocusBox(onClick = { runCatching { voice.launch(voiceIntent) } }, shape = androidx.compose.foundation.shape.CircleShape, padding = PaddingValues(12.dp)) { f ->
                    Icon(Icons.Filled.Mic, "Voice search", tint = if (f) VipColors.OnAccent else VipColors.Accent)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            query.trim().length < 2 -> Hint("Type at least 2 letters")
            searching && rows.isEmpty() -> Loading()
            rows.isEmpty() -> Hint("No results")
            else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                itemsIndexed(rows, contentType = { _, r -> if (r is Row2.Header) "h" else "i" }) { _, r ->
                    when (r) {
                        is Row2.Header -> Text(
                            "${r.section.label} · ${r.total}" + if (r.total > MAX_PER_SECTION) " (first $MAX_PER_SECTION)" else "",
                            color = VipColors.Accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp),
                        )
                        is Row2.Item -> FocusBox(
                            onClick = { open(r) },
                            padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().height(58.dp).padding(vertical = 2.dp),
                        ) {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Logo(r.channel.logo, r.channel.name, 40.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(r.channel.group, maxLines = 1, fontSize = 12.sp, color = VipColors.TextDim)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = VipColors.TextDim, modifier = Modifier.padding(24.dp))
}
