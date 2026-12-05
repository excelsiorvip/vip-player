package com.vipplayer.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.vipplayer.app.data.Store

/** A colour theme: background gradient, surfaces and accent. */
class VipPalette(
    val id: String,
    val label: String,
    val gradient: List<Color>,
    val surface: Color,
    val surfaceHigh: Color,
    val accent: Color,
    /** Text and icons on the accent colour (focused items). */
    val onAccent: Color = Color.White,
    /** Second accent colour, for gradients on focused items and tiles. */
    val accent2: Color = accent,
)

val Palettes = listOf(
    VipPalette(
        "gold", "Black & gold",
        listOf(Color(0xFF000000), Color(0xFF07070A), Color(0xFF1C170B)),
        Color(0xFF111114), Color(0xFF1C1B1F),
        accent = Color(0xFFD9B44A), onAccent = Color(0xFF0A0A0A), accent2 = Color(0xFFF7E7A1),
    ),
    VipPalette("purple", "Purple night", listOf(Color(0xFF170B2B), Color(0xFF23103A), Color(0xFF341033)), Color(0xFF1D1030), Color(0xFF2A1A40), Color(0xFFFF6A3D)),
    VipPalette("ocean", "Ocean blue", listOf(Color(0xFF07142B), Color(0xFF0B2140), Color(0xFF0B2F4A)), Color(0xFF0E1D33), Color(0xFF172A45), Color(0xFF3DA5FF)),
    VipPalette("emerald", "Emerald", listOf(Color(0xFF061A14), Color(0xFF0A2A20), Color(0xFF0F3326)), Color(0xFF0D221B), Color(0xFF163328), Color(0xFF2ECC71)),
    VipPalette("crimson", "Crimson", listOf(Color(0xFF1A0709), Color(0xFF2A0B10), Color(0xFF3A0E14)), Color(0xFF241014), Color(0xFF34181E), Color(0xFFFF4757)),
    VipPalette("classic", "Classic dark", listOf(Color(0xFF0D1015), Color(0xFF11161D), Color(0xFF161B22)), Color(0xFF161B22), Color(0xFF1F2630), Color(0xFFFF6A3D)),
)

/** VIP Player colours. They follow the chosen theme; screens update when it changes. */
object VipColors {
    var palette by mutableStateOf(Palettes[0])

    fun load() {
        palette = Palettes.firstOrNull { it.id == Store.theme } ?: Palettes[0]
    }

    val OnAccent: Color get() = palette.onAccent
    val Accent2: Color get() = palette.accent2

    fun set(id: String) {
        Store.theme = id
        load()
    }

    val Bg: Color get() = palette.gradient.first()
    val Surface: Color get() = palette.surface
    val SurfaceHigh: Color get() = palette.surfaceHigh
    val Accent: Color get() = palette.accent
    val AccentSoft: Color get() = palette.accent.copy(alpha = 0.2f)
    val Text = Color(0xFFE9EDF2)
    val TextDim = Color(0xFF9AA3B2)
}

/** Background gradient of the current theme. */
val VipGradient: Brush
    get() = Brush.linearGradient(
        VipColors.palette.gradient,
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
    )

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
        content = { LangDirection(content) },
    )
}

/** Metallic gold, for borders, logo and focused tiles. */
val MetalGold = listOf(Color(0xFF8C6A1F), Color(0xFFD9B44A), Color(0xFFF7E7A1), Color(0xFFD9B44A), Color(0xFF8C6A1F))

/** Dark glass for tiles and panels on black. */
val GlassFill = listOf(Color(0x33FFFFFF), Color(0x0DFFFFFF))
