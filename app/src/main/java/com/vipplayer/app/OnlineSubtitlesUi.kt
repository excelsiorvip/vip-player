package com.vipplayer.app

import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.vipplayer.app.data.Channel
import com.vipplayer.app.data.OnlineSubtitles
import com.vipplayer.app.ui.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Subtitles from the internet" in both players: searches OpenSubtitles for what is
 * playing, lists what it found, downloads the one picked and hands the file to [onFile].
 */
object OnlineSubtitlesUi {
    private const val THEME = android.R.style.Theme_DeviceDefault_Dialog_Alert

    fun show(activity: ComponentActivity, ch: Channel, onFile: (File) -> Unit) {
        if (!OnlineSubtitles.available) {
            toast(activity, "Add an OpenSubtitles key in Settings > Subtitles from the internet")
            return
        }
        search(activity, OnlineSubtitles.queryFor(ch), onFile)
    }

    private fun toast(activity: ComponentActivity, msg: String) =
        Toast.makeText(activity, Lang.t(msg), Toast.LENGTH_LONG).show()

    private fun search(activity: ComponentActivity, q: OnlineSubtitles.Query, onFile: (File) -> Unit) {
        val label = q.text + (q.season?.let { " S%02d".format(it) } ?: "") + (q.episode?.let { "E%02d".format(it) } ?: "")
        toast(activity, "Searching subtitles for \"$label\"…")
        activity.lifecycleScope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { OnlineSubtitles.search(q) } }
            if (activity.isFinishing) return@launch
            found.onFailure { toast(activity, it.message ?: "Search failed") }
            val list = found.getOrNull() ?: return@launch
            val rows = ArrayList<String>()
            rows.add(Lang.t("Search with another name…"))
            list.take(40).forEach { r -> rows.add("[${r.language.uppercase()}] ${r.name}") }
            AlertDialog.Builder(activity, THEME)
                .setTitle(if (list.isEmpty()) Lang.t("No subtitles found for \"$label\"") else label)
                .setItems(rows.toTypedArray()) { _, which ->
                    if (which == 0) ask(activity, q, onFile) else fetch(activity, list[which - 1], onFile)
                }
                .show()
        }
    }

    private fun ask(activity: ComponentActivity, q: OnlineSubtitles.Query, onFile: (File) -> Unit) {
        val input = EditText(activity).apply {
            setText(q.text)
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        AlertDialog.Builder(activity, THEME)
            .setTitle(Lang.t("Movie or series name"))
            .setView(input)
            .setPositiveButton(Lang.t("Search")) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) search(activity, q.copy(text = text, year = null), onFile)
            }
            .setNegativeButton(Lang.t("Cancel"), null)
            .show()
    }

    private fun fetch(activity: ComponentActivity, r: OnlineSubtitles.Result, onFile: (File) -> Unit) {
        activity.lifecycleScope.launch {
            val f = runCatching { withContext(Dispatchers.IO) { OnlineSubtitles.download(activity.cacheDir, r) } }
            if (activity.isFinishing) return@launch
            f.onSuccess {
                onFile(it)
                toast(activity, "Subtitles added")
            }.onFailure { toast(activity, it.message ?: "Download failed") }
        }
    }
}
