package com.vipplayer.app

import android.os.Bundle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.vipplayer.app.ui.AddPlaylistScreen
import com.vipplayer.app.ui.BrowseScreen
import com.vipplayer.app.ui.GuideScreen
import com.vipplayer.app.ui.RecordingsScreen
import com.vipplayer.app.ui.LiveScreen
import androidx.compose.ui.platform.LocalConfiguration
import com.vipplayer.app.ui.DashboardScreen
import com.vipplayer.app.ui.HomeScreen
import com.vipplayer.app.ui.MovieScreen
import com.vipplayer.app.ui.SearchScreen
import com.vipplayer.app.ui.SettingsScreen
import com.vipplayer.app.ui.SeriesScreen
import com.vipplayer.app.ui.TvScrolling
import com.vipplayer.app.ui.UpdateCheck
import com.vipplayer.app.ui.VipColors
import com.vipplayer.app.ui.VipTheme

sealed interface Route {
    data object Home : Route
    data class Add(val edit: Playlist?) : Route
    data class Dashboard(val playlist: Playlist) : Route
    data class Browse(val playlist: Playlist, val section: Section) : Route
    data class Series(val playlist: Playlist, val series: Channel) : Route
    data class Movie(val playlist: Playlist, val movie: Channel) : Route
    data class Search(val playlist: Playlist, val initial: String = "") : Route
    data object Settings : Route
    data class Guide(val playlist: Playlist, val group: String?) : Route
    data class Recordings(val playlist: Playlist) : Route
    data class Account(val playlist: Playlist) : Route
    data class Sports(val playlist: Playlist) : Route
    data class Radio(val playlist: Playlist) : Route
    data class Downloads(val playlist: Playlist) : Route
    data class Offers(val playlist: Playlist) : Route
    data class Favorites(val playlist: Playlist) : Route
    data class Actor(val playlist: Playlist, val tv: Boolean, val person: com.vipplayer.app.data.CastMember) : Route
}

class Nav(
    val push: (Route) -> Unit,
    val pop: () -> Unit,
    /** Swap the current screen for another one (sidebar). */
    val replace: (Route) -> Unit,
    /** Go back to the first screen that matches. */
    val popTo: ((Route) -> Boolean) -> Unit,
    /** Throw the whole history away and start again from this screen. */
    val reset: (Route) -> Unit,
)

/**
 * The first screen: the playlist chosen last, so opening the app again goes straight to
 * its home. The playlist list only shows while none has been chosen (or the only one).
 */
private fun startRoute(): Route {
    val all = Store.playlists()
    val p = all.firstOrNull { it.id == Store.lastPlaylistId } ?: all.singleOrNull()
    return if (p != null) Route.Dashboard(p) else Route.Home
}

/** A voice search or TV home screen link waiting to be opened by [AppRoot]. */
object Incoming {
    var intent by mutableStateOf<android.content.Intent?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        Incoming.intent = intent
    }

    override fun onStop() {
        super.onStop()
        com.vipplayer.app.background.TvHome.sync(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) Incoming.intent = intent
        // Full screen, like a TV app: the bars come back with a swipe.
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent { VipTheme { TvScrolling { AppRoot() } } }
        // Downloads that were going when the app closed carry on.
        com.vipplayer.app.background.Downloads.kick()
        if (savedInstanceState == null && intent?.action == android.content.Intent.ACTION_MAIN) openLastChannel()
    }

    /** "Start on the last channel": plays it at once, with its category as the zapping list. */
    private fun openLastChannel() {
        if (!Store.openLastChannel) return
        if (com.vipplayer.app.data.Panel.blocksPlayback) return
        val (pid, ch) = Store.lastLive() ?: return
        val pl = Store.playlist(pid) ?: return
        lifecycleScope.launch {
            val d = runCatching { Store.load(pl, Section.LIVE) }.getOrNull()
            val list = d?.byGroup?.get(ch.group)?.takeIf { l -> l.any { it.url == ch.url } } ?: listOf(ch)
            PlayerQueue.set(pl.id, list, list.indexOfFirst { it.url == ch.url }.coerceAtLeast(0), live = true)
            Store.lastPlaylistId = pl.id
            PlayerLauncher.start(this@MainActivity)
        }
    }
}

@Composable
private fun AppRoot() {
    val stack = remember { mutableStateListOf(startRoute()) }
    val holder = rememberSaveableStateHolder()
    val nav = remember {
        Nav(
            push = { stack.add(it) },
            pop = {
                if (stack.size > 1) {
                    val depth = stack.size
                    stack.removeAt(stack.lastIndex)
                    holder.removeState(depth)
                }
            },
            replace = {
                holder.removeState(stack.size)
                stack[stack.lastIndex] = it
            },
            popTo = { match ->
                while (stack.size > 1 && !match(stack[stack.lastIndex])) {
                    val depth = stack.size
                    stack.removeAt(stack.lastIndex)
                    holder.removeState(depth)
                }
            },
            reset = { route ->
                for (depth in stack.size downTo 1) holder.removeState(depth)
                stack.clear()
                stack.add(route)
            },
        )
    }
    BackHandler(enabled = stack.size > 1) { nav.pop() }
    val incoming = Incoming.intent
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(incoming) {
        if (incoming != null) {
            Incoming.intent = null
            handleIncoming(ctx, incoming, nav)
        }
    }
    // Admin panel: check in at start and every 30 minutes while the app is open; every
    // 5 seconds while the device waits for activation, so it unlocks by itself.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                com.vipplayer.app.data.Panel.sync()
                // Crashes and failed list loads go to the panel's "Problems" page.
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.vipplayer.app.data.Reports.flush() }
                // Lists older than the chosen interval update quietly while the app stays open.
                Store.autoRefresh()
                val locked = com.vipplayer.app.data.Panel.status?.isLocked == true
                kotlinx.coroutines.delay(if (locked) 5_000L else 30 * 60_000L)
            }
        }
    }
    val panel = com.vipplayer.app.data.Panel.status
    if (panel != null && panel.isLocked && com.vipplayer.app.data.Panel.enabled) {
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = VipColors.Text) {
            com.vipplayer.app.ui.ActivationScreen(panel)
            UpdateCheck()
        }
        return
    }
    Surface(Modifier.fillMaxSize().background(com.vipplayer.app.ui.VipGradient), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = VipColors.Text) {
        val top = stack[stack.lastIndex]
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        UpdateCheck()
        com.vipplayer.app.ui.PanelMessages()
        com.vipplayer.app.ui.ExpiryReminder()
        val back: (() -> Unit)? = if (stack.size > 1) ({ nav.pop() }) else null
        holder.SaveableStateProvider(stack.size) {
          androidx.compose.runtime.CompositionLocalProvider(com.vipplayer.app.ui.LocalBack provides back) {
          key(top) {
            when (top) {
                Route.Home -> HomeScreen(nav)
                is Route.Add -> AddPlaylistScreen(top.edit, nav)
                is Route.Dashboard -> DashboardScreen(top.playlist, nav)
                is Route.Browse -> if (top.section == Section.LIVE && wide) {
                    LiveScreen(top.playlist, nav)
                } else {
                    BrowseScreen(top.playlist, top.section, nav)
                }
                is Route.Guide -> GuideScreen(top.playlist, top.group, nav)
                is Route.Recordings -> RecordingsScreen(top.playlist, nav)
                is Route.Account -> com.vipplayer.app.ui.AccountScreen(top.playlist, nav)
                is Route.Sports -> LiveScreen(top.playlist, nav, sportsOnly = true)
                is Route.Radio -> LiveScreen(top.playlist, nav, radioOnly = true)
                is Route.Downloads -> com.vipplayer.app.ui.DownloadsScreen(top.playlist, nav)
                is Route.Offers -> com.vipplayer.app.ui.OffersScreen()
                is Route.Favorites -> com.vipplayer.app.ui.FavoritesScreen(top.playlist, nav)
                is Route.Series -> SeriesScreen(top.playlist, top.series, nav)
                is Route.Movie -> MovieScreen(top.playlist, top.movie, nav)
                is Route.Actor -> com.vipplayer.app.ui.ActorScreen(top.playlist, top.tv, top.person, nav)
                is Route.Search -> SearchScreen(top.playlist, nav, top.initial)
                Route.Settings -> SettingsScreen(nav)
            }
          }
          }
        }
    }
}

/**
 * Voice search ("search Batman on VIP Player"), the TV's search, and the TV home
 * screen rows: opens the search, a movie or series page, or plays a channel.
 */
private suspend fun handleIncoming(ctx: android.content.Context, intent: android.content.Intent, nav: Nav) {
    // A locked device shows only the activation screen: links and voice search do nothing.
    if (com.vipplayer.app.data.Panel.blocksPlayback) return
    val p = Store.playlist(Store.lastPlaylistId) ?: Store.playlists().firstOrNull() ?: return
    val query = intent.getStringExtra(android.app.SearchManager.QUERY)
    when {
        intent.action == android.content.Intent.ACTION_SEARCH ||
            intent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ||
            intent.action == "com.google.android.gms.actions.SEARCH_ACTION" -> {
            nav.reset(Route.Dashboard(p))
            nav.push(Route.Search(p, query.orEmpty()))
        }
        intent.data?.scheme == com.vipplayer.app.background.DeepLink.SCHEME && intent.data?.host == "open" -> {
            val data = intent.data ?: return
            val pl = Store.playlist(data.getQueryParameter("pid").orEmpty()) ?: p
            val section = runCatching { Section.valueOf(data.getQueryParameter("s").orEmpty()) }.getOrNull() ?: return
            val key = data.getQueryParameter("k").orEmpty()
            val list = runCatching { Store.load(pl, section) }.getOrNull() ?: return
            val ch = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                list.channels.firstOrNull { com.vipplayer.app.background.DeepLink.key(it.url) == key }
            } ?: return
            nav.reset(Route.Dashboard(pl))
            when {
                ch.isSeriesRef -> nav.push(Route.Series(pl, ch))
                section == Section.MOVIES && pl.type == com.vipplayer.app.data.PlaylistType.XTREAM -> nav.push(Route.Movie(pl, ch))
                else -> {
                    PlayerQueue.set(pl.id, listOf(ch), 0, live = section == Section.LIVE)
                    PlayerLauncher.start(ctx)
                }
            }
        }
    }
}
