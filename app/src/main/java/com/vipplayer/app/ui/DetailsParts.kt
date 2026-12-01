package com.vipplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vipplayer.app.data.MediaInfo

@Composable
fun PosterImage(url: String, width: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.width(width).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(VipColors.SurfaceHigh),
    ) {
        if (url.startsWith("http")) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** "2021 · Drama · 1h 52m · ★ 7.4" from whatever the provider sent. */
fun metaLine(info: MediaInfo): String = listOfNotNull(
    info.year.ifEmpty { null },
    info.genre.ifEmpty { null },
    info.duration.ifEmpty { null },
    info.rating.takeIf { it.isNotEmpty() && it != "0" }?.let { "★ $it" },
).joinToString("  ·  ")

@Composable
fun ActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    focus: FocusRequester? = null,
    primary: Boolean = false,
) {
    FocusBox(
        onClick = onClick,
        focusRequester = focus,
        background = if (primary) VipColors.AccentSoft else VipColors.SurfaceHigh,
        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.width(8.dp))
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Opens the trailer in YouTube (or any app or browser that can show it). */
@Composable
fun TrailerButton(url: String, focus: FocusRequester? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ActionButton(androidx.compose.material.icons.Icons.Filled.Movie, "Trailer", {
        try {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(ctx, "Install YouTube to watch trailers", android.widget.Toast.LENGTH_LONG).show()
        }
    }, focus)
}
