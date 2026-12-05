package com.vipplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
                            val left = i.expires?.let { ((it - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) }
                            lines.add("Expires" to ((date(i.expires) ?: "Never / not set") + (left?.let { "  ($it days left)" } ?: "")))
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
            Column(Modifier.width(260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val panel = com.vipplayer.app.data.Panel.status
                if (com.vipplayer.app.data.Panel.enabled && panel != null) SubscriptionCard(panel)
                ActionButton(Icons.Filled.SwapHoriz, "Switch playlist", { nav.popTo { it is Route.Home } }, first, primary = true)
                // With a provider panel, playlists come from the provider only.
                if (!com.vipplayer.app.data.Panel.enabled) {
                    ActionButton(Icons.Filled.Add, "Add a playlist", { nav.push(Route.Add(null)) })
                    ActionButton(Icons.Filled.Edit, "Edit this playlist", { nav.push(Route.Add(playlist)) })
                }
            }
        }
    }
}

/**
 * The VIP Player subscription: a live countdown to the end date, and a QR code that
 * opens a chat with the provider (with the device code) to renew.
 */
@Composable
private fun SubscriptionCard(s: com.vipplayer.app.data.Panel.Status) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    val exp = s.expires
    Column(
        Modifier.fillMaxWidth()
            .background(VipColors.Surface, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .border(1.dp, VipColors.Accent.copy(alpha = 0.5f), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (s.state == "trial") "Free trial" else "Subscription", color = VipColors.TextDim, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        if (exp == null) {
            Text("No end date", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        } else {
            val left = exp - now
            val days = left / 86_400_000L
            val hours = (left % 86_400_000L) / 3_600_000L
            val big = when {
                left <= 0 -> "Ended"
                days >= 1 -> "$days ${if (days == 1L) "day" else "days"}"
                else -> "${hours}h ${(left % 3_600_000L) / 60_000L}m"
            }
            Text(
                big,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (left < 3 * 86_400_000L) Color(0xFFFF8A80) else VipColors.Accent,
            )
            if (left > 0 && days >= 1) Text("and ${hours}h left", fontSize = 13.sp, color = VipColors.TextDim)
            Text(
                "Ends " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(exp)),
                fontSize = 13.sp,
                color = VipColors.TextDim,
            )
        }
        Spacer(Modifier.height(10.dp))
        QrCode(com.vipplayer.app.data.Panel.contactLink(s, renew = true), 120.dp)
        Spacer(Modifier.height(6.dp))
        Text("Scan to renew", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (s.code.isNotEmpty()) {
            Text("Code ${com.vipplayer.app.data.Panel.prettyCode(s.code)}", fontSize = 13.sp, color = VipColors.TextDim)
        }
    }
}
