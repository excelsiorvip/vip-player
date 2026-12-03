package com.vipplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vipplayer.app.data.Panel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val DAY = 86_400_000L

/** "Active until 3 Mar 2027", "Trial: 5 days left", … for the home screen and Settings. */
fun subscriptionLine(s: Panel.Status): String {
    val exp = s.expires
    val left = exp?.let { ((it - System.currentTimeMillis() + DAY - 1) / DAY).coerceAtLeast(0) }
    val date = exp?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) }
    return when (s.lockState) {
        "blocked" -> "Blocked"
        "inactive" -> "Not activated"
        "expired" -> "Expired"
        "trial" -> if (left != null) "Free trial: $left ${if (left == 1L) "day" else "days"} left" else "Free trial"
        else -> if (date != null) "Active until $date" else "Active"
    }
}

/** Full screen shown instead of the app while the panel locks this device. */
@Composable
fun LockScreen(s: Panel.Status) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    val (icon, title, text) = when (s.lockState) {
        "blocked" -> Triple(Icons.Outlined.Block, "This device is blocked", "Contact your provider to use VIP Player on this device.")
        "inactive" -> Triple(Icons.Outlined.Lock, "Activate this device", "Send the MAC below to your provider. The app opens by itself once it is activated.")
        else -> Triple(Icons.Outlined.Timer, "Your subscription has ended", "Send the MAC below to your provider to renew. The app opens by itself once it is renewed.")
    }
    Box(Modifier.fillMaxSize().background(VipGradient).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = VipColors.Accent, modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(16.dp))
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(text, color = VipColors.TextDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Column(
                Modifier.background(VipColors.Surface, RoundedCornerShape(14.dp)).padding(horizontal = 28.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("MAC", fontSize = 12.sp, color = VipColors.TextDim)
                Text(Panel.mac, fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = VipColors.Accent)
            }
            if (s.support.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text("Contact: ${s.support}", fontSize = 16.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(24.dp))
            FocusBox(
                onClick = {
                    if (checking) return@FocusBox
                    checking = true
                    note = null
                    scope.launch {
                        val ok = Panel.sync()
                        checking = false
                        note = when {
                            !ok -> "Could not reach the server. Check the internet connection."
                            Panel.status?.isLocked == true -> "Still not active. Try again after your provider confirms."
                            else -> null
                        }
                    }
                },
                focusRequester = focus,
                background = VipColors.SurfaceHigh,
                padding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            ) { Text(if (checking) "Checking…" else "Check again", fontWeight = FontWeight.Bold) }
            note?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = VipColors.TextDim, textAlign = TextAlign.Center)
            }
        }
    }
}

/** Messages from the panel, each shown once. */
@Composable
fun PanelMessages() {
    // Read the status so new messages show as soon as a check-in brings them.
    Panel.status ?: return
    var queue by remember(Panel.status) { mutableStateOf(Panel.unseenMessages()) }
    val m = queue.firstOrNull() ?: return
    val close = {
        Panel.markSeen(m)
        queue = queue.drop(1)
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = VipColors.Surface,
        title = { Text(m.title, fontWeight = FontWeight.Bold) },
        text = {
            val focus = remember(m.id) { FocusRequester() }
            AutoFocus(focus, m.id)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (m.body.isNotBlank()) Text(m.body)
                Row {
                    FocusBox(
                        onClick = close,
                        focusRequester = focus,
                        background = VipColors.SurfaceHigh,
                        padding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    ) { Text("OK", fontWeight = FontWeight.Bold) }
                }
            }
        },
        confirmButton = {},
    )
}
