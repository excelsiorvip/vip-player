package com.vipplayer.app.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.APP_NAME
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.PlaylistType
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: Nav) {
    var playlists by remember { mutableStateOf(Store.playlists()) }
    var menuFor by remember { mutableStateOf<Playlist?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    AutoFocus(first)
    // Opened from Settings or the rail ("Change playlist") rather than as the first screen.
    val isRoot = LocalBack.current == null
    // Picking a playlist makes it the app's start: Back from its home leaves the app.
    val open: (Playlist) -> Unit = { p ->
        Store.lastPlaylistId = p.id
        nav.reset(Route.Dashboard(p))
    }
    LaunchedEffect(Unit) {
        Store.warm(playlists)
        Store.autoRefresh()
    }
    // Playlists assigned in the admin panel arrive with a check-in.
    val panelRevision = com.vipplayer.app.data.Panel.revision
    LaunchedEffect(panelRevision) {
        if (panelRevision > 0) {
            val before = playlists
            playlists = Store.playlists()
            Store.warm(playlists)
            // The provider just added the first playlist: go straight in.
            if (isRoot && before.isEmpty()) playlists.singleOrNull()?.let(open)
        }
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PlayCircle, null, tint = VipColors.Accent, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(10.dp))
            Text(APP_NAME, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            FocusBox(onClick = { nav.push(Route.Settings) }, padding = PaddingValues(10.dp)) {
                Icon(Icons.Filled.Settings, "Settings")
            }
        }
        if (com.vipplayer.app.data.Panel.enabled) {
            // The 6-digit code customers give their provider, and their subscription.
            val st = com.vipplayer.app.data.Panel.status
            Text(
                (st?.code?.takeIf { it.isNotEmpty() }?.let { "Code ${com.vipplayer.app.data.Panel.prettyCode(it)}" } ?: "Connecting…") +
                    (st?.let { " · " + subscriptionLine(it) } ?: ""),
                fontSize = 13.sp,
                color = VipColors.TextDim,
                modifier = Modifier.padding(top = 6.dp, start = 44.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        if (playlists.isEmpty() && com.vipplayer.app.data.Panel.enabled) {
            // With a provider panel customers never type playlists: they give this code and wait.
            WaitingForProvider(first)
        } else if (playlists.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.LiveTv, null, tint = VipColors.TextDim, modifier = Modifier.size(72.dp))
                Spacer(Modifier.height(16.dp))
                Text("No playlists yet", fontSize = 18.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (com.vipplayer.app.data.Panel.enabled) "Your provider adds playlists to MAC ${com.vipplayer.app.data.Panel.mac}, or add your own."
                    else "Add an M3U link or an Xtream Codes login to start.",
                    color = VipColors.TextDim,
                )
                Spacer(Modifier.height(24.dp))
                FocusBox(
                    onClick = { nav.push(Route.Add(null)) },
                    focusRequester = first,
                    background = VipColors.SurfaceHigh,
                    padding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add playlist", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(playlists, key = { _, p -> p.id }) { i, p ->
                    FocusBox(
                        onClick = { open(p) },
                        onLongClick = { menuFor = p },
                        focusRequester = if (i == 0) first else null,
                        background = VipColors.Surface,
                        shape = RoundedCornerShape(14.dp),
                        padding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (p.type == PlaylistType.XTREAM) Icons.Filled.Dns else Icons.AutoMirrored.Filled.PlaylistPlay,
                                null,
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    if (!isRoot && p.id == Store.lastPlaylistId) {
                                        Spacer(Modifier.width(10.dp))
                                        Text("Current", fontSize = 12.sp, color = VipColors.Accent, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                val kind = if (p.type == PlaylistType.XTREAM) "Xtream" else "M3U"
                                val count = if (p.channelCount < 0) "not loaded yet" else "${p.channelCount} channels"
                                Text("$kind · $count", fontSize = 13.sp, color = VipColors.TextDim)
                            }
                            FocusBox(onClick = { menuFor = p }, padding = PaddingValues(8.dp)) {
                                Icon(Icons.Filled.MoreVert, "Options")
                            }
                        }
                    }
                }
                if (!com.vipplayer.app.data.Panel.enabled) item {
                    FocusBox(
                        onClick = { nav.push(Route.Add(null)) },
                        padding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, null)
                            Spacer(Modifier.width(12.dp))
                            Text("Add playlist")
                        }
                    }
                }
                item {
                    Text(
                        "Tip: long-press a playlist, or press Menu on a remote, for options.",
                        fontSize = 12.sp,
                        color = VipColors.TextDim,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    menuFor?.let { p ->
        val close = { menuFor = null }
        AlertDialog(
            onDismissRequest = close,
            confirmButton = {},
            containerColor = VipColors.Surface,
            title = { Text(p.name) },
            text = {
                val firstItem = remember { FocusRequester() }
                AutoFocus(firstItem)
                Column {
                    MenuItem(Icons.Filled.Refresh, "Update playlist now", firstItem) {
                        close()
                        Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Updating…"), Toast.LENGTH_SHORT).show()
                        scope.launch {
                            try {
                                val d = Store.load(p, Section.LIVE, refresh = true)
                                Store.prefetch(p)
                                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Updated: ${d.channels.size} channels"), Toast.LENGTH_SHORT).show()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Update failed: ${e.message}"), Toast.LENGTH_LONG).show()
                            }
                            playlists = Store.playlists()
                        }
                    }
                    // Playlists from the provider's panel are managed there.
                    if (!com.vipplayer.app.data.Panel.isPanelPlaylist(p)) {
                        MenuItem(Icons.Filled.Edit, "Edit") {
                            close()
                            nav.push(Route.Add(p))
                        }
                        MenuItem(Icons.Filled.Delete, "Delete") {
                            close()
                            Store.delete(p.id)
                            playlists = Store.playlists()
                            // The open playlist is gone: nothing to go back to.
                            if (p.id == Store.lastPlaylistId) {
                                Store.lastPlaylistId = ""
                                if (!isRoot) nav.reset(Route.Home)
                            }
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, focus: FocusRequester? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = focus,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        padding = PaddingValues(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.width(16.dp))
            Text(label)
        }
    }
}

/** No playlists yet, with a provider panel: the device code, big, to give to the provider. */
@Composable
private fun WaitingForProvider(focus: FocusRequester) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val code = com.vipplayer.app.data.Panel.status?.code.orEmpty()
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Give this code to your provider", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.background(VipColors.Surface, RoundedCornerShape(18.dp))
                .border(1.5.dp, VipColors.Accent, RoundedCornerShape(18.dp))
                .padding(horizontal = 34.dp, vertical = 8.dp),
        ) {
            Text(
                if (code.isEmpty()) "··· ···" else com.vipplayer.app.data.Panel.prettyCode(code),
                fontSize = 56.sp,
                fontWeight = FontWeight.ExtraBold,
                color = VipColors.Accent,
                letterSpacing = 4.sp,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("Your channels appear here by themselves once your provider adds them.", color = VipColors.TextDim)
        Spacer(Modifier.height(22.dp))
        FocusBox(
            onClick = {
                if (!checking) {
                    checking = true
                    scope.launch {
                        com.vipplayer.app.data.Panel.sync()
                        checking = false
                    }
                }
            },
            focusRequester = focus,
            background = VipColors.SurfaceHigh,
            padding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Refresh, null)
                Spacer(Modifier.width(8.dp))
                Text(if (checking) "Checking…" else "Refresh", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
