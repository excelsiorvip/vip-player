package com.vipplayer.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import com.vipplayer.app.data.Store
import java.util.Locale

/**
 * App languages. The English text written in the code is the key; translations live in
 * res/raw/lang.tsv (English, French, Arabic, Hebrew per line, %s marks a value). Every
 * [Text] on screen goes through [t], so screens need no changes to be translated.
 * Arabic and Hebrew switch the whole layout to right-to-left.
 */
object Lang {
    /** Choices for Settings: code to the language's own name. "" = the device's language. */
    val choices = listOf(
        "" to "Automatic",
        "en" to "English",
        "fr" to "Français",
        "ar" to "العربية",
        "he" to "עברית",
    )
    private val supported = listOf("en", "fr", "ar", "he")

    /** The language in use ("en", "fr", "ar", "he"). Screens redraw when it changes. */
    var code by mutableStateOf("en")
        private set

    val rtl: Boolean get() = code == "ar" || code == "he"

    private var columns: Map<String, Map<String, String>> = emptyMap()
    private var patterns: Map<String, List<Pair<Regex, String>>> = emptyMap()
    private val cache = HashMap<String, String>()

    fun init(context: Context) {
        runCatching {
            val res = context.resources.getIdentifier("lang", "raw", context.packageName)
            if (res != 0) load(context.resources.openRawResource(res).bufferedReader(Charsets.UTF_8).readText())
        }
        apply(Store.language)
    }

    /** Reads the table: a header line "en fr ar he", then one line per text, tab-separated. */
    internal fun load(table: String) {
        val lines = table.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        if (lines.isEmpty()) return
        val head = lines.first().split('\t').map { it.trim() }
        val cols = HashMap<String, HashMap<String, String>>()
        val pats = HashMap<String, ArrayList<Pair<Regex, String>>>()
        for (line in lines.drop(1)) {
            val cells = line.split('\t').map { it.replace("\\n", "\n") }
            val en = cells.getOrNull(0) ?: continue
            if (en.isEmpty()) continue
            for (i in 1 until head.size) {
                val tr = cells.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: continue
                val lang = head[i]
                cols.getOrPut(lang) { HashMap() }[en] = tr
                // "Updated: %s channels": also matched with any value in place of %s.
                if ("%s" in en && en.replace("%s", "").count { it.isLetter() } >= 3) {
                    val rx = Regex("^" + en.split("%s").joinToString("(.*?)") { Regex.escape(it) } + "$", RegexOption.DOT_MATCHES_ALL)
                    pats.getOrPut(lang) { ArrayList() }.add(rx to tr)
                }
            }
        }
        columns = cols
        patterns = pats
        synchronized(cache) { cache.clear() }
    }

    /** "" = follow the device. */
    fun apply(choice: String) {
        val device = Locale.getDefault().language.let { if (it == "iw") "he" else it }
        code = choice.ifEmpty { device }.takeIf { it in supported } ?: "en"
        synchronized(cache) { cache.clear() }
    }

    fun set(choice: String) {
        Store.language = choice
        apply(choice)
    }

    /** [s] in the current language; unchanged when there is no translation. */
    fun t(s: String): String {
        if (code == "en" || s.isEmpty()) return s
        val table = columns[code] ?: return s
        table[s]?.let { return it }
        if (s.length > 300 || !s.any { it.isLetter() }) return s
        synchronized(cache) { cache[s] }?.let { return it }
        var out = s
        for ((rx, tr) in patterns[code].orEmpty()) {
            val m = rx.matchEntire(s) ?: continue
            var i = 0
            out = Regex("%s").replace(tr) {
                val v = m.groupValues.getOrElse(1 + i++) { "" }
                // A value that is itself a known text ("Movies") is translated too.
                Regex.escapeReplacement(table[v] ?: v)
            }
            break
        }
        synchronized(cache) {
            if (cache.size > 4000) cache.clear()
            cache[s] = out
        }
        return out
    }

    /** [s] with %s filled in, translated. */
    fun f(s: String, vararg args: Any?): String {
        var i = 0
        return Regex("%s").replace(t(s)) { Regex.escapeReplacement(args.getOrNull(i++)?.toString() ?: "") }
    }
}

/** Translated text. Same parameters as Material's Text, which it draws with. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) {
    // Reading Lang.code here redraws the text when the language changes.
    val shown = if (Lang.code == "en") text else Lang.t(text)
    androidx.compose.material3.Text(
        text = shown, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
        fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow,
        softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style,
    )
}

/** Right-to-left layout for Arabic and Hebrew. */
@Composable
fun LangDirection(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLayoutDirection provides if (Lang.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}
