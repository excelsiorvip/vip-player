package com.vipplayer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vipplayer.app.Nav
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.PlaylistType
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.XtreamClient
import com.vipplayer.app.data.parseXtreamLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AddPlaylistScreen(edit: Playlist?, nav: Nav) {
    var type by rememberSaveable { mutableStateOf(edit?.type ?: PlaylistType.XTREAM) }
    var name by rememberSaveable { mutableStateOf(edit?.name ?: "") }
    var url by rememberSaveable { mutableStateOf(edit?.url ?: "") }
    var server by rememberSaveable { mutableStateOf(edit?.server ?: "") }
    var user by rememberSaveable { mutableStateOf(edit?.username ?: "") }
    var pass by rememberSaveable { mutableStateOf(edit?.password ?: "") }
    // TV guide link typed by hand; empty = the one the provider gives.
    var epg by rememberSaveable { mutableStateOf(edit?.epgUrl?.takeIf { it != edit.autoEpgUrl } ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    AutoFocus(first)

    fun save() {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                // An Xtream "get.php" M3U link is switched to the Xtream API: it is faster,
                // adds Movies and Series, and works with panels that block M3U downloads.
                if (type == PlaylistType.M3U) {
                    parseXtreamLink(url)?.let { (s, u, pw) ->
                        server = s
                        user = u
                        pass = pw
                        type = PlaylistType.XTREAM
                    }
                }
                val isX = type == PlaylistType.XTREAM
                if (isX) {
                    require(server.isNotBlank() && user.isNotBlank()) { "Enter the server, username and password" }
                    withContext(Dispatchers.IO) { XtreamClient(server, user.trim(), pass.trim()).login() }
                } else {
                    require(url.trim().startsWith("http")) { "Enter a valid http(s) playlist link" }
                }
                val id = edit?.id ?: System.currentTimeMillis().toString()
                val p = if (edit != null && edit.type == type) edit else Playlist(id = id, name = "", type = type)
                p.name = name.trim().ifEmpty { if (isX) "My TV" else "My playlist" }
                p.url = if (isX) "" else url.trim()
                p.server = if (isX) XtreamClient.normalize(server) else ""
                p.username = user.trim()
                p.password = pass.trim()
                val newEpg = epg.trim().ifEmpty { p.autoEpgUrl }
                require(newEpg.isEmpty() || newEpg.startsWith("http")) { "Enter a valid http(s) TV guide link" }
                if (newEpg != p.epgUrl) com.vipplayer.app.data.Xmltv.forget(p.id)
                p.epgUrl = newEpg
                // Download, parse and cache now, so opening it later is instant.
                Store.load(p, Section.LIVE, refresh = true)
                Store.upsert(p)
                Store.prefetch(p)
                busy = false
                nav.pop()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(if (edit == null) "Add playlist" else "Edit playlist")
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (edit == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(PlaylistType.XTREAM to "Xtream Codes login", PlaylistType.M3U to "M3U link")
                            .forEachIndexed { i, (t, label) ->
                                FocusBox(
                                    onClick = { type = t },
                                    selected = type == t,
                                    focusRequester = if (i == 0) first else null,
                                    background = VipColors.Surface,
                                    padding = PaddingValues(14.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
                                }
                            }
                    }
                }
                TvTextField(name, { name = it }, "Name (optional)")
                if (type == PlaylistType.XTREAM) {
                    TvTextField(server, { server = it }, "Server URL (e.g. http://host:8080)", keyboardType = KeyboardType.Uri)
                    TvTextField(user, { user = it }, "Username")
                    TvTextField(pass, { pass = it }, "Password", password = true)
                } else {
                    TvTextField(url, { url = it }, "Playlist link (M3U)", keyboardType = KeyboardType.Uri)
                }
                TvTextField(epg, { epg = it }, "TV guide link, XMLTV (optional)", keyboardType = KeyboardType.Uri)
                error?.let { Text(it, color = Color(0xFFFF8A80)) }
                FocusBox(
                    onClick = { save() },
                    focusRequester = if (edit != null) first else null,
                    background = VipColors.SurfaceHigh,
                    padding = PaddingValues(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = VipColors.Accent)
                            Spacer(Modifier.width(12.dp))
                            Text("Loading channels…")
                        } else {
                            Text("Save and load", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
