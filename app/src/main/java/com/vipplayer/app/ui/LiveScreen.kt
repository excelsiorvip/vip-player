package com.vipplayer.app.ui

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.vipplayer.app.MultiScreenActivity
import com.vipplayer.app.Nav
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.LivePlayer
import com.vipplayer.app.PlayerFactory
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.Route
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.ChannelData
import com.vipplayer.app.data.EpgEntry
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.nowAndNext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val L_RECENT = "\u0000recent"
private const val L_ALL = "\u0000all"
private const val L_FAV = "\u0000fav"
private const val L_LOCK = "\u0000lock"

/**
 * Live TV on TVs, tablets and phones in landscape: categories, channels and
 * a live preview side by side. OK on a channel plays it in the preview; OK
 * again (or on the preview) opens it full screen.
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveScreen(playlist: Playlist, nav: Nav, sportsOnly: Boolean = false, radioOnly: Boolean = false) {
    // Sports: only the provider's sports categories. Radio: only radio stations.
    fun prep(cd: ChannelData?): ChannelData? = when {
        cd == null -> null
        sportsOnly -> ChannelData(cd.channels.filter { com.vipplayer.app.data.isSportsCategory(it.group) }).ordered(cd.groups)
        radioOnly -> ChannelData(cd.channels.filter { it.isRadio }).ordered(cd.groups)
        else -> cd
    }
    val filtered = sportsOnly || radioOnly
    val ctx = LocalContext.current
    val section = Section.LIVE
    var data by remember { mutableStateOf(prep(Store.cached(playlist.id, section))) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    // Updated in the background (automatic update): show the new list in place.
    val listsVersion by Store.listsVersion.collectAsState()
    var shownRaw by remember { mutableStateOf(Store.cached(playlist.id, section)) }
    LaunchedEffect(listsVersion) {
        val fresh = Store.cached(playlist.id, section) ?: return@LaunchedEffect
        if (data != null && fresh !== shownRaw) {
            shownRaw = fresh
            data = withContext(Dispatchers.Default) { prep(fresh) }
        }
    }
    LaunchedEffect(reload) {
        if (data != null && reload == 0) return@LaunchedEffect
        error = null
        if (reload > 0) data = null
        try {
            val raw = Store.load(playlist, section, refresh = reload > 0)
            shownRaw = raw
            data = prep(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }

    var category by rememberSaveable { mutableStateOf(if (filtered) L_ALL else Store.lastCategory(playlist.id, section) ?: L_ALL) }
    var catQuery by rememberSaveable { mutableStateOf("") }
    var chQuery by rememberSaveable { mutableStateOf("") }
    var hidden by remember { mutableStateOf(Store.hiddenCategories(playlist.id, section)) }
    var locked by remember { mutableStateOf(Store.lockedCategories(playlist.id, section)) }
    var unlockTick by remember { mutableIntStateOf(0) }
    var askPinFor by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var favs by remember { mutableStateOf(Store.favorites(playlist.id)) }
    var recent by remember { mutableStateOf(Store.recent(playlist.id)) }
    fun isLockedNow(c: String) = c in locked && "${playlist.id}|${section.name}|$c" !in Store.unlockedThisSession
    val excluded = remember(hidden, locked, unlockTick) { hidden + locked.filter { isLockedNow(it) } }

    fun pick(c: String) {
        val needsPin = if (c == L_LOCK) locked.any { isLockedNow(it) } else isLockedNow(c)
        if (needsPin) {
            askPinFor = c
            return
        }
        category = c
        chQuery = ""
        if (!filtered) Store.setLastCategory(playlist.id, section, c)
    }

    // ---- Preview player: one player, reused for every channel.
    // Shared with the full screen player, so going full screen does not reload.
    val player = remember { LivePlayer.obtain(ctx) }
    var bindTick by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var restart by remember { mutableIntStateOf(0) }
    var previewBuffering by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var forceHls by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                previewBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) previewError = null
            }

            override fun onPlayerError(error: PlaybackException) {
                if (LivePlayer.inFullscreen) return
                if (!forceHls && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                    forceHls = true
                } else {
                    previewError = "This channel is not playing right now"
                }
            }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            if (!LivePlayer.inFullscreen) LivePlayer.release()
        }
    }
    LaunchedEffect(playing?.url, restart, forceHls) {
        val ch = playing ?: return@LaunchedEffect
        if (LivePlayer.inFullscreen) return@LaunchedEffect
        // Already playing this channel (for example back from full screen): keep it.
        val st = player.playbackState
        if (LivePlayer.url == ch.url && LivePlayer.hls == forceHls && (st == Player.STATE_READY || st == Player.STATE_BUFFERING)) return@LaunchedEffect
        previewError = null
        LivePlayer.url = ch.url
        LivePlayer.hls = forceHls
        LivePlayer.channel = ch
        player.setMediaItem(PlayerFactory.item(ch.url, forceHls).build())
        player.prepare()
        player.playWhenReady = true
    }
    // Free the provider connection while the full screen player (or another app) is open.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!LivePlayer.inFullscreen) player.stop()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        favs = Store.favorites(playlist.id)
        recent = Store.recent(playlist.id)
        if (!LivePlayer.inPip) {
            val wasFull = LivePlayer.inFullscreen
            LivePlayer.inFullscreen = false
            if (wasFull) {
                LivePlayer.setFullQuality(false)
                // Channel changed in full screen: show that one, still without reloading.
                LivePlayer.channel?.let { if (it.url != playing?.url) playing = it }
                bindTick++
            }
            if (playing != null) restart++
        }
    }

    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    LaunchedEffect(playing?.url) {
        epg = emptyList()
        val ch = playing ?: return@LaunchedEffect
        delay(300)
        epg = Store.epg(playlist, ch)
    }

    fun toggleFav(ch: Channel) {
        val added = Store.toggleFavorite(playlist.id, ch.url)
        favs = Store.favorites(playlist.id)
        Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (added) "Added to favorites" else "Removed from favorites"), Toast.LENGTH_SHORT).show()
    }

    fun fullScreen(list: List<Channel>, ch: Channel) {
        val i = list.indexOfFirst { it.url == ch.url }.coerceAtLeast(0)
        if (LivePlayer.url == ch.url && !com.vipplayer.app.PlayerLauncher.usesExternal && !com.vipplayer.app.PlayerLauncher.usesVlc) LivePlayer.inFullscreen = true else player.stop()
        PlayerQueue.set(playlist.id, list.ifEmpty { listOf(ch) }, if (list.isEmpty()) 0 else i, live = true)
        com.vipplayer.app.PlayerLauncher.start(ctx)
    }

    // Channel numbers typed on the remote: after a short pause, that channel plays in the preview.
    var shownChannels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var numberEntry by remember { mutableStateOf("") }
    LaunchedEffect(numberEntry) {
        if (numberEntry.isEmpty()) return@LaunchedEffect
        delay(1_200)
        val n = numberEntry.toIntOrNull() ?: 0
        numberEntry = ""
        val ch = shownChannels.getOrNull(n - 1)
        if (ch == null) {
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("No channel $n in this list"), Toast.LENGTH_SHORT).show()
        } else {
            forceHls = false
            playing = ch
            Store.addRecent(playlist.id, ch.url)
        }
    }

    Shell(playlist, nav, ShellTab.LIVE, if (sportsOnly) "Sports" else if (radioOnly) "Radio" else "Live", onRefresh = { reload++ }) {
      Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            val digit = when (e.nativeKeyEvent.keyCode) {
                in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> e.nativeKeyEvent.keyCode - android.view.KeyEvent.KEYCODE_0
                in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> e.nativeKeyEvent.keyCode - android.view.KeyEvent.KEYCODE_NUMPAD_0
                else -> -1
            }
            if (digit < 0 || data == null) {
                false
            } else {
                if (e.type == KeyEventType.KeyDown && numberEntry.length < 5) numberEntry += digit
                true
            }
        },
      ) {
        val d = data
        val err = error
        when {
            err != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Could not load: $err", color = VipColors.Text)
            }
            d == null -> Loading()
            else -> {
                val channels = rememberChannels(d, category, chQuery, favs, recent, excluded, locked)
                androidx.compose.runtime.SideEffect { shownChannels = channels }
                Row(Modifier.fillMaxSize().padding(end = 12.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryColumn(
                        d, category, catQuery, { catQuery = it }, favs, recent, hidden, locked, excluded,
                        onPick = ::pick,
                        onLongPick = { if (!it.startsWith("\u0000")) menuFor = it },
                        modifier = Modifier.weight(0.23f).fillMaxHeight(),
                    )
                    ChannelColumn(
                        channels, category, chQuery, { chQuery = it }, playing, favs,
                        onClick = { ch ->
                            if (playing?.url == ch.url) {
                                fullScreen(channels, ch)
                            } else {
                                forceHls = false
                                playing = ch
                                Store.addRecent(playlist.id, ch.url)
                            }
                        },
                        onLong = ::toggleFav,
                        modifier = Modifier.weight(0.29f).fillMaxHeight(),
                    )
                    PreviewColumn(
                        player, bindTick, playing, previewBuffering, previewError, epg, playing?.url in favs,
                        onFullScreen = { playing?.let { fullScreen(channels, it) } },
                        onGuide = { nav.push(Route.Guide(playlist, category.takeIf { !it.startsWith("\u0000") })) },
                        onFav = { playing?.let(::toggleFav) },
                        onMulti = {
                            player.stop()
                            MultiScreenActivity.start(ctx, playlist.id, channels, playing)
                        },
                        modifier = Modifier.weight(0.48f).fillMaxHeight(),
                    )
                }
            }
        }
        if (numberEntry.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 24.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                    .border(1.dp, VipColors.Accent, RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(numberEntry, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = VipColors.Accent)
            }
        }
      }
    }

    CategoryDialogsShared(
        playlist.id, section, askPinFor, menuFor, locked,
        onUnlocked = { c ->
            askPinFor = null
            if (c == L_LOCK) {
                for (x in locked) Store.unlockedThisSession.add("${playlist.id}|${section.name}|$x")
            }
            unlockTick++
            category = c
            chQuery = ""
            if (!filtered) Store.setLastCategory(playlist.id, section, c)
        },
        onChanged = {
            hidden = Store.hiddenCategories(playlist.id, section)
            locked = Store.lockedCategories(playlist.id, section)
        },
        close = {
            askPinFor = null
            menuFor = null
        },
        pinTitle = { c -> if (c == L_LOCK) "Locked channels. Enter your PIN" else "\"$c\" is locked. Enter your PIN" },
    )
}

/** The channels for the chosen category and search, computed off the screen thread when needed. */
@Composable
private fun rememberChannels(
    d: ChannelData,
    cat: String,
    query: String,
    favs: Set<String>,
    recent: List<String>,
    excluded: Set<String>,
    locked: Set<String>,
): List<Channel> {
    val q = query.trim()
    val direct: List<Channel>? = when {
        q.isNotEmpty() -> null
        cat == L_ALL && excluded.isEmpty() -> d.channels
        !cat.startsWith("\u0000") -> d.byGroup[cat] ?: emptyList()
        else -> null
    }
    var computed by remember { mutableStateOf<List<Channel>>(emptyList()) }
    LaunchedEffect(d, cat, q, favs, recent, excluded, locked) {
        if (direct != null) return@LaunchedEffect
        if (q.isNotEmpty()) delay(250)
        computed = withContext(Dispatchers.Default) {
            val visible = if (excluded.isEmpty()) d.channels else d.channels.filter { it.group !in excluded }
            val base = when (cat) {
                L_ALL -> visible
                L_FAV -> visible.filter { it.url in favs }
                L_RECENT -> {
                    val byUrl = HashMap<String, Channel>(visible.size * 2)
                    for (c in visible) byUrl.putIfAbsent(c.url, c)
                    recent.mapNotNull { byUrl[it] }
                }
                L_LOCK -> d.channels.filter { it.group in locked }
                else -> d.byGroup[cat] ?: emptyList()
            }
            if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
        }
    }
    return direct ?: computed
}

@Composable
private fun CategoryColumn(
    d: ChannelData,
    selected: String,
    query: String,
    onQuery: (String) -> Unit,
    favs: Set<String>,
    recent: List<String>,
    hidden: Set<String>,
    locked: Set<String>,
    excluded: Set<String>,
    onPick: (String) -> Unit,
    onLongPick: (String) -> Unit,
    modifier: Modifier,
) {
    val q = query.trim()
    val cats = remember(d, hidden, q) {
        val groups = d.groups.filter { it !in hidden && (q.isEmpty() || it.contains(q, ignoreCase = true)) }
        if (q.isEmpty()) listOf(L_RECENT, L_ALL, L_FAV, L_LOCK) + groups else groups
    }
    val counts = remember(d, favs, recent, excluded, locked) {
        val visible = d.channels.count { it.group !in excluded }
        val urls = HashSet<String>(d.channels.size * 2)
        for (c in d.channels) if (c.group !in excluded) urls.add(c.url)
        mapOf(
            L_ALL to visible,
            L_FAV to favs.count { it in urls },
            L_RECENT to recent.count { it in urls },
            L_LOCK to d.channels.count { it.group in locked },
        )
    }
    val first = remember { FocusRequester() }
    val start = cats.indexOf(selected).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
    AutoFocus(first)
    Panel(modifier) {
        Column {
            SearchBox(query, onQuery, "Search category")
            LazyColumn(state = state, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                itemsIndexed(cats, key = { _, c -> c }) { i, c ->
                    val label = when (c) {
                        L_RECENT -> "Recently viewed"
                        L_ALL -> "All"
                        L_FAV -> "Favorite"
                        L_LOCK -> "Locked"
                        else -> c
                    }
                    val n = counts[c] ?: (d.byGroup[c]?.size ?: 0)
                    Row50(
                        onClick = { onPick(c) },
                        onLong = { onLongPick(c) },
                        selected = c == selected,
                        focus = if (i == start) first else null,
                    ) { focused ->
                        if (c in locked || c == L_LOCK) {
                            Icon(Icons.Filled.Lock, "Locked", Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("$n", fontSize = 12.sp, color = if (focused) VipColors.OnAccent else VipColors.TextDim)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelColumn(
    channels: List<Channel>,
    category: String,
    query: String,
    onQuery: (String) -> Unit,
    playing: Channel?,
    favs: Set<String>,
    onClick: (Channel) -> Unit,
    onLong: (Channel) -> Unit,
    modifier: Modifier,
) {
    Panel(modifier) {
        Column {
            SearchBox(query, onQuery, "Search channels")
            if (channels.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No channels", color = VipColors.TextDim)
                }
            } else key(category) {
                LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                    itemsIndexed(channels, contentType = { _, _ -> "ch" }) { i, ch ->
                        val isPlaying = playing?.url == ch.url
                        Row50(onClick = { onClick(ch) }, onLong = { onLong(ch) }, selected = isPlaying, focus = null) { focused ->
                            Text(
                                "${i + 1}",
                                fontSize = 12.sp,
                                color = if (focused) VipColors.OnAccent else VipColors.TextDim,
                                modifier = Modifier.width(28.dp),
                            )
                            Logo(ch.logo, ch.name, 26.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(ch.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (ch.url in favs) Icon(Icons.Filled.Favorite, null, Modifier.size(14.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
                            if (isPlaying) {
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Filled.PlayArrow, "Playing", Modifier.size(18.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Row50(
    onClick: () -> Unit,
    onLong: () -> Unit,
    selected: Boolean,
    focus: FocusRequester?,
    content: @Composable androidx.compose.foundation.layout.RowScope.(Boolean) -> Unit,
) {
    FocusBox(
        onClick = onClick,
        onLongClick = onLong,
        selected = selected,
        focusRequester = focus,
        shape = RoundedCornerShape(8.dp),
        padding = PaddingValues(horizontal = 8.dp),
        modifier = Modifier.fillMaxWidth().height(38.dp).padding(vertical = 1.dp),
    ) { focused ->
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) { content(focused) }
    }
}

/** Slim search field that works with touch and with the remote. */
@Composable
private fun SearchBox(value: String, onChange: (String) -> Unit, label: String) {
    var focused by remember { mutableStateOf(false) }
    val fm = LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = VipColors.Text, fontSize = 13.sp),
        cursorBrush = SolidColor(VipColors.Accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSearch = { fm.moveFocus(FocusDirection.Down) }),
        modifier = Modifier.fillMaxWidth().padding(6.dp).height(34.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) {
                    false
                } else {
                    when (e.key) {
                        Key.DirectionDown -> fm.moveFocus(FocusDirection.Down)
                        Key.DirectionUp -> fm.moveFocus(FocusDirection.Up)
                        Key.DirectionLeft -> fm.moveFocus(FocusDirection.Left)
                        Key.DirectionRight -> fm.moveFocus(FocusDirection.Right)
                        else -> false
                    }
                }
            },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxSize()
                    .background(if (focused) VipColors.AccentSoft else Color(0x1FFFFFFF), RoundedCornerShape(8.dp))
                    .border(1.dp, if (focused) VipColors.Accent else Color.Transparent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, Modifier.size(16.dp), tint = VipColors.TextDim)
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(label, fontSize = 13.sp, color = VipColors.TextDim, maxLines = 1)
                    inner()
                }
            }
        },
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewColumn(
    player: Player,
    bindTick: Int,
    playing: Channel?,
    buffering: Boolean,
    error: String?,
    epg: List<EpgEntry>,
    isFav: Boolean,
    onFullScreen: () -> Unit,
    onGuide: () -> Unit,
    onFav: () -> Unit,
    onMulti: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier) {
        FocusBox(
            onClick = onFullScreen,
            shape = RoundedCornerShape(12.dp),
            padding = PaddingValues(3.dp),
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { c ->
                        PlayerView(c).apply {
                            useController = false
                            this.player = player
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(AndroidColor.BLACK)
                            isFocusable = false
                            isClickable = false
                        }
                    },
                    // Back from full screen: take the picture back.
                    update = { view ->
                        if (view.tag != bindTick) {
                            view.tag = bindTick
                            view.player = null
                            view.player = player
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                when {
                    playing == null -> Text("Press OK on a channel to preview it.\nPress OK again for full screen.", color = VipColors.TextDim, fontSize = 13.sp)
                    error != null -> Text(error, color = Color.White, fontSize = 13.sp)
                    buffering -> CircularProgressIndicator(color = VipColors.Accent, modifier = Modifier.size(36.dp))
                }
            }
        }
        if (playing != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(playing.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Icon(if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, tint = if (isFav) VipColors.Accent else Color.White)
            }
            val (now, next) = nowAndNext(epg, System.currentTimeMillis())
            if (now != null) {
                Spacer(Modifier.height(6.dp))
                Text("${hm(now.start)} - ${hm(now.end)}  ${now.title}", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val f = ((System.currentTimeMillis() - now.start).toFloat() / (now.end - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { f }, color = VipColors.Accent, trackColor = Color.White.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth().height(3.dp))
            }
            if (next != null) {
                Spacer(Modifier.height(4.dp))
                Text("Next ${hm(next.start)}  ${next.title}", fontSize = 12.sp, color = VipColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            PillButton(Icons.Filled.CalendarViewWeek, "EPG", onGuide)
            if (playing != null) {
                PillButton(if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (isFav) "Remove favorite" else "Add to Favorite", onFav)
            }
            Spacer(Modifier.weight(1f))
            if (playing != null) IconPill(Icons.Filled.Fullscreen, "Full screen", onFullScreen)
            IconPill(Icons.Filled.GridView, "Multi-screen", onMulti)
        }
    }
}

@Composable
fun PillButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        background = PanelColor,
        shape = RoundedCornerShape(10.dp),
        padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp)
            Spacer(Modifier.width(6.dp))
            Icon(icon, null, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun IconPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FocusBox(onClick = onClick, background = PanelColor, shape = RoundedCornerShape(10.dp), padding = PaddingValues(8.dp)) {
        Icon(icon, label, Modifier.size(18.dp))
    }
}

internal fun hm(ms: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms))
