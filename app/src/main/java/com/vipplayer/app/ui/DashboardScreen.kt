package com.vipplayer.app.ui

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.vipplayer.app.R
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextAlign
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
    LaunchedEffect(playlist.id) { Store.lastPlaylistId = playlist.id }

    fun reload() {
        if (reloading) return
        reloading = true
        Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Updating ${playlist.name}…"), Toast.LENGTH_SHORT).show()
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
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t(failed?.let { "Update failed: $it" } ?: "Playlist updated"), Toast.LENGTH_LONG).show()
        }
    }

    fun count(s: Section): String? {
        val n = if (s == Section.LIVE && playlist.channelCount >= 0 && counts == 0) {
            playlist.channelCount
        } else {
            Store.cached(playlist.id, s)?.channels?.size
        }
        return n?.let { "%,d".format(it) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            painterResource(R.drawable.home_bg), null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        val continueItems = rememberContinueItems(playlist)
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // The home fills the screen; "Continue watching" peeks below it and scrolls in with Down.
        Column(Modifier.fillMaxWidth().height(if (continueItems.isEmpty()) viewport else viewport - 30.dp).padding(horizontal = 30.dp, vertical = 14.dp)) {
            // ---- Top bar: logo | pill | clock
            Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.vip_logo), "VIP Player", modifier = Modifier.height(64.dp))
                Spacer(Modifier.width(16.dp))
                Box(Modifier.width(1.dp).height(40.dp).background(Brush.verticalGradient(listOf(Color.Transparent, VipColors.Accent, Color.Transparent))))
                Spacer(Modifier.width(16.dp))
                InfoPill(account, weather, Modifier.weight(1f)) { nav.push(Route.Offers(playlist)) }
                Spacer(Modifier.width(24.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(now, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(date, fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f))
                }
            }
            Spacer(Modifier.height(16.dp))
            // ---- Three big tiles
            Row(Modifier.weight(0.64f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BigTile(R.drawable.tile_live, Icons.Outlined.LiveTv, "Live TV", count(Section.LIVE)?.let { "$it Channels" }, first, Modifier.weight(1f).fillMaxHeight()) {
                    nav.push(Route.Browse(playlist, Section.LIVE))
                }
                BigTile(R.drawable.tile_movies, Icons.Outlined.Movie, "Movies", count(Section.MOVIES)?.let { "$it Titles" }, null, Modifier.weight(1f).fillMaxHeight()) {
                    nav.push(Route.Browse(playlist, Section.MOVIES))
                }
                BigTile(R.drawable.tile_series, Icons.Outlined.VideoLibrary, "Series", count(Section.SERIES)?.let { "$it Titles" }, null, Modifier.weight(1f).fillMaxHeight()) {
                    nav.push(Route.Browse(playlist, Section.SERIES))
                }
            }
            Spacer(Modifier.height(16.dp))
            // ---- Six small tiles
            Row(Modifier.weight(0.3f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val m = Modifier.weight(1f).fillMaxHeight()
                SmallTile(Icons.Outlined.SportsSoccer, "Sports", m) { nav.push(Route.Sports(playlist)) }
                SmallTile(Icons.Outlined.Radio, "Radio", m) { nav.push(Route.Radio(playlist)) }
                SmallTile(Icons.Outlined.StarBorder, "Favorites", m) { nav.push(Route.Favorites(playlist)) }
                SmallTile(Icons.Outlined.Person, "Account", m) { nav.push(Route.Account(playlist)) }
                SmallTile(Icons.Outlined.Settings, "Settings", m) { nav.push(Route.Settings) }
                SmallTile(Icons.Outlined.Sync, if (reloading) "Updating" else "Reload", m, busy = reloading) { reload() }
                SmallTile(Icons.Outlined.PowerSettingsNew, "Exit", m) { (ctx as? Activity)?.finishAffinity() }
            }
            Spacer(Modifier.height(6.dp))
        }
        ContinueWatchingRow(playlist, nav, continueItems, Modifier.padding(start = 30.dp, top = 4.dp, bottom = 24.dp))
        }
        }
    }
}

private val bigShape = RoundedCornerShape(22.dp)
private val smallShape = RoundedCornerShape(18.dp)

/** Large tile: themed picture, gold line icon, big title and a count pill. Focused: bright gold glowing frame. */
@Composable
private fun BigTile(
    art: Int,
    icon: ImageVector,
    title: String,
    count: String?,
    focus: FocusRequester?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    var glow by remember { mutableStateOf(false) }
    // Only the focused card grows slightly and gets a soft gold glow; animated so it feels smooth on TV remotes.
    val scale by animateFloatAsState(if (glow) 1.04f else 1f, tween(180), label = "tileScale")
    val glowDp by animateDpAsState(if (glow) 26.dp else 0.dp, tween(180), label = "tileGlow")
    FocusBox(
        onClick = onClick,
        focusRequester = focus,
        shape = bigShape,
        padding = PaddingValues(0.dp),
        modifier = modifier
            .zIndex(if (glow) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(glowDp, bigShape, ambientColor = VipColors.Accent, spotColor = VipColors.Accent),
    ) { focused ->
        LaunchedEffect(focused) { glow = focused }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Image(painterResource(art), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // Readability: dark vignette behind the centred icon/title plus a darker bottom edge.
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0x8C000000), Color(0x33000000), Color(0x00000000)))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x33000000), Color(0x00000000), Color(0x99000000)))))
            Box(
                Modifier.fillMaxSize().border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) Brush.linearGradient(listOf(Color(0xFFFFE9A8), Color(0xFFFFB300), Color(0xFFFFE9A8))) else Brush.linearGradient(MetalGold.map { it.copy(alpha = 0.45f) }),
                    bigShape,
                ),
            )
            // Sizes follow the card height so the icon, title and count pill always fit (no clipped pill on short screens).
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
                val h = maxHeight.value
                val iconDp = (h * 0.26f).coerceIn(28f, 70f).dp
                val titleSp = (h * 0.15f).coerceIn(18f, 38f)
                val pillSp = (h * 0.075f).coerceIn(11f, 15f)
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, null, Modifier.size(if (focused) iconDp * 1.1f else iconDp), tint = if (focused) VipColors.Accent2 else VipColors.Accent)
                    Spacer(Modifier.height(4.dp))
                    Text(title, color = Color.White, fontSize = titleSp.sp, lineHeight = (titleSp * 1.15f).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    if (count != null) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .background(Color(0xB3000000), RoundedCornerShape(50))
                                .border(1.dp, Brush.horizontalGradient(MetalGold), RoundedCornerShape(50))
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                count,
                                color = Color.White,
                                fontSize = pillSp.sp,
                                lineHeight = (pillSp * 1.3f).sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Small glass tile with a gold icon and a gold glow along the bottom edge. */
@Composable
private fun SmallTile(icon: ImageVector, label: String, modifier: Modifier, busy: Boolean = false, onClick: () -> Unit) {
    var glow by remember { mutableStateOf(false) }
    FocusBox(
        onClick = onClick,
        shape = smallShape,
        padding = PaddingValues(0.dp),
        modifier = modifier.shadow(if (glow) 18.dp else 0.dp, smallShape, ambientColor = VipColors.Accent, spotColor = VipColors.Accent),
    ) { focused ->
        LaunchedEffect(focused) { glow = focused }
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1C1A17), Color(0xFF0A0908))))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, Color(0x55D9B44A))))
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) Brush.linearGradient(listOf(Color(0xFFFFE9A8), Color(0xFFFFB300), Color(0xFFFFE9A8))) else Brush.verticalGradient(listOf(Color(0x40D9B44A), Color(0xCCD9B44A))),
                    smallShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 2.dp, color = VipColors.Accent)
                } else {
                    Icon(icon, null, Modifier.size(if (focused) 40.dp else 36.dp), tint = if (focused) VipColors.Accent2 else VipColors.Accent)
                }
                Spacer(Modifier.height(8.dp))
                Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun InfoPill(account: AccountInfo?, weather: WeatherNow?, modifier: Modifier, onOffers: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier.height(56.dp)
            .background(Brush.verticalGradient(GlassFill), shape)
            .border(1.dp, Brush.horizontalGradient(MetalGold), shape)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val days = account?.expires?.let { ((it - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) }
        Row(Modifier.weight(1f).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.EventAvailable, null, Modifier.size(26.dp), tint = VipColors.Accent)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Expires in", fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f))
                Text(
                    when {
                        account == null -> "…"
                        days == null -> "Unlimited"
                        days == 1L -> "1 day"
                        else -> "$days days"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
        PillDivider()
        PillPart(
            Modifier.weight(1f),
            weatherIcon(weather?.code),
            weather?.let { w -> listOf(w.city, "${w.tempC}°C").filter { it.isNotBlank() }.joinToString("  ") } ?: "Weather",
        )
        PillDivider()
        FocusBox(onClick = onOffers, shape = RoundedCornerShape(24.dp), padding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), modifier = Modifier.padding(horizontal = 8.dp)) { focused ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CardGiftcard, "Offers", Modifier.size(26.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
                Spacer(Modifier.width(10.dp))
                Text("Offers", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PillPart(modifier: Modifier, icon: ImageVector, text: String) {
    Row(modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(26.dp), tint = VipColors.Accent)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
