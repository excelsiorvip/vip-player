package com.vipplayer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Schedule
import com.vipplayer.app.PlayerLauncher

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Dns
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaLibraryInfo
import com.vipplayer.app.BuildConfig
import com.vipplayer.app.data.Store

private val languages = listOf(
    "" to "Stream default",
    "en" to "English", "fr" to "French", "ar" to "Arabic", "es" to "Spanish", "de" to "German",
    "it" to "Italian", "pt" to "Portuguese", "tr" to "Turkish", "nl" to "Dutch", "ru" to "Russian",
)

private class SettingGroup(val label: String, val icon: ImageVector, val titles: List<String>)

/** How the settings are grouped into tiles (titles match [settingRows]). */
private val settingGroups = listOf(
    SettingGroup("Change playlist", Icons.Outlined.SwapHoriz, listOf("Change playlist")),
    SettingGroup("Playlists", Icons.Outlined.Autorenew, listOf("Automatic playlist update", "Update all playlists now")),
    SettingGroup("Languages", Icons.Outlined.RecordVoiceOver, listOf("App language", "Preferred audio language", "Subtitles")),
    SettingGroup("Subtitle style", Icons.Outlined.FormatSize, listOf("Subtitle size", "Subtitle colour", "Subtitle background")),
    SettingGroup("Video player", Icons.Outlined.OpenInNew, listOf("Video player", "Player engine")),
    SettingGroup(
        "Playback", Icons.Outlined.SlowMotionVideo,
        listOf("Autoplay next episode", "Skip intro button", "Auto frame rate", "Buffer size", "Auto-reconnect", "Decoder", "User agent"),
    ),
    SettingGroup("Parental control", Icons.Outlined.Lock, listOf("Parental PIN", "Show hidden categories")),
    SettingGroup("Theme", Icons.Outlined.ColorLens, listOf("Theme")),
    SettingGroup("Online keys", Icons.Outlined.VpnKey, listOf("TMDB key (actor photos)", "Subtitles from the internet")),
    SettingGroup("Backup", Icons.Outlined.Backup, listOf("Back up", "Restore")),
    SettingGroup("Start-up", Icons.Outlined.PowerSettingsNew, listOf("Open on device start", "Start on the last channel")),
    SettingGroup("Clear cache", Icons.Outlined.CleaningServices, listOf("Clear cache")),
    SettingGroup("TV guide", Icons.Outlined.Schedule, listOf("TV guide time")),
    SettingGroup("Proxy", Icons.Outlined.VpnLock, listOf("Proxy")),
    SettingGroup("Device", Icons.Outlined.Tv, listOf("Device MAC", "Panel server")),
    SettingGroup("About", Icons.Outlined.Info, listOf("Check for updates", "About")),
)

@Composable
private fun SettingTile(
    icon: ImageVector,
    label: String,
    subtitle: String,
    focus: FocusRequester?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        focusRequester = focus,
        background = PanelColor,
        shape = RoundedCornerShape(16.dp),
        padding = PaddingValues(10.dp),
        modifier = modifier,
    ) { focused ->
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, Modifier.size(34.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
            Spacer(Modifier.height(8.dp))
            Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 11.sp,
                color = if (focused) VipColors.OnAccent else VipColors.TextDim,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "+2 h", "-1 h 30", "Exact (no change)". */
private fun offsetLabel(min: Int): String {
    if (min == 0) return "Exact (no change)"
    val sign = if (min > 0) "+" else "-"
    val a = kotlin.math.abs(min)
    return sign + "${a / 60} h" + if (a % 60 != 0) " %02d".format(a % 60) else ""
}

private fun introLabel(s: Int) = if (s == 0) "Off" else "Jumps to ${s / 60}:%02d".format(s % 60)

private val bufferChoices = listOf(
    "small" to "Small: starts fastest",
    "normal" to "Normal",
    "large" to "Large: fewer stalls on weak internet",
    "xl" to "Extra large: most stable, slower start",
)

private val reconnectChoices = listOf(0 to "Off", 3 to "3 tries", 8 to "8 tries (default)", -1 to "Keep trying")

private val agentChoices = listOf(
    "" to "Default (VLC)",
    "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36" to "Chrome browser",
    "IPTVSmartersPlayer" to "Smarters-compatible",
    "okhttp/4.12.0" to "Plain (okhttp)",
)

private val subColors = listOf("white" to "White", "yellow" to "Yellow", "cyan" to "Cyan")

class BackupActions(val backup: () -> Unit, val restore: () -> Unit)

/** Backup files: through Android's file picker, or the app's own folder on TVs without one. */
object Backup {
    private fun localFile(ctx: android.content.Context) =
        java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "vip-player-backup.json")

    fun write(ctx: android.content.Context, uri: android.net.Uri) {
        val ok = runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Store.exportBackup().toByteArray()) }
        }.isSuccess
        Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (ok) "Backup saved" else "Could not save the backup"), Toast.LENGTH_LONG).show()
    }

    fun read(ctx: android.content.Context, uri: android.net.Uri): Boolean = restore(ctx) {
        ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    fun writeLocal(ctx: android.content.Context) {
        val f = localFile(ctx)
        val ok = runCatching { f.writeText(Store.exportBackup()) }.isSuccess
        Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (ok) "Backup saved to ${f.path}" else "Could not save the backup"), Toast.LENGTH_LONG).show()
    }

    fun readLocal(ctx: android.content.Context): Boolean = restore(ctx) { localFile(ctx).readText() }

    private fun restore(ctx: android.content.Context, text: () -> String): Boolean {
        val r = runCatching { Store.importBackup(text()) }
        r.onSuccess {
            VipColors.load()
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Restored ($it playlists)"), Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Could not restore: ${it.message}"), Toast.LENGTH_LONG).show()
        }
        return r.isSuccess
    }
}

private fun languageName(code: String) = languages.firstOrNull { it.first == code }?.second ?: code

@Composable
fun SettingsScreen(nav: com.vipplayer.app.Nav) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) } // bump to refresh labels
    var picker by remember { mutableStateOf<String?>(null) } // "audio" | "subs" | "refresh"
    var pinStep by remember { mutableStateOf<String?>(null) } // "set" | "remove"
    val first = remember { FocusRequester() }
    AutoFocus(first)

    // Backup and restore go through Android's file picker; TVs without one use the app's folder.
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) Backup.write(ctx, uri)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && Backup.read(ctx, uri)) version++
    }
    val io = remember {
        BackupActions(
            backup = {
                try {
                    backupLauncher.launch("vip-player-backup.json")
                } catch (e: android.content.ActivityNotFoundException) {
                    Backup.writeLocal(ctx)
                }
            },
            restore = {
                try {
                    restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                } catch (e: android.content.ActivityNotFoundException) {
                    if (Backup.readLocal(ctx)) version++
                }
            },
        )
    }
    val overlayCheck = remember {
        {
            if (Store.startOnBoot && android.os.Build.VERSION.SDK_INT >= 29 && !android.provider.Settings.canDrawOverlays(ctx)) {
                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Allow \"Display over other apps\" so VIP Player can open when the device starts"), Toast.LENGTH_LONG).show()
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:${ctx.packageName}"),
                        ),
                    )
                }
            }
        }
    }
    val rows = remember(version) { settingRows(ctx, { picker = it }, { pinStep = it }, { version++ }, io, overlayCheck) { nav.push(com.vipplayer.app.Route.Home) } }

    var openGroup by remember { mutableStateOf<String?>(null) }
    val byTitle = rows.associateBy { it.first.second }
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings")
        // All settings on one screen: a grid of tiles, 6 per row.
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            settingGroups.chunked(6).forEachIndexed { r, line ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    line.forEachIndexed { c, g ->
                        val members = g.titles.mapNotNull { byTitle[it] }
                        val single = members.singleOrNull()
                        SettingTile(
                            g.icon, g.label,
                            subtitle = single?.first?.third ?: members.joinToString(" · ") { it.first.second },
                            focus = if (r == 0 && c == 0) first else null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            if (single != null) {
                                single.second()
                                version++
                            } else {
                                openGroup = g.label
                            }
                        }
                    }
                    repeat(6 - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    openGroup?.let { label ->
        val g = settingGroups.first { it.label == label }
        val dialogFocus = remember { FocusRequester() }
        AutoFocus(dialogFocus)
        AlertDialog(
            onDismissRequest = { openGroup = null },
            containerColor = VipColors.Surface,
            confirmButton = {},
            title = { Text(g.label, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    g.titles.mapNotNull { byTitle[it] }.forEachIndexed { i, (row, action) ->
                        val (icon, title, value) = row
                        SettingRow(icon, title, value, if (i == 0) dialogFocus else null) { action(); version++ }
                    }
                }
            },
        )
    }
    SettingsDialogs(picker, pinStep, { picker = it }, { pinStep = it }, { version++ })
}

private fun settingRows(
    ctx: android.content.Context,
    setPicker: (String) -> Unit,
    setPinStep: (String) -> Unit,
    changed: () -> Unit,
    io: BackupActions,
    afterBootToggle: () -> Unit,
    changePlaylist: () -> Unit,
): List<Pair<Triple<ImageVector, String, String>, () -> Unit>> {
    val refreshLabel = when (val h = Store.autoRefreshHours) {
        0 -> "Off"
        else -> "Every $h hours"
    }
    val subLabel = when (val s = Store.subtitleLanguage) {
        "" -> "Off"
        "auto" -> "Stream default"
        else -> languageName(s)
    }
    val current = Store.playlist(Store.lastPlaylistId)?.name
    val count = Store.playlists().size
    return listOf(
        Triple(Icons.Outlined.SwapHoriz, "Change playlist", (current ?: "None chosen") + if (count > 1) " · $count playlists" else "") to changePlaylist,
        Triple(Icons.Outlined.Autorenew, "Automatic playlist update", refreshLabel) to { setPicker("refresh") },
        Triple(Icons.Outlined.Refresh, "Update all playlists now", "Downloads fresh lists in the background") to {
            Store.refreshAll()
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Updating playlists…"), Toast.LENGTH_SHORT).show()
        },
        Triple(Icons.Outlined.Translate, "App language", Lang.choices.firstOrNull { it.first == Store.language }?.second ?: "Automatic") to { setPicker("lang") },
        Triple(Icons.Outlined.RecordVoiceOver, "Preferred audio language", languageName(Store.audioLanguage)) to { setPicker("audio") },
        Triple(Icons.Outlined.Subtitles, "Subtitles", subLabel) to { setPicker("subs") },
        Triple(Icons.Outlined.FormatSize, "Subtitle size", "${Store.subtitleSize}%") to { setPicker("subsize") },
        Triple(Icons.Outlined.Palette, "Subtitle colour", subColors.firstOrNull { it.first == Store.subtitleColor }?.second ?: "White") to { setPicker("subcolor") },
        Triple(Icons.Outlined.Subtitles, "Subtitle background", if (Store.subtitleBackground) "Dark box behind the text" else "Outline only") to {
            Store.subtitleBackground = !Store.subtitleBackground
        },
        Triple(Icons.Outlined.OpenInNew, "Video player", PlayerLauncher.choices.firstOrNull { it.first == Store.externalPlayer }?.second ?: "VIP Player") to { setPicker("player") },
        Triple(Icons.Outlined.SlowMotionVideo, "Player engine", PlayerLauncher.engines.firstOrNull { it.first == Store.engine }?.second ?: "Automatic") to { setPicker("engine") },
        Triple(Icons.Outlined.SkipNext, "Autoplay next episode", if (Store.autoplayNext) "On: 15 s countdown in the end credits" else "Off") to {
            Store.autoplayNext = !Store.autoplayNext
        },
        Triple(Icons.Outlined.FastForward, "Skip intro button", introLabel(Store.introSkipSeconds)) to { setPicker("intro") },
        Triple(Icons.Outlined.Tv, "Auto frame rate", if (Store.autoFrameRate) "On: the TV follows the video's frame rate" else "Off") to {
            Store.autoFrameRate = !Store.autoFrameRate
        },
        Triple(Icons.Outlined.Memory, "Buffer size", bufferChoices.firstOrNull { it.first == Store.bufferSize }?.second ?: "Normal") to { setPicker("buffer") },
        Triple(Icons.Outlined.Wifi, "Auto-reconnect", reconnectChoices.firstOrNull { it.first == Store.reconnectTries }?.second ?: "${Store.reconnectTries} tries") to { setPicker("reconnect") },
        Triple(Icons.Outlined.DeveloperBoard, "Decoder", if (Store.decoder == "software") "Software first" else "Automatic (hardware)") to { setPicker("decoder") },
        Triple(Icons.Outlined.Schedule, "TV guide time", offsetLabel(Store.epgOffsetMinutes) + if (Store.epgOffsetMinutes == 0) "" else ". Moves every programme") to { setPicker("epgoffset") },
        Triple(Icons.Outlined.VpnLock, "Proxy", com.vipplayer.app.data.AppProxy.current?.toString() ?: "Off") to { setPicker("proxy") },
        Triple(Icons.Outlined.Badge, "User agent", agentChoices.firstOrNull { it.first == Store.userAgent }?.second ?: "Custom") to { setPicker("agent") },
        Triple(Icons.Outlined.VpnKey, "TMDB key (actor photos)", if (Store.tmdbKey.isNotBlank()) "Your own key" else if (com.vipplayer.app.BuildConfig.TMDB_KEY.isNotEmpty()) "Built in. Optional: use your own key" else "Not set") to { setPicker("tmdb") },
        Triple(
            Icons.Outlined.Subtitles,
            "Subtitles from the internet",
            if (Store.subtitlesKey.isNotBlank()) "Your own OpenSubtitles key" else if (BuildConfig.OPENSUBTITLES_KEY.isNotEmpty()) "Built in. Optional: use your own key" else "Not set: add an OpenSubtitles key",
        ) to { setPicker("subskey") },
        Triple(Icons.Outlined.ColorLens, "Theme", Palettes.firstOrNull { it.id == Store.theme }?.label ?: "Black & gold") to { setPicker("theme") },
        Triple(Icons.Outlined.LiveTv, "Start on the last channel", if (Store.openLastChannel) "On: the app opens playing it" else "Off") to {
            Store.openLastChannel = !Store.openLastChannel
        },
        Triple(Icons.Outlined.PowerSettingsNew, "Open on device start", if (Store.startOnBoot) "On" else "Off") to {
            Store.startOnBoot = !Store.startOnBoot
            afterBootToggle()
        },
        Triple(Icons.Outlined.Lock, "Parental PIN", if (Store.hasPin) "On. Select to remove" else "Off. Select to set a PIN") to {
            setPinStep(if (Store.hasPin) "remove" else "set")
        },
        Triple(Icons.Outlined.Visibility, "Show hidden categories", "${Store.hiddenCount()} hidden") to {
            Store.showAllCategories()
            changed()
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("All categories are visible again"), Toast.LENGTH_SHORT).show()
        },
        Triple(Icons.Outlined.Backup, "Back up", "Saves playlists, favorites, history and settings to a file. Keep it private: it holds your logins") to { io.backup() },
        Triple(Icons.Outlined.Restore, "Restore", "Loads a backup file") to { io.restore() },
        Triple(Icons.Outlined.CleaningServices, "Clear cache", "Frees space. Lists and pictures download again") to {
            Store.clearCache(ctx)
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Cache cleared"), Toast.LENGTH_SHORT).show()
        },
        Triple(
            Icons.Outlined.Badge,
            "Device MAC",
            com.vipplayer.app.data.Panel.mac + (com.vipplayer.app.data.Panel.status?.let { s ->
                " · " + com.vipplayer.app.ui.subscriptionLine(s)
            } ?: ""),
        ) to {},
        Triple(
            Icons.Outlined.Dns,
            "Panel server",
            com.vipplayer.app.data.Panel.url.ifEmpty { "Not set" },
        ) to { setPicker("panel") },
        Triple(
            Icons.Outlined.Refresh,
            "Check for updates",
            "Version ${BuildConfig.VERSION_NAME}",
        ) to { com.vipplayer.app.Updater.manualChecks++ },
        Triple(
            Icons.Outlined.Info,
            "About",
            "VIP Player ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) · ExoPlayer ${MediaLibraryInfo.VERSION}",
        ) to {},
    )
}

@Composable
private fun SettingsDialogs(
    picker: String?,
    pinStep: String?,
    setPicker: (String?) -> Unit,
    setPinStep: (String?) -> Unit,
    changed: () -> Unit,
) {
    val ctx = LocalContext.current
    when (picker) {
        "refresh" -> ChoiceDialog(
            "Automatic playlist update",
            listOf(0 to "Off", 12 to "Every 12 hours", 24 to "Every 24 hours", 48 to "Every 2 days"),
            Store.autoRefreshHours,
            { Store.autoRefreshHours = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "audio" -> ChoiceDialog(
            "Preferred audio language",
            languages,
            Store.audioLanguage,
            { Store.audioLanguage = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "subsize" -> ChoiceDialog(
            "Subtitle size",
            listOf(75 to "Small", 100 to "Normal", 130 to "Large", 160 to "Extra large"),
            Store.subtitleSize,
            { Store.subtitleSize = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "subcolor" -> ChoiceDialog(
            "Subtitle colour",
            subColors,
            Store.subtitleColor,
            { Store.subtitleColor = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "player" -> ChoiceDialog(
            "Video player",
            PlayerLauncher.choices,
            Store.externalPlayer,
            { Store.externalPlayer = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "engine" -> ChoiceDialog(
            "Player engine",
            PlayerLauncher.engines,
            Store.engine,
            { Store.engine = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "lang" -> ChoiceDialog(
            "App language",
            Lang.choices,
            Store.language,
            { Lang.set(it); setPicker(null); changed() },
            { setPicker(null) },
        )
        "theme" -> ChoiceDialog(
            "Theme",
            Palettes.map { it.id to it.label },
            Store.theme,
            { VipColors.set(it); setPicker(null); changed() },
            { setPicker(null) },
        )
        "tmdb" -> {
            var text by remember { mutableStateOf(Store.tmdbKey) }
            AlertDialog(
                onDismissRequest = { setPicker(null) },
                containerColor = VipColors.Surface,
                title = { Text("TMDB key", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            "Used for actor photos and to find an actor's other titles. Get a free key at themoviedb.org " +
                                "(your account > Settings > API), then paste the API key or the read access token here.",
                            fontSize = 13.sp,
                            color = VipColors.TextDim,
                        )
                        Spacer(Modifier.height(10.dp))
                        TvTextField(text, { text = it }, "Key")
                    }
                },
                confirmButton = {
                    FocusBox(onClick = {
                        Store.tmdbKey = text
                        setPicker(null)
                        changed()
                    }) { Text("Save") }
                },
                dismissButton = {
                    FocusBox(onClick = {
                        Store.tmdbKey = ""
                        setPicker(null)
                        changed()
                    }) { Text("Remove") }
                },
            )
        }
        "subskey" -> {
            var text by remember { mutableStateOf(Store.subtitlesKey) }
            AlertDialog(
                onDismissRequest = { setPicker(null) },
                containerColor = VipColors.Surface,
                title = { Text("OpenSubtitles key", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            "Finds subtitles on the internet for movies and episodes (player menu > Subtitles from the internet). " +
                                "Get a free key at opensubtitles.com (your profile > API consumers), then paste it here.",
                            fontSize = 13.sp,
                            color = VipColors.TextDim,
                        )
                        Spacer(Modifier.height(10.dp))
                        TvTextField(text, { text = it }, "API key")
                    }
                },
                confirmButton = {
                    FocusBox(onClick = {
                        Store.subtitlesKey = text
                        setPicker(null)
                        changed()
                    }) { Text("Save") }
                },
                dismissButton = {
                    FocusBox(onClick = {
                        Store.subtitlesKey = ""
                        setPicker(null)
                        changed()
                    }) { Text("Remove") }
                },
            )
        }
        "panel" -> {
            var text by remember { mutableStateOf(com.vipplayer.app.data.Panel.url) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            AlertDialog(
                onDismissRequest = { setPicker(null) },
                containerColor = VipColors.Surface,
                title = { Text("Panel server", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            "The address of your provider's panel, for example https://panel.example.com. " +
                                "It sends your playlists, subscription, offers and updates.",
                            fontSize = 13.sp,
                            color = VipColors.TextDim,
                        )
                        Spacer(Modifier.height(10.dp))
                        TvTextField(text, { text = it }, "https://…", keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri)
                    }
                },
                confirmButton = {
                    FocusBox(onClick = {
                        var v = text.trim()
                        if (v.isNotEmpty() && !v.startsWith("http://") && !v.startsWith("https://")) v = "https://$v"
                        // Empty means the built-in panel, so a provider's app cannot be cut off from its panel.
                        com.vipplayer.app.data.Panel.setUrl(v.ifEmpty { null })
                        setPicker(null)
                        changed()
                        scope.launch {
                            val ok = com.vipplayer.app.data.Panel.sync()
                            if (v.isNotEmpty()) Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (ok) "Connected to the panel" else "Could not reach the panel"), Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("Save") }
                },
                dismissButton = {
                    FocusBox(onClick = {
                        com.vipplayer.app.data.Panel.setUrl(null)
                        setPicker(null)
                        changed()
                        scope.launch { com.vipplayer.app.data.Panel.sync() }
                    }) { Text("Use default") }
                },
            )
        }
        "epgoffset" -> ChoiceDialog(
            "TV guide time",
            (-24..24).map { it * 30 }.map { it to offsetLabel(it) },
            Store.epgOffsetMinutes,
            { Store.epgOffsetMinutes = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "proxy" -> {
            var address by remember { mutableStateOf(Store.proxy) }
            var user by remember { mutableStateOf(Store.proxyUser) }
            var pass by remember { mutableStateOf(Store.proxyPassword) }
            var error by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { setPicker(null) },
                containerColor = VipColors.Surface,
                title = { Text("Proxy", fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                        Text(
                            "Sends playlists, the TV guide and the streams through a proxy. " +
                                "Write it as http://host:port or socks://host:port.",
                            fontSize = 13.sp,
                            color = VipColors.TextDim,
                        )
                        Spacer(Modifier.height(10.dp))
                        TvTextField(address, { address = it; error = null }, "http://host:port", keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri)
                        Spacer(Modifier.height(6.dp))
                        TvTextField(user, { user = it }, "Username (optional)")
                        Spacer(Modifier.height(6.dp))
                        TvTextField(pass, { pass = it }, "Password (optional)", password = true)
                        error?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp)
                        }
                    }
                },
                confirmButton = {
                    FocusBox(onClick = {
                        val parsed = com.vipplayer.app.data.AppProxy.parse(address)
                        if (address.isNotBlank() && parsed == null) {
                            error = "Write it as http://host:port or socks://host:port"
                        } else {
                            Store.proxy = parsed?.toString() ?: ""
                            Store.proxyUser = user
                            Store.proxyPassword = pass
                            setPicker(null)
                            changed()
                            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(if (parsed == null) "Proxy off" else "Proxy on"), Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("Save") }
                },
                dismissButton = {
                    FocusBox(onClick = {
                        Store.proxy = ""
                        setPicker(null)
                        changed()
                    }) { Text("Turn off") }
                },
            )
        }
        "intro" -> ChoiceDialog(
            "Skip intro jumps to",
            listOf(0, 30, 60, 90, 120, 180).map { it to introLabel(it) },
            Store.introSkipSeconds,
            { Store.introSkipSeconds = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "buffer" -> ChoiceDialog("Buffer size", bufferChoices, Store.bufferSize, { Store.bufferSize = it; setPicker(null); changed() }, { setPicker(null) })
        "reconnect" -> ChoiceDialog("Auto-reconnect", reconnectChoices, Store.reconnectTries, { Store.reconnectTries = it; setPicker(null); changed() }, { setPicker(null) })
        "decoder" -> ChoiceDialog(
            "Decoder",
            listOf("auto" to "Automatic (hardware, falls back if it fails)", "software" to "Software first (fixes some glitchy streams, uses more CPU)"),
            Store.decoder,
            { Store.decoder = it; setPicker(null); changed() },
            { setPicker(null) },
        )
        "agent" -> {
            var custom by remember { mutableStateOf(false) }
            if (!custom) {
                ChoiceDialog(
                    "User agent",
                    agentChoices + ("\u0000custom" to "Custom…"),
                    if (agentChoices.any { it.first == Store.userAgent }) Store.userAgent else "\u0000custom",
                    {
                        if (it == "\u0000custom") {
                            custom = true
                        } else {
                            Store.userAgent = it; setPicker(null); changed()
                        }
                    },
                    { setPicker(null) },
                )
            } else {
                var text by remember { mutableStateOf(Store.userAgent) }
                AlertDialog(
                    onDismissRequest = { setPicker(null) },
                    containerColor = VipColors.Surface,
                    title = { Text("Custom user agent", fontWeight = FontWeight.Bold) },
                    text = {
                        Column {
                            Text("Only change this if your provider asks for a specific one.", fontSize = 13.sp, color = VipColors.TextDim)
                            Spacer(Modifier.height(10.dp))
                            TvTextField(text, { text = it }, "User agent")
                        }
                    },
                    confirmButton = {
                        FocusBox(onClick = { Store.userAgent = text; setPicker(null); changed() }) { Text("Save") }
                    },
                    dismissButton = {
                        FocusBox(onClick = { setPicker(null) }) { Text("Cancel") }
                    },
                )
            }
        }
        "subs" -> ChoiceDialog(
            "Subtitles",
            listOf("" to "Off", "auto" to "Stream default") + languages.drop(1),
            Store.subtitleLanguage,
            { Store.subtitleLanguage = it; setPicker(null); changed() },
            { setPicker(null) },
        )
    }
    when (pinStep) {
        "set" -> PinDialog("Choose a 4-digit PIN", { setPinStep(null) }) { pin ->
            Store.setPin(pin)
            setPinStep(null)
            changed()
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("PIN set. Long-press a category to lock it."), Toast.LENGTH_LONG).show()
            null
        }
        "remove" -> PinDialog("Enter your PIN to turn it off", { setPinStep(null) }) { pin ->
            if (Store.checkPin(pin)) {
                Store.setPin(null)
                setPinStep(null)
                changed()
                null
            } else {
                "Wrong PIN"
            }
        }
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, value: String, focus: FocusRequester?, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = focus,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        padding = PaddingValues(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(value, fontSize = 13.sp, color = VipColors.TextDim)
            }
        }
    }
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VipColors.Surface,
        confirmButton = {},
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            val focus = remember { FocusRequester() }
            AutoFocus(focus)
            LazyColumn {
                itemsIndexed(options) { _, (value, label) ->
                    FocusBox(
                        onClick = { onPick(value) },
                        selected = value == current,
                        focusRequester = if (value == current) focus else null,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) { Text(label) }
                }
            }
        },
    )
}
