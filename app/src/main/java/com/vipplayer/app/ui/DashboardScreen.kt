package com.vipplayer.app.ui

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.Nav
import com.vipplayer.app.Route
import com.vipplayer.app.data.AccountInfo
import com.vipplayer.app.data.Playlist
import com.vipplayer.app.data.Section
import com.vipplayer.app.data.Store
import com.vipplayer.app.data.Weather
import com.vipplayer.app.data.WeatherNow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun clock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
private fun today(): String = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())

private val tileShape = RoundedCornerShape(20.dp)

/**
 * Playlist home. Top: logo, a pill with days left / weather / offers, and the
 * clock. Below: a tall Live tile, Movies and Series, then Sports, Account,
 * Settings, Reload and Exit.
 */
@Composable
fun DashboardScreen(playlist: Playlist, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(clock()) }
    var date by remember { mutableStateOf(today()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = clock()
            date = today()
            delay(15_000)
        }
    }
    var account by remember { mutableStateOf<AccountInfo?>(null) }
    var weather by remember { mutableStateOf<WeatherNow?>(null) }
    LaunchedEffect(playlist.id) { account = Store.account(playlist) }
    LaunchedEffect(Unit) { weather = Weather.now() }
    var reloading by remember { mutableStateOf(false) }
    var counts by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    AutoFocus(first)

    fun reload() {
        if (reloading) return
        reloading = true
        Toast.makeText(ctx, "Updating ${playlist.name}…", Toast.LENGTH_SHORT).show()
        scope.launch {
            var failed: String? = null
            for (s in Section.entries) {
                try {
                    Store.load(playlist, s, refresh = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = e.message
                }
            }
            reloading = false
            counts++
            Toast.makeText(ctx, failed?.let { "Update failed: $it" } ?: "Playlist updated", Toast.LENGTH_LONG).show()
        }
    }

    fun count(s: Section): String? {
        val n = if (s == Section.LIVE && playlist.channelCount >= 0 && counts == 0) {
            playlist.channelCount
        } else {
            Store.cached(playlist.id, s)?.channels?.size
        }
        return n?.toString()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 16.dp)) {
        // ---- Top bar
        Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
            BrandLogo()
            Spacer(Modifier.weight(1f))
            InfoPill(account, weather) { nav.push(Route.Offers(playlist)) }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(now, style = goldText(30.sp))
                Text(date, fontSize = 12.sp, color = VipColors.TextDim)
            }
        }
        Spacer(Modifier.height(18.dp))
        // ---- Tiles
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HomeTile(
                Icons.Outlined.LiveTv, "Live TV", count(Section.LIVE), big = true, focus = first,
                modifier = Modifier.weight(0.3f).fillMaxHeight(),
            ) { nav.push(Route.Browse(playlist, Section.LIVE)) }
            Column(Modifier.weight(0.7f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.weight(0.47f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    HomeTile(Icons.Outlined.Movie, "Movies", count(Section.MOVIES), wide = true, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        nav.push(Route.Browse(playlist, Section.MOVIES))
                    }
                    HomeTile(Icons.Outlined.VideoLibrary, "Series", count(Section.SERIES), wide = true, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        nav.push(Route.Browse(playlist, Section.SERIES))
                    }
                }
                Row(Modifier.weight(0.53f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    HomeTile(Icons.Outlined.SportsSoccer, "Sports", null, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        nav.push(Route.Sports(playlist))
                    }
                    HomeTile(Icons.Outlined.AccountCircle, "Account", null, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        nav.push(Route.Account(playlist))
                    }
                    HomeTile(Icons.Outlined.Settings, "Settings", null, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        nav.push(Route.Settings)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HomeTile(
                            Icons.Outlined.Autorenew, if (reloading) "Updating" else "Reload", null, small = true, busy = reloading,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) { reload() }
                        HomeTile(Icons.Outlined.PowerSettingsNew, "Exit", null, small = true, modifier = Modifier.weight(1f).fillMaxWidth()) {
                            (ctx as? Activity)?.finishAffinity()
                        }
                    }
                }
            }
        }
    }
}

/** Gold gradient text. */
private fun goldText(size: TextUnit) = TextStyle(
    brush = Brush.verticalGradient(listOf(Color(0xFFF7E7A1), Color(0xFFD9B44A), Color(0xFF9C7A2A))),
    fontSize = size,
    fontWeight = FontWeight.Bold,
)

@Composable
private fun BrandLogo() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .background(Brush.linearGradient(MetalGold))
                .padding(2.dp).clip(CircleShape).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.PlayCircle, null, tint = VipColors.Accent2, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("VIP", style = goldText(24.sp).copy(fontWeight = FontWeight.Black, letterSpacing = 3.sp))
            Text("PLAYER", fontSize = 10.sp, color = VipColors.TextDim, letterSpacing = 4.sp)
        }
    }
}

@Composable
private fun InfoPill(account: AccountInfo?, weather: WeatherNow?, onOffers: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        Modifier.height(50.dp)
            .background(Brush.verticalGradient(GlassFill), shape)
            .border(1.dp, Brush.horizontalGradient(MetalGold), shape)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val days = account?.expires?.let { ((it - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) }
        PillPart(
            Icons.Outlined.EventAvailable,
            when {
                account == null -> "Subscription"
                days == null -> "No expiry"
                days == 1L -> "1 day left"
                else -> "$days days left"
            },
        )
        PillDivider()
        PillPart(
            weatherIcon(weather?.code),
            weather?.let { w -> listOf(w.city, "${w.tempC}°C").filter { it.isNotBlank() }.joinToString("  ") } ?: "Weather",
        )
        PillDivider()
        FocusBox(onClick = onOffers, shape = RoundedCornerShape(24.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { focused ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CardGiftcard, "Offers", Modifier.size(20.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
                Spacer(Modifier.width(8.dp))
                Text("Offers", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PillPart(icon: ImageVector, text: String) {
    Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = VipColors.Accent)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PillDivider() {
    Box(Modifier.width(1.dp).height(26.dp).background(Brush.verticalGradient(listOf(Color.Transparent, VipColors.Accent, Color.Transparent))))
}

private fun weatherIcon(code: Int?): ImageVector = when (code) {
    null, 0, 1 -> Icons.Outlined.WbSunny
    in 2..48 -> Icons.Outlined.Cloud
    in 71..77, 85, 86 -> Icons.Outlined.AcUnit
    in 95..99 -> Icons.Outlined.Thunderstorm
    else -> Icons.Outlined.WaterDrop
}

/**
 * Glass tile with a thin metallic gold edge. Focused: filled with metallic
 * gold, a soft gold glow, and dark icon and text.
 */
@Composable
private fun HomeTile(
    icon: ImageVector,
    label: String,
    count: String?,
    modifier: Modifier,
    big: Boolean = false,
    wide: Boolean = false,
    small: Boolean = false,
    busy: Boolean = false,
    focus: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var glow by remember { mutableStateOf(false) }
    FocusBox(
        onClick = onClick,
        focusRequester = focus,
        shape = tileShape,
        padding = PaddingValues(0.dp),
        modifier = modifier.shadow(if (glow) 18.dp else 0.dp, tileShape, ambientColor = VipColors.Accent, spotColor = VipColors.Accent),
    ) { focused ->
        LaunchedEffect(focused) { glow = focused }
        Box(
            Modifier.fillMaxSize()
                .background(
                    if (focused) Brush.linearGradient(MetalGold) else Brush.linearGradient(listOf(Color(0xFF1B1A1E), Color(0xFF0B0B0D))),
                    tileShape,
                )
                .border(
                    1.dp,
                    if (focused) Brush.linearGradient(listOf(Color.White, Color.White)) else Brush.linearGradient(MetalGold.map { it.copy(alpha = 0.55f) }),
                    tileShape,
                ),
        ) {
            TileContent(icon, label, count, focused, big, wide, small, busy)
        }
    }
}

@Composable
private fun BoxScope.TileContent(
    icon: ImageVector,
    label: String,
    count: String?,
    focused: Boolean,
    big: Boolean,
    wide: Boolean,
    small: Boolean,
    busy: Boolean,
) {
    val fg = if (focused) Color(0xFF0A0A0A) else Color.White
    val iconTint = if (focused) Color(0xFF0A0A0A) else VipColors.Accent
    val iconSize: Dp = when {
        big -> 64.dp
        small -> 24.dp
        else -> 34.dp
    }
    when {
        small -> Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(iconSize), strokeWidth = 2.dp, color = iconTint)
            } else {
                Icon(icon, null, Modifier.size(iconSize), tint = iconTint)
            }
            Spacer(Modifier.width(8.dp))
            Text(label, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        wide -> Row(Modifier.align(Alignment.CenterStart).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            IconRing(icon, iconSize, iconTint, focused)
            Spacer(Modifier.width(18.dp))
            Column {
                Text(label, color = fg, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                if (count != null) Text(count, color = fg.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        else -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            IconRing(icon, iconSize, iconTint, focused)
            Spacer(Modifier.height(if (big) 18.dp else 10.dp))
            Text(label, color = fg, fontSize = if (big) 30.sp else 17.sp, fontWeight = FontWeight.ExtraBold)
            if (count != null) Text(count, color = fg.copy(alpha = 0.7f), fontSize = if (big) 15.sp else 12.sp)
        }
    }
}

/** Icon inside a thin gold ring: the modern line-icon look. */
@Composable
private fun IconRing(icon: ImageVector, size: Dp, tint: Color, focused: Boolean) {
    Box(
        Modifier.size(size * 1.7f).clip(CircleShape)
            .border(
                1.5.dp,
                if (focused) Brush.linearGradient(listOf(Color(0xFF0A0A0A), Color(0xFF0A0A0A))) else Brush.linearGradient(MetalGold),
                CircleShape,
            )
            .background(if (focused) Color(0x1A000000) else Color(0x14D9B44A)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size), tint = tint)
    }
}
