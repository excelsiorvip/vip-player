package com.vipplayer.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.vipplayer.app.R
import com.vipplayer.app.data.Panel
import kotlinx.coroutines.launch

// The activation look is always black and gold, whatever theme the app uses.
private val Gold = Color(0xFFF2C230)
private val GoldLight = Color(0xFFFFE27A)
private val GoldDark = Color(0xFFB8860B)
private val GoldBrush = Brush.linearGradient(listOf(GoldDark, Gold, GoldLight, Gold, GoldDark))
private val ButtonBrush = Brush.verticalGradient(listOf(GoldLight, Gold, Color(0xFFE0A912)))
private val CardFill = Brush.verticalGradient(listOf(Color(0xF0141009), Color(0xF0070605)))

/**
 * Full screen shown instead of the app while the panel locks this device:
 * "Activate Your Device" with the code and a QR code to the reseller, or the
 * renew/blocked variant. Checks in every few seconds (see AppRoot) and opens
 * the app by itself once the device is activated.
 */
@Composable
fun ActivationScreen(s: Panel.Status) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    val state = s.lockState
    val renew = state == "expired"
    val title = when {
        state == "blocked" -> "Device Blocked"
        s.trialOver -> "Free Trial Expired"
        state == "expired" -> "Subscription Expired"
        else -> "Activate Your Device"
    }
    val refresh = {
        if (!checking) {
            checking = true
            note = null
            scope.launch {
                val ok = Panel.sync()
                checking = false
                note = when {
                    !ok -> "Could not reach the server. Check the internet connection."
                    Panel.status?.isLocked == true -> if (state == "blocked") "This device is still blocked." else "Not activated yet. It opens by itself as soon as it is."
                    else -> null
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            painterResource(R.drawable.home_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Laid out once at a fixed design size, then scaled to the screen, so everything
        // fits on any TV, tablet or phone without scrolling (landscape and portrait).
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val portrait = maxHeight > maxWidth
            val refW = if (portrait) 420.dp else 960.dp
            val refH = if (portrait) 820.dp else 540.dp
            val scale = minOf(maxWidth / refW, maxHeight / refH)
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, fontScale = 1f)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.size(refW, refH).padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        ActivationContent(s, state, renew, title, portrait, checking, note, focus, refresh)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivationContent(
    s: Panel.Status,
    state: String,
    renew: Boolean,
    title: String,
    portrait: Boolean,
    checking: Boolean,
    note: String?,
    focus: FocusRequester,
    refresh: () -> Unit,
) {
    // A smaller logo makes room for the "ended" line, so the screen still fits without scrolling.
    Image(painterResource(R.drawable.vip_logo), contentDescription = "VIP Player", modifier = Modifier.height(if (renew) 54.dp else 72.dp))
    Spacer(Modifier.height(4.dp))
    Text(title, fontSize = if (portrait) 26.sp else 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, textAlign = TextAlign.Center, maxLines = 1)
    Spacer(Modifier.height(8.dp))
    GlowLine(Modifier.width(if (portrait) 300.dp else 560.dp))
    if (renew) {
        Spacer(Modifier.height(6.dp))
        Text(
            if (s.trialOver) "Your free trial has ended. Contact your provider to get a subscription."
            else "Your subscription has ended. Contact your provider to renew it.",
            fontSize = 15.sp,
            color = Color(0xFFE9E3D2),
            textAlign = TextAlign.Center,
            maxLines = if (portrait) 2 else 1,
        )
        Spacer(Modifier.height(6.dp))
    } else {
        Spacer(Modifier.height(16.dp))
    }

    if (state == "blocked") {
        InfoCard(Icons.Outlined.Block, "Contact your provider to use VIP Player on this device.", s, Modifier.width(if (portrait) 380.dp else 560.dp))
    } else {
        val codeCard: @Composable (Modifier) -> Unit = { m ->
            GoldCard(m) {
                Icon(if (renew) Icons.Outlined.Timer else Icons.Outlined.Tv, null, tint = Gold, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(6.dp))
                Text(
                    if (s.trialOver) "Share this code to subscribe" else if (renew) "Share this code to renew" else "Share Code with Your Provider",
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontSize = 16.sp,
                    maxLines = 1,
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(18.dp))
                        .border(1.5.dp, GoldBrush, RoundedCornerShape(18.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 26.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        Panel.prettyCode(s.code).ifEmpty { "······" },
                        fontSize = 54.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(brush = Brush.verticalGradient(listOf(GoldLight, Gold, GoldDark))),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("MAC ${Panel.mac}", fontSize = 12.sp, color = Color(0xFFB9B2A0), maxLines = 1)
            }
        }
        val qrCard: @Composable (Modifier) -> Unit = { m ->
            GoldCard(m) {
                Box(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).border(2.dp, GoldBrush, RoundedCornerShape(14.dp)).padding(8.dp),
                ) { QrCode(Panel.contactLink(s, renew), 136.dp) }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (s.whatsapp.isNotEmpty()) "Scan with your phone" else "QR Code with Provider",
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                    )
                }
            }
        }
        if (portrait) {
            codeCard(Modifier.width(380.dp).height(216.dp))
            OrChip(Modifier.padding(vertical = 8.dp))
            qrCard(Modifier.width(280.dp).height(222.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                codeCard(Modifier.width(420.dp).height(228.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 14.dp)) {
                    VLine()
                    OrChip(Modifier.padding(vertical = 6.dp))
                    VLine()
                }
                qrCard(Modifier.width(270.dp).height(228.dp))
            }
        }
        if (s.support.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("Contact: ${s.support}", color = Color(0xFFD8D2C2), textAlign = TextAlign.Center, fontSize = 14.sp, maxLines = 1)
        }
    }

    Spacer(Modifier.height(14.dp))
    GoldButton(if (checking) "Checking…" else "Refresh", Icons.Outlined.Refresh, focus, onClick = refresh)
    // Always reserve the line, so a message never pushes the layout.
    Spacer(Modifier.height(6.dp))
    Text(note ?: "", color = Color(0xFFD8D2C2), textAlign = TextAlign.Center, fontSize = 13.sp, maxLines = 2, modifier = Modifier.height(32.dp))
}

@Composable
private fun GoldCard(modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier
            // Soft outer glow, then the bright gold rim.
            .border(6.dp, Gold.copy(alpha = 0.12f), shape)
            .padding(3.dp)
            .clip(shape)
            .background(CardFill)
            .border(2.dp, GoldBrush, shape)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
private fun InfoCard(icon: ImageVector, text: String, s: Panel.Status, modifier: Modifier) {
    GoldCard(modifier) {
        Icon(icon, null, tint = Gold, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(10.dp))
        Text(text, color = Color.White, textAlign = TextAlign.Center, fontSize = 17.sp)
        Spacer(Modifier.height(10.dp))
        Text("MAC ${Panel.mac} · Code ${Panel.prettyCode(s.code)}", fontSize = 13.sp, color = Color(0xFFB9B2A0))
        if (s.support.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Contact: ${s.support}", color = Color(0xFFD8D2C2))
        }
    }
}

@Composable
private fun OrChip(modifier: Modifier = Modifier) {
    Box(
        modifier.clip(CircleShape).border(1.5.dp, GoldBrush, CircleShape).background(Color.Black).padding(horizontal = 14.dp, vertical = 6.dp),
    ) { Text("OR", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
}

@Composable
private fun VLine() {
    Box(Modifier.width(1.dp).height(70.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Gold.copy(alpha = 0.5f), Color.Transparent))))
}

@Composable
private fun GlowLine(modifier: Modifier) {
    Box(modifier.height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, GoldLight, Gold, Color.Transparent))))
}

/** The big gold pill button; a white ring and a slight zoom show remote focus. */
@Composable
private fun GoldButton(label: String, icon: ImageVector, focus: FocusRequester, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .scale(if (focused) 1.06f else 1f)
            .widthIn(min = 280.dp)
            .focusRequester(focus)
            .clip(shape)
            .background(ButtonBrush)
            .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
            // clickable is focusable and answers the remote's OK button.
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 36.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = Color(0xFF111111), modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = Color(0xFF111111), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A QR code drawn as squares, so it stays sharp at any size. */
@Composable
fun QrCode(content: String, size: Dp, modifier: Modifier = Modifier) {
    val matrix = remember(content) {
        runCatching {
            QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8"),
            )
        }.getOrNull()
    }
    Canvas(modifier.size(size)) {
        val m = matrix ?: return@Canvas
        val cell = this.size.width / m.width
        for (y in 0 until m.height) {
            for (x in 0 until m.width) {
                if (m[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

/** Once a day during the last 3 days of a subscription: how long is left, and a QR code to renew. */
@Composable
fun ExpiryReminder() {
    val s = Panel.status ?: return
    var show by remember(s) { mutableStateOf(false) }
    LaunchedEffect(s) { show = Panel.reminderDue() }
    if (!show) return
    val close = {
        Panel.markReminded()
        show = false
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = VipColors.Surface,
        title = { Text(subscriptionLine(s).let { if (it.startsWith("Free trial")) "Your free trial ends soon" else "Your subscription ends soon" }, fontWeight = FontWeight.Bold) },
        text = {
            val focus = remember { FocusRequester() }
            AutoFocus(focus)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(daysLeftText(s))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        (if (s.whatsapp.isNotEmpty()) "Scan the code to message your provider on WhatsApp, or share " else "Share ") +
                            "code ${Panel.prettyCode(s.code)} to renew.",
                        color = VipColors.TextDim,
                    )
                    Spacer(Modifier.height(16.dp))
                    FocusBox(
                        onClick = close,
                        focusRequester = focus,
                        background = VipColors.SurfaceHigh,
                        padding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    ) { Text("OK", fontWeight = FontWeight.Bold) }
                }
                Spacer(Modifier.width(16.dp))
                Box(Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White).padding(6.dp)) {
                    QrCode(Panel.contactLink(s, renew = true), 120.dp)
                }
            }
        },
        confirmButton = {},
    )
}

private fun daysLeftText(s: Panel.Status): String {
    val exp = s.expires ?: return ""
    val hours = ((exp - System.currentTimeMillis()) / 3_600_000L).coerceAtLeast(0)
    return when {
        hours < 24 -> "It ends today."
        hours < 48 -> "It ends tomorrow."
        else -> "It ends in ${(hours + 23) / 24} days."
    }
}
