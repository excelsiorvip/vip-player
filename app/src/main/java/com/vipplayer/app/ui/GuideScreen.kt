package com.vipplayer.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.PlayerActivity
import com.vipplayer.app.PlayerQueue
import com.vipplayer.app.background.Alarms
import com.vipplayer.app.background.Recordings
import com.vipplayer.app.background.Reminders
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.ChannelData
import com.vipplayer.app.data.EpgEntry
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.floorHalfHour
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MIN = 60_000L
private val DP_PER_MIN = 4.dp
private val ROW_H = 58.dp
private val CHANNEL_W = 230.dp

/**
 * TV guide: channels down the side, time across. Up/Down change channel,
 * Left/Right move through programmes. OK on a programme: watch, catch up,
 * remind or record.
 */
@Composable
fun GuideScreen(playlist: Playlist, startGroup: String?, nav: Nav) {
    val ctx = LocalContext.current
    var data by remember { mutableStateOf(Store.cached(playlist.id, Section.LIVE)) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (data != null) return@LaunchedEffect
        try {
            data = Store.load(playlist, Section.LIVE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    // The whole TV guide file: once it is in memory every row fills in at once.
    var guideReady by remember { mutableStateOf(com.vipplayer.app.data.Xmltv.peek(playlist) != null) }
    LaunchedEffect(Unit) {
        if (!guideReady && Store.hasGuide(playlist)) {
            runCatching { com.vipplayer.app.data.Xmltv.get(playlist) }
            guideReady = true
        }
    }
    var group by rememberSaveable { mutableStateOf(startGroup) }
    var pickGroup by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<Pair<Channel, EpgEntry>?>(null) }

    // The window: 2 hours back (catch-up) to 22 hours ahead.
    val now = remember { System.currentTimeMillis() }
    val windowStart = remember { floorHalfHour(now) - 120 * MIN }
    val windowEnd = windowStart + 24 * 60 * MIN
    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        val px = with(density) { (DP_PER_MIN * ((now - windowStart - 30 * MIN) / MIN).toFloat()).roundToPx() }
        hScroll.scrollTo(px)
    }

    fun play(list: List<Channel>, ch: Channel) {
        val i = list.indexOfFirst { it.url == ch.url }.coerceAtLeast(0)
        PlayerQueue.set(playlist.id, list, i, live = true)
        com.vipplayer.app.PlayerLauncher.start(ctx)
    }

    Shell(playlist, nav, ShellTab.GUIDE, "TV guide") {
        val d = data
        when {
            !Store.hasGuide(playlist) -> Message("This playlist has no TV guide link. Add one (an XMLTV link from your provider) in the playlist's settings.")
            error != null -> Message("Could not load: $error")
            d == null -> Loading()
            else -> {
                val hidden = remember(d) { Store.hiddenCategories(playlist.id, Section.LIVE) }
                val locked = remember(d) {
                    Store.lockedCategories(playlist.id, Section.LIVE)
                        .filter { "${playlist.id}|LIVE|$it" !in Store.unlockedThisSession }.toSet()
                }
                val channels = remember(d, group) {
                    val g = group
                    if (g != null) d.byGroup[g] ?: emptyList() else d.channels.filter { it.group !in hidden && it.group !in locked }
                }
                Column(Modifier.fillMaxSize().padding(end = 12.dp, bottom = 10.dp)) {
                    Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                        FocusBox(
                            onClick = { pickGroup = true },
                            background = PanelColor,
                            shape = RoundedCornerShape(10.dp),
                            padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.width(CHANNEL_W - 8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(group ?: "All channels", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Icon(Icons.Filled.ArrowDropDown, null)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        TimeRuler(windowStart, windowEnd, now, hScroll, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(6.dp))
                    GuideRows(playlist, channels, guideReady, windowStart, windowEnd, hScroll, onChannel = { play(channels, it) }, onProgramme = { ch, e -> details = ch to e })
                }
                if (pickGroup) {
                    GroupPicker(d, hidden, locked, group, onPick = {
                        group = it
                        pickGroup = false
                    }, onDismiss = { pickGroup = false })
                }
            }
        }
    }

    details?.let { (ch, e) ->
        ProgrammeDialog(playlist, ch, e, onDismiss = { details = null }, onWatch = {
            details = null
            val d = data
            val g = group
            val list = if (d == null) listOf(ch) else if (g != null) d.byGroup[g] ?: listOf(ch) else d.channels
            play(list, ch)
        })
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = VipColors.Text)
    }
}

private fun Dp.timesMin(ms: Long): Dp = this * (ms / MIN).toFloat()

@Composable
private fun TimeRuler(windowStart: Long, windowEnd: Long, now: Long, hScroll: ScrollState, modifier: Modifier) {
    val width = DP_PER_MIN.timesMin(windowEnd - windowStart)
    Box(modifier.fillMaxHeight().horizontalScroll(hScroll)) {
        Box(Modifier.width(width).fillMaxHeight()) {
            var t = windowStart
            val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
            while (t < windowEnd) {
                val x = DP_PER_MIN.timesMin(t - windowStart)
                val label = if (floorHalfHour(t) % (24 * 60 * MIN) == 0L || t == windowStart) "${dayFmt.format(Date(t))} ${hm(t)}" else hm(t)
                Text(label, fontSize = 12.sp, color = VipColors.TextDim, modifier = Modifier.offset(x = x + 4.dp).align(Alignment.CenterStart))
                t += 30 * MIN
            }
            Box(
                Modifier.offset(x = DP_PER_MIN.timesMin(now - windowStart)).width(2.dp).fillMaxHeight().background(VipColors.Accent),
            )
        }
    }
}

@Composable
private fun GuideRows(
    playlist: Playlist,
    channels: List<Channel>,
    guideReady: Boolean,
    windowStart: Long,
    windowEnd: Long,
    hScroll: ScrollState,
    onChannel: (Channel) -> Unit,
    onProgramme: (Channel, EpgEntry) -> Unit,
) {
    if (channels.isEmpty()) {
        Message("No channels in this category")
        return
    }
    val first = remember { FocusRequester() }
    AutoFocus(first)
    val reminders by Reminders.list.collectAsState()
    val recordings by Recordings.list.collectAsState()
    LazyColumn(state = rememberLazyListState(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        itemsIndexed(channels, key = { _, c -> c.url }) { i, ch ->
            var list by remember(ch.url, guideReady) { mutableStateOf(Store.guideCached(playlist, ch)) }
            LaunchedEffect(ch.url, guideReady) {
                if (list != null && Store.guideComplete(playlist, ch)) return@LaunchedEffect
                delay(150) // fast scrolling skips rows that pass by
                list = Store.guide(playlist, ch)
            }
            Row(Modifier.fillMaxWidth().height(ROW_H)) {
                FocusBox(
                    onClick = { onChannel(ch) },
                    background = PanelColor,
                    shape = RoundedCornerShape(8.dp),
                    padding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.width(CHANNEL_W).fillMaxHeight(),
                ) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", fontSize = 12.sp, color = if (it) VipColors.OnAccent else VipColors.TextDim, modifier = Modifier.width(32.dp))
                        Logo(ch.logo, ch.name, 34.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(ch.name, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hScroll)) {
                    Box(Modifier.width(DP_PER_MIN.timesMin(windowEnd - windowStart)).fillMaxHeight()) {
                        val entries = list
                        val now = System.currentTimeMillis()
                        if (entries.isNullOrEmpty()) {
                            // No guide: blocks every 2 hours keep focus moving smoothly.
                            var t = windowStart
                            while (t < windowEnd) {
                                Block(
                                    if (entries == null) "Loading…" else "No information",
                                    "", t, t + 120 * MIN, windowStart, false, false, false, false, null,
                                ) { onChannel(ch) }
                                t += 120 * MIN
                            }
                        } else {
                            var firstFocus = i == 0
                            for (e in entries) {
                                if (e.end <= windowStart || e.start >= windowEnd) continue
                                val isNow = now >= e.start && now < e.end
                                val reqFocus = if (firstFocus && isNow) first else null
                                if (reqFocus != null) firstFocus = false
                                Block(
                                    e.title, hm(e.start), e.start, e.end, windowStart,
                                    isNow = isNow,
                                    past = e.end <= now,
                                    archive = e.hasArchive && e.start < now,
                                    marked = reminders.any { it.channel.url == ch.url && it.start == e.start } ||
                                        recordings.any { it.channel.url == ch.url && it.start == e.start },
                                    focus = reqFocus,
                                ) { onProgramme(ch, e) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Block(
    title: String,
    time: String,
    start: Long,
    end: Long,
    windowStart: Long,
    isNow: Boolean,
    past: Boolean,
    archive: Boolean,
    marked: Boolean,
    focus: FocusRequester?,
    onClick: () -> Unit,
) {
    val from = maxOf(start, windowStart)
    val x = DP_PER_MIN.timesMin(from - windowStart)
    val w = DP_PER_MIN.timesMin(end - from)
    if (w < 2.dp) return
    FocusBox(
        onClick = onClick,
        selected = isNow,
        focusRequester = focus,
        background = if (past) Color(0x22000000) else PanelColor,
        shape = RoundedCornerShape(6.dp),
        padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.offset(x = x).width(w - 3.dp).fillMaxHeight(),
    ) { focused ->
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (archive) Icon(Icons.Filled.History, "Catch-up", Modifier.size(13.dp).padding(end = 3.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
                if (marked) Icon(Icons.Filled.NotificationsActive, null, Modifier.size(13.dp).padding(end = 3.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
                Text(
                    title,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (focused) VipColors.OnAccent else if (past) VipColors.TextDim else VipColors.Text,
                )
            }
            if (time.isNotEmpty()) Text(time, fontSize = 11.sp, color = if (focused) VipColors.OnAccent else VipColors.TextDim, maxLines = 1)
        }
    }
}

@Composable
private fun GroupPicker(
    d: ChannelData,
    hidden: Set<String>,
    locked: Set<String>,
    current: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val groups = remember(d) { listOf<String?>(null) + d.groups.filter { it !in hidden && it !in locked } }
    val first = remember { FocusRequester() }
    AutoFocus(first)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VipColors.Surface,
        confirmButton = {},
        title = { Text("Category") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(groups) { i, g ->
                    FocusBox(
                        onClick = { onPick(g) },
                        selected = g == current,
                        focusRequester = if (i == 0) first else null,
                        modifier = Modifier.fillMaxWidth(),
                        padding = PaddingValues(12.dp),
                    ) { Text(g ?: "All channels", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        },
    )
}

/** What a programme can do: watch now, catch up, remind, record. */
@Composable
private fun ProgrammeDialog(playlist: Playlist, ch: Channel, e: EpgEntry, onDismiss: () -> Unit, onWatch: () -> Unit) {
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val isNow = now >= e.start && now < e.end
    val future = e.start > now
    val catchup = Store.catchup(playlist, ch, e)
    val reminders by Reminders.list.collectAsState()
    val recordings by Recordings.list.collectAsState()
    val hasReminder = reminders.any { it.channel.url == ch.url && it.start == e.start }
    val rec = recordings.firstOrNull { it.channel.url == ch.url && it.start == e.start && (it.status.name == "SCHEDULED" || it.status.name == "RECORDING") }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.invoke()
        pending = null
    }
    fun withNotifications(action: () -> Unit) {
        // The dialog stays open while Android asks, so the answer comes back here.
        if (Build.VERSION.SDK_INT >= 33 && !Alarms.canNotify(ctx)) {
            pending = {
                action()
                onDismiss()
            }
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
            onDismiss()
        }
    }
    val first = remember { FocusRequester() }
    AutoFocus(first)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VipColors.Surface,
        confirmButton = {},
        title = {
            Column {
                Text(e.title, fontWeight = FontWeight.Bold)
                Text(
                    "${ch.name}  ·  ${SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(e.start))}  ${hm(e.start)} - ${hm(e.end)}",
                    fontSize = 13.sp,
                    color = VipColors.TextDim,
                )
            }
        },
        text = {
            Column {
                if (e.description.isNotBlank()) {
                    Text(
                        e.description,
                        fontSize = 14.sp,
                        modifier = Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState()),
                    )
                    Spacer(Modifier.height(14.dp))
                }
                val actions = ArrayList<Pair<String, () -> Unit>>()
                if (isNow) actions.add("Watch live" to onWatch)
                if (catchup != null) {
                    actions.add(
                        (if (isNow) "Watch from the start" else "Watch (catch-up)") to {
                            onDismiss()
                            PlayerQueue.set(playlist.id, listOf(ch.copy(name = "${ch.name} · ${e.title}", url = catchup)), 0, live = false)
                            PlayerQueue.catchup = true
                            com.vipplayer.app.PlayerLauncher.start(ctx)
                        },
                    )
                }
                if (future) {
                    actions.add(
                        (if (hasReminder) "Cancel reminder" else "Remind me") to {
                            if (hasReminder) {
                                Reminders.remove(com.vipplayer.app.background.Reminder.idOf(ch.url, e.start))
                                toast(ctx, "Reminder cancelled")
                                onDismiss()
                            } else {
                                withNotifications {
                                    Reminders.add(playlist.id, ch, e)
                                    toast(ctx, "You'll get a reminder a minute before it starts")
                                }
                            }
                        },
                    )
                }
                if (isNow || future) {
                    actions.add(
                        (if (rec != null) "Cancel recording" else if (isNow) "Record now" else "Record") to {
                            if (rec != null) {
                                Recordings.stop(rec.id)
                                toast(ctx, "Recording cancelled")
                                onDismiss()
                            } else {
                                val settings = if (future) Alarms.exactAlarmSettings(ctx) else null
                                withNotifications {
                                    Recordings.add(playlist.id, ch, e.title, e.start, e.end)
                                    toast(ctx, if (isNow) "Recording until ${hm(e.end)}" else "Recording scheduled")
                                    if (settings != null) {
                                        toast(ctx, "Allow \"Alarms & reminders\" so the recording can start on time")
                                        runCatching { ctx.startActivity(settings) }
                                    }
                                }
                            }
                        },
                    )
                }
                if (catchup == null && !future && !isNow) {
                    Text("Catch-up is not available for this programme.", color = VipColors.TextDim, fontSize = 13.sp)
                }
                actions.forEachIndexed { i, (label, onClick) ->
                    FocusBox(
                        onClick = onClick,
                        focusRequester = if (i == 0) first else null,
                        background = VipColors.SurfaceHigh,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        padding = PaddingValues(12.dp),
                    ) { Text(label) }
                }
            }
        },
    )
}

private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
