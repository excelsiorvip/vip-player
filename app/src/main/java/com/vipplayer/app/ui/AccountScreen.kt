package com.vipplayer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.AccountInfo
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.PlaylistType
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.XtreamClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Subscription details and playlist actions (switch, add, edit). */
@Composable
fun AccountScreen(playlist: Playlist, nav: Nav) {
    var info by remember { mutableStateOf<AccountInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(playlist.id) {
        if (playlist.type != PlaylistType.XTREAM) return@LaunchedEffect
        try {
            info = withContext(Dispatchers.IO) { XtreamClient(playlist.server, playlist.username, playlist.password).accountInfo() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    val first = remember { FocusRequester() }
    AutoFocus(first)
    fun date(ms: Long?) = ms?.let { DateFormat.getDateInstance(DateFormat.LONG).format(Date(it)) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Account")
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(playlist.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(12.dp))
                val lines = ArrayList<Pair<String, String>>()
                if (playlist.type == PlaylistType.XTREAM) {
                    val i = info
                    lines.add("Server" to XtreamClient.normalize(playlist.server))
                    lines.add("Username" to (i?.username?.ifEmpty { null } ?: playlist.username))
                    when {
                        error != null -> lines.add("Status" to "Could not load: $error")
                        i == null -> lines.add("Status" to "Loading…")
                        else -> {
                            lines.add("Status" to (i.status.ifEmpty { "Unknown" } + if (i.trial) " (trial)" else ""))
                            lines.add("Expires" to (date(i.expires) ?: "Never / not set"))
                            date(i.created)?.let { lines.add("Created" to it) }
                            if (i.maxConnections.isNotEmpty()) {
                                lines.add("Connections" to "${i.activeConnections.ifEmpty { "0" }} in use of ${i.maxConnections} allowed")
                            }
                            if (i.timezone.isNotEmpty()) lines.add("Server time zone" to i.timezone)
                        }
                    }
                } else {
                    lines.add("Type" to "M3U link")
                    lines.add("Link" to playlist.url.substringBefore('?'))
                }
                for (s in Section.entries) {
                    Store.cached(playlist.id, s)?.let { lines.add(s.label to "${it.channels.size}") }
                }
                lines.forEach { (k, v) ->
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Text(k, color = VipColors.TextDim, modifier = Modifier.width(150.dp))
                        Text(v, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Column(Modifier.width(260.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(Icons.Filled.SwapHoriz, "Switch playlist", { nav.popTo { it is Route.Home } }, first, primary = true)
                ActionButton(Icons.Filled.Add, "Add a playlist", { nav.push(Route.Add(null)) })
                ActionButton(Icons.Filled.Edit, "Edit this playlist", { nav.push(Route.Add(playlist)) })
            }
        }
    }
}
