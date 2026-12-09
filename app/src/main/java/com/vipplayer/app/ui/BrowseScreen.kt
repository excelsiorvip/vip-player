package com.vipplayer.app.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.vipplayer.app.Nav
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.Route
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.ChannelData
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.PlaylistType
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import kotlinx.coroutines.CancellationException

private const val ALL = "\u0000all"
private const val FAV = "\u0000fav"
private const val RECENT = "\u0000recent"
private const val NEW = "\u0000new"

/** How many titles "Recently added" shows. */
private const val NEW_MAX = 300

@Composable
fun BrowseScreen(playlist: Playlist, section: Section, nav: Nav) {
    val ctx = LocalContext.current
    var data by remember { mutableStateOf(Store.cached(playlist.id, section)) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    // Updated in the background (automatic update): show the new list in place.
    val listsVersion by Store.listsVersion.collectAsState()
    LaunchedEffect(listsVersion) {
        val fresh = Store.cached(playlist.id, section) ?: return@LaunchedEffect
        if (data != null && fresh !== data) data = fresh
    }
    LaunchedEffect(reload) {
        if (data != null && reload == 0) return@LaunchedEffect
        error = null
        if (reload > 0) data = null
        try {
            data = Store.load(playlist, section, refresh = reload > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    val wideAtStart = LocalConfiguration.current.screenWidthDp >= 720
    // Wide screens reopen on the last category used.
    var category by rememberSaveable {
        mutableStateOf(if (wideAtStart) Store.lastCategory(playlist.id, section) else null)
    }
    var hidden by remember { mutableStateOf(Store.hiddenCategories(playlist.id, section)) }
    var locked by remember { mutableStateOf(Store.lockedCategories(playlist.id, section)) }
    var askPinFor by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    fun isLockedNow(c: String) = c in locked && "${playlist.id}|${section.name}|$c" !in Store.unlockedThisSession
    fun pick(c: String) {
        if (isLockedNow(c)) {
            askPinFor = c
            return
        }
        category = c
        Store.setLastCategory(playlist.id, section, c)
    }
    // Hidden and still-locked categories are also left out of All / Favorites / Recent.
    val excluded = remember(hidden, locked, askPinFor) { hidden + locked.filter { isLockedNow(it) } }
    var query by rememberSaveable { mutableStateOf("") }
    var favs by remember { mutableStateOf(Store.favorites(playlist.id)) }
    var recent by remember { mutableStateOf(Store.recent(playlist.id)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        favs = Store.favorites(playlist.id)
        recent = Store.recent(playlist.id)
    }
    val wide = LocalConfiguration.current.screenWidthDp >= 720
    // Moving the remote over categories previews them, after a short pause so
    // that holding the key down stays smooth.
    var previewCat by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(previewCat) {
        val c = previewCat ?: return@LaunchedEffect
        delay(180)
        if (!isLockedNow(c)) category = c
    }
    BackHandler(enabled = !wide && category != null) {
        category = null
        query = ""
    }

    fun label(c: String) = when (c) {
        ALL -> if (section == Section.LIVE) "All channels" else "All ${section.label.lowercase()}"
        FAV -> "Favorites"
        RECENT -> if (section == Section.LIVE) "Recently watched" else "Continue watching"
        NEW -> "Recently added"
        else -> c
    }

    // Back from a movie, a series or the player: the remote lands on the same poster again.
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }

    fun open(list: List<Channel>, i: Int) {
        val ch = list[i]
        lastOpened = ch.url
        if (ch.isSeriesRef) {
            nav.push(Route.Series(playlist, ch))
        } else if (section == Section.MOVIES && playlist.type == PlaylistType.XTREAM) {
            nav.push(Route.Movie(playlist, ch))
        } else {
            PlayerQueue.set(playlist.id, list, i, live = section == Section.LIVE)
            com.vipplayer.app.PlayerLauncher.start(ctx)
        }
    }

    fun toggleFav(ch: Channel) {
        val added = Store.toggleFavorite(playlist.id, ch.url)
        favs = Store.favorites(playlist.id)
        Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (added) "Added to favorites" else "Removed from favorites"), Toast.LENGTH_SHORT).show()
    }

    // On wide screens Movies and Series use the same frame as Live (sidebar, clock).
    val framed = wide && section != Section.LIVE
    val body: @Composable () -> Unit = { Column(Modifier.fillMaxSize()) {
        val cat = category
        if (!framed) {
            TopBar(if (!wide && cat != null) label(cat) else "${playlist.name} · ${section.label}") {
                FocusBox(onClick = { reload++ }, padding = PaddingValues(8.dp)) {
                    Icon(Icons.Filled.Refresh, "Update")
                }
            }
        }
        val d = data
        val err = error
        when {
            err != null -> ErrorView(err) { reload++ }
            d == null -> Loading()
            wide -> Row(Modifier.fillMaxSize()) {
                CategoryPane(
                    d, cat ?: ALL, ::label, favs.size, recent.size,
                    hidden = hidden,
                    locked = locked,
                    onPick = { pick(it) },
                    onLongPick = { menuFor = it },
                    onPreview = { previewCat = it },
                    autoFocus = lastOpened == null,
                    modifier = Modifier.width(if (section == Section.LIVE) 300.dp else 220.dp).fillMaxHeight(),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(VipColors.SurfaceHigh))
                ItemsPane(d, section, cat ?: ALL, query, { query = it }, favs, recent, ::open, ::toggleFav, Modifier.weight(1f), playlist.id, excluded, lastOpened)
            }
            cat == null -> CategoryPane(
                d, null, ::label, favs.size, recent.size,
                hidden = hidden,
                locked = locked,
                onPick = { pick(it) },
                onLongPick = { menuFor = it },
                onPreview = null,
                modifier = Modifier.fillMaxSize(),
            )
            else -> ItemsPane(d, section, cat, query, { query = it }, favs, recent, ::open, ::toggleFav, Modifier.fillMaxSize(), playlist.id, excluded, lastOpened)
        }
    } }
    if (framed) {
        Shell(
            playlist, nav,
            if (section == Section.MOVIES) ShellTab.MOVIES else ShellTab.SERIES,
            section.label,
            onRefresh = { reload++ },
            content = body,
        )
    } else {
        body()
    }
    CategoryDialogsShared(
        playlist.id, section, askPinFor, menuFor, locked,
        onUnlocked = { c ->
            askPinFor = null
            category = c
            Store.setLastCategory(playlist.id, section, c)
        },
        onChanged = {
            hidden = Store.hiddenCategories(playlist.id, section)
            locked = Store.lockedCategories(playlist.id, section)
        },
        close = {
            askPinFor = null
            menuFor = null
        },
    )
}

@Composable
internal fun CategoryDialogsShared(
    playlistId: String,
    section: Section,
    askPinFor: String?,
    menuFor: String?,
    locked: Set<String>,
    onUnlocked: (String) -> Unit,
    onChanged: () -> Unit,
    close: () -> Unit,
    pinTitle: (String) -> String = { "\"$it\" is locked. Enter your PIN" },
) {
    val ctx = LocalContext.current
    askPinFor?.let { c ->
        PinDialog(pinTitle(c), close) { pin ->
            if (Store.checkPin(pin)) {
                Store.unlockedThisSession.add("$playlistId|${section.name}|$c")
                onUnlocked(c)
                null
            } else {
                "Wrong PIN"
            }
        }
    }
    menuFor?.let { c ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = close,
            containerColor = VipColors.Surface,
            confirmButton = {},
            title = { Text(c) },
            text = {
                val first = remember { FocusRequester() }
                AutoFocus(first)
                Column {
                    FocusBox(
                        onClick = {
                            Store.toggleHidden(playlistId, section, c)
                            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Hidden. Show it again from Settings."), Toast.LENGTH_SHORT).show()
                            onChanged()
                            close()
                        },
                        focusRequester = first,
                        modifier = Modifier.fillMaxWidth(),
                        padding = PaddingValues(14.dp),
                    ) { Text("Hide this category") }
                    FocusBox(
                        onClick = {
                            if (!Store.hasPin) {
                                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Set a parental PIN in Settings first"), Toast.LENGTH_LONG).show()
                            } else {
                                val nowLocked = Store.toggleLocked(playlistId, section, c)
                                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (nowLocked) "Locked with your PIN" else "Unlocked"), Toast.LENGTH_SHORT).show()
                                onChanged()
                            }
                            close()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        padding = PaddingValues(14.dp),
                    ) { Text(if (c in locked) "Remove PIN lock" else "Lock with PIN") }
                    // Arrange the categories: the order is kept per playlist.
                    for ((label, delta) in listOf("Move up" to -1, "Move down" to 1, "Move to the top" to 0)) {
                        FocusBox(
                            onClick = {
                                Store.moveCategory(playlistId, section, c, delta)
                                onChanged()
                                if (delta == 0) close()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            padding = PaddingValues(14.dp),
                        ) { Text(label) }
                    }
                    if (Store.categoryOrder(playlistId, section).isNotEmpty()) {
                        FocusBox(
                            onClick = {
                                Store.resetCategoryOrder(playlistId, section)
                                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Categories are back in the provider's order"), Toast.LENGTH_SHORT).show()
                                onChanged()
                                close()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            padding = PaddingValues(14.dp),
                        ) { Text("Original order") }
                    }
                }
            },
        )
    }
}

@Composable
private fun ErrorView(message: String, retry: () -> Unit) {
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.ErrorOutline, null, tint = VipColors.TextDim, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text("Could not load: $message", textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        FocusBox(onClick = retry, focusRequester = focus, background = VipColors.SurfaceHigh) { Text("Try again") }
    }
}

@Composable
private fun CategoryPane(
    d: ChannelData,
    selected: String?,
    label: (String) -> String,
    favCount: Int,
    recentCount: Int,
    hidden: Set<String>,
    locked: Set<String>,
    onPick: (String) -> Unit,
    onLongPick: (String) -> Unit,
    onPreview: ((String) -> Unit)?,
    modifier: Modifier,
    autoFocus: Boolean = true,
) {
    // "Recently added" when the provider dates its movies and series.
    val hasDates = remember(d) { d.channels.any { it.added > 0 } }
    val cats = remember(d, hidden) {
        (if (hasDates) listOf(NEW, ALL, FAV, RECENT) else listOf(ALL, FAV, RECENT)) + d.groups.filter { it !in hidden }
    }
    val first = remember { FocusRequester() }
    if (autoFocus) AutoFocus(first)
    LazyColumn(modifier, contentPadding = PaddingValues(8.dp)) {
        itemsIndexed(cats, key = { _, c -> c }) { i, c ->
            FocusBox(
                onClick = { onPick(c) },
                onLongClick = if (c.startsWith("\u0000")) null else ({ onLongPick(c) }),
                onFocused = onPreview?.let { f -> { f(c) } },
                selected = c == selected,
                focusRequester = if (i == 0) first else null,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (c == FAV) Icon(Icons.Filled.Star, null, Modifier.size(18.dp).padding(end = 2.dp))
                    if (c == RECENT) Icon(Icons.Filled.History, null, Modifier.size(18.dp).padding(end = 2.dp))
                    if (c == NEW) Icon(Icons.Filled.NewReleases, null, Modifier.size(18.dp).padding(end = 2.dp))
                    if (c == FAV || c == RECENT || c == NEW) Spacer(Modifier.width(8.dp))
                    if (c in locked) Icon(Icons.Filled.Lock, "Locked", Modifier.size(16.dp).padding(end = 4.dp))
                    Text(label(c), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    val n = when (c) {
                        ALL -> d.channels.size
                        FAV -> favCount
                        RECENT -> recentCount
                        NEW -> minOf(NEW_MAX, d.channels.count { it.added > 0 })
                        else -> d.byGroup[c]?.size ?: 0
                    }
                    Text("$n", fontSize = 12.sp, color = VipColors.TextDim)
                }
            }
        }
    }
}

@Composable
private fun ItemsPane(
    d: ChannelData,
    section: Section,
    cat: String,
    query: String,
    onQuery: (String) -> Unit,
    favs: Set<String>,
    recent: List<String>,
    open: (List<Channel>, Int) -> Unit,
    toggleFav: (Channel) -> Unit,
    modifier: Modifier,
    playlistId: String,
    excluded: Set<String>,
    focusUrl: String? = null,
) {
    // Plain categories are shown instantly (no copying). Search, Favorites and
    // Recent are computed off the screen thread; typing is debounced.
    val q = query.trim().lowercase()
    val direct: List<Channel>? = if (q.isEmpty() && cat != FAV && cat != RECENT && cat != NEW && (cat != ALL || excluded.isEmpty())) {
        if (cat == ALL) d.channels else d.byGroup[cat] ?: emptyList()
    } else {
        null
    }
    var computed by remember { mutableStateOf<List<Channel>>(emptyList()) }
    LaunchedEffect(d, cat, q, favs, recent, excluded) {
        if (direct != null) return@LaunchedEffect
        if (q.isNotEmpty()) delay(250)
        computed = withContext(Dispatchers.Default) {
            val all = if (excluded.isEmpty()) d.channels else d.channels.filter { it.group !in excluded }
            val base = when (cat) {
                ALL -> all
                FAV -> all.filter { it.url in favs }
                NEW -> all.filter { it.added > 0 }.sortedByDescending { it.added }.take(NEW_MAX)
                RECENT -> {
                    val byUrl = HashMap<String, Channel>(d.channels.size * 2)
                    for (c in all) byUrl.putIfAbsent(c.url, c)
                    val list = recent.mapNotNull { byUrl[it] }
                    // Continue watching for movies: hide the ones already finished.
                    if (section == Section.MOVIES) {
                        list.filter { Store.progress(playlistId, it.url)?.watched != true }
                    } else {
                        list
                    }
                }
                else -> d.byGroup[cat] ?: emptyList()
            }
            if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
        }
    }
    val items = direct ?: computed
    val back = remember { FocusRequester() }
    val hasBack = focusUrl != null && items.any { it.url == focusUrl }
    if (hasBack) AutoFocus(back, focusUrl)
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val posterW = with(density) { 140.dp.roundToPx() }
    val posterH = posterW * 3 / 2
    Column(modifier) {
        TvTextField(
            query, onQuery, "Search",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            leadingIcon = { Icon(Icons.Filled.Search, null) },
        )
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing here", color = VipColors.TextDim)
            }
        } else key(cat) {
            if (section == Section.LIVE) {
                LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(8.dp)) {
                    itemsIndexed(items, contentType = { _, _ -> "channel" }) { i, ch ->
                        FocusBox(
                            onClick = { open(items, i) },
                            onLongClick = { toggleFav(ch) },
                            focusRequester = if (hasBack && ch.url == focusUrl) back else null,
                            padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().height(60.dp).padding(vertical = 2.dp),
                        ) {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${i + 1}", fontSize = 12.sp, color = VipColors.TextDim, modifier = Modifier.width(44.dp))
                                Logo(ch.logo, ch.name, 40.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (ch.url in favs) Icon(Icons.Filled.Star, null, tint = VipColors.Accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            } else {
                // 5 posters per row (4 on narrow panes).
                val cols = if (LocalConfiguration.current.screenWidthDp < 640) 4 else 5
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = rememberLazyGridState(),
                    contentPadding = PaddingValues(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(items, contentType = { _, _ -> "poster" }) { i, ch ->
                        FocusBox(
                            onClick = { open(items, i) },
                            onLongClick = { toggleFav(ch) },
                            focusRequester = if (hasBack && ch.url == focusUrl) back else null,
                            zoom = true,
                            padding = PaddingValues(4.dp),
                        ) {
                            Column {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(VipColors.SurfaceHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        ch.name,
                                        fontSize = 12.sp,
                                        color = VipColors.TextDim,
                                        textAlign = TextAlign.Center,
                                        maxLines = 4,
                                        modifier = Modifier.padding(8.dp),
                                    )
                                    if (ch.logo.startsWith("http")) {
                                        val request = remember(ch.logo) {
                                            ImageRequest.Builder(ctx).data(ch.logo).size(posterW, posterH).crossfade(false).build()
                                        }
                                        AsyncImage(
                                            model = request,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (ch.url in favs) {
                                        Icon(
                                            Icons.Filled.Star, null, tint = VipColors.Accent,
                                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp),
                                        )
                                    }
                                    if (!ch.isSeriesRef) {
                                        ProgressMark(Store.progress(playlistId, ch.url), Modifier.align(Alignment.BottomCenter))
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(ch.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
