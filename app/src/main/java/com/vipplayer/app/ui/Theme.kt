package com.vipplayer.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** VIP Player look: deep charcoal surfaces with a warm coral accent. */
object VipColors {
    val Bg = Color(0xFF0D1015)
    val Surface = Color(0xFF161B22)
    val SurfaceHigh = Color(0xFF1F2630)
    val Accent = Color(0xFFFF6A3D)
    val AccentSoft = Color(0x33FF6A3D)
    val Text = Color(0xFFE9EDF2)
    val TextDim = Color(0xFF8B95A3)
}

@Composable
fun VipTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = VipColors.Accent,
            onPrimary = Color.White,
            secondary = VipColors.Accent,
            background = VipColors.Bg,
            onBackground = VipColors.Text,
            surface = VipColors.Surface,
            onSurface = VipColors.Text,
            surfaceVariant = VipColors.SurfaceHigh,
            onSurfaceVariant = VipColors.TextDim,
        ),
        content = content,
    )
}
