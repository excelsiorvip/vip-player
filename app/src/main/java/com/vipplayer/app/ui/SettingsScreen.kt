package com.vipplayer.app.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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

private fun languageName(code: String) = languages.firstOrNull { it.first == code }?.second ?: code

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) } // bump to refresh labels
    var picker by remember { mutableStateOf<String?>(null) } // "audio" | "subs" | "refresh"
    var pinStep by remember { mutableStateOf<String?>(null) } // "set" | "remove"
    val first = remember { FocusRequester() }
    AutoFocus(first)

    val rows = remember(version) { settingRows(ctx, { picker = it }, { pinStep = it }, { version++ }) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings")
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            itemsIndexed(rows) { i, (row, action) ->
                val (icon, title, value) = row
                SettingRow(icon, title, value, if (i == 0) first else null) { action(); version++ }
            }
        }
    }
    SettingsDialogs(picker, pinStep, { picker = it }, { pinStep = it }, { version++ })
}

private fun settingRows(
    ctx: android.content.Context,
    setPicker: (String) -> Unit,
    setPinStep: (String) -> Unit,
    changed: () -> Unit,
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
    return listOf(
        Triple(Icons.Filled.Autorenew, "Automatic playlist update", refreshLabel) to { setPicker("refresh") },
        Triple(Icons.Filled.Refresh, "Update all playlists now", "Downloads fresh lists in the background") to {
            Store.refreshAll()
            Toast.makeText(ctx, "Updating playlists…", Toast.LENGTH_SHORT).show()
        },
        Triple(Icons.Filled.RecordVoiceOver, "Preferred audio language", languageName(Store.audioLanguage)) to { setPicker("audio") },
        Triple(Icons.Filled.Subtitles, "Subtitles", subLabel) to { setPicker("subs") },
        Triple(Icons.Filled.Lock, "Parental PIN", if (Store.hasPin) "On. Select to remove" else "Off. Select to set a PIN") to {
            setPinStep(if (Store.hasPin) "remove" else "set")
        },
        Triple(Icons.Filled.Visibility, "Show hidden categories", "${Store.hiddenCount()} hidden") to {
            Store.showAllCategories()
            changed()
            Toast.makeText(ctx, "All categories are visible again", Toast.LENGTH_SHORT).show()
        },
        Triple(Icons.Filled.CleaningServices, "Clear cache", "Frees space. Lists and pictures download again") to {
            Store.clearCache(ctx)
            Toast.makeText(ctx, "Cache cleared", Toast.LENGTH_SHORT).show()
        },
        Triple(
            Icons.Filled.Info,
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
            Toast.makeText(ctx, "PIN set. Long-press a category to lock it.", Toast.LENGTH_LONG).show()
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
