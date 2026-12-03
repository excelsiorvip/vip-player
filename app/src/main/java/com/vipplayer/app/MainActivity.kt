package com.vipplayer.app

import android.os.Bundle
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
    data class Search(val playlist: Playlist) : Route
    data object Settings : Route
    data class Guide(val playlist: Playlist, val group: String?) : Route
    data class Recordings(val playlist: Playlist) : Route
    data class Account(val playlist: Playlist) : Route
    data class Sports(val playlist: Playlist) : Route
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
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Full screen, like a TV app: the bars come back with a swipe.
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent { VipTheme { TvScrolling { AppRoot() } } }
    }
}

@Composable
private fun AppRoot() {
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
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
        )
    }
    BackHandler(enabled = stack.size > 1) { nav.pop() }
    Surface(Modifier.fillMaxSize().background(com.vipplayer.app.ui.VipGradient), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = VipColors.Text) {
        val top = stack[stack.lastIndex]
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        UpdateCheck()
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
                is Route.Offers -> com.vipplayer.app.ui.OffersScreen()
                is Route.Favorites -> com.vipplayer.app.ui.FavoritesScreen(top.playlist, nav)
                is Route.Series -> SeriesScreen(top.playlist, top.series, nav)
                is Route.Movie -> MovieScreen(top.playlist, top.movie, nav)
                is Route.Actor -> com.vipplayer.app.ui.ActorScreen(top.playlist, top.tv, top.person, nav)
                is Route.Search -> SearchScreen(top.playlist, nav)
                Route.Settings -> SettingsScreen()
            }
          }
          }
        }
    }
}
