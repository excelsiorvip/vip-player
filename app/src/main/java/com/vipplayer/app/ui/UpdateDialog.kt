package com.vipplayer.app.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.vipplayer.app.Updater
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/** Checks at app start (and when the admin panel publishes a version); shows "Update available". */
@Composable
fun UpdateCheck() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    // TV boxes keep the app open for days, so check whenever it comes back to the screen and
    // every few hours while it stays open, not only once at start-up.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(com.vipplayer.app.data.Panel.status?.update?.versionCode) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                if (!downloading) Updater.check()?.let { update = it }
                kotlinx.coroutines.delay(6 * 60 * 60_000L)
            }
        }
    }
    // Settings > Check for updates.
    val manual = Updater.manualChecks
    LaunchedEffect(manual) {
        if (manual == 0) return@LaunchedEffect
        val found = Updater.check()
        if (found != null) update = found
        else Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("You have the latest version"), Toast.LENGTH_LONG).show()
    }
    val u = update ?: return

    fun start() {
        if (downloading) return
        if (!Updater.canInstall(ctx)) {
            Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Allow VIP Player to install updates, then press Update again"), Toast.LENGTH_LONG).show()
            Updater.openInstallPermission(ctx)
            return
        }
        downloading = true
        scope.launch {
            try {
                val file = Updater.download(ctx, u) { progress = it }
                Updater.install(ctx, file)
                update = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, com.vipplayer.app.ui.Lang.t("Update failed: ${e.message}"), Toast.LENGTH_LONG).show()
            } finally {
                downloading = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!downloading && !u.force) update = null },
        properties = DialogProperties(dismissOnClickOutside = !downloading && !u.force, dismissOnBackPress = !u.force),
        containerColor = VipColors.Surface,
        confirmButton = {},
        title = { Text("Update available", fontWeight = FontWeight.Bold) },
        text = {
            val focus = remember { FocusRequester() }
            AutoFocus(focus)
            Column {
                Text(
                    if (u.force) "Version ${u.versionName} is required. The app downloads it and opens the installer."
                    else "Version ${u.versionName} is ready. The app downloads it and opens the installer.",
                )
                if (u.notes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(u.notes, color = VipColors.TextDim)
                }
                Spacer(Modifier.height(16.dp))
                if (downloading) {
                    if (progress >= 0f) {
                        LinearProgressIndicator(progress = { progress }, color = VipColors.Accent, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(color = VipColors.Accent, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Downloading…", color = VipColors.TextDim)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FocusBox(
                            onClick = { start() },
                            focusRequester = focus,
                            background = VipColors.SurfaceHigh,
                            padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        ) { Text("Update now", fontWeight = FontWeight.Bold) }
                        if (!u.force) {
                            FocusBox(
                                onClick = { update = null },
                                padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            ) { Text("Later") }
                        }
                    }
                }
            }
        },
    )
}
