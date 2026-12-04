package com.oneinbox.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.domain.Rating

/** Colors and shapes of one design (Midnight, Clarity, …) in light or dark. Sheet* = the lower sections. */
@Immutable
data class Palette(
    val id: ThemeId,
    val dark: Boolean,
    val bg: Color, val surface: Color, val surface2: Color, val line: Color,
    val text: Color, val muted: Color, val accent: Color, val onAccent: Color,
    val sheet: Color, val sheetText: Color, val sheetMuted: Color, val sheetLine: Color, val sheetSurface2: Color,
    val sheetRadius: Dp, val headWeight: FontWeight, val headFamily: FontFamily,
) {
    val important = if (dark) Color(0xFFF87171) else Color(0xFFDC2626)
    val regular = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val notImportant = if (dark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val spam = if (dark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val warn = Color(0xFFF59E0B)
    val vip = Color(0xFFD97706)
    fun rating(r: Rating?) = when (r) { Rating.IMPORTANT -> important; Rating.REGULAR -> regular; Rating.NOT -> notImportant; Rating.SPAM -> spam; null -> muted }

    /** The same palette with the lower-section ("sheet") colors swapped in. */
    fun asSheet() = copy(bg = sheet, surface = sheetSurface2, surface2 = sheetSurface2, text = sheetText, muted = sheetMuted, line = sheetLine)
}

private fun c(hex: Long) = Color(hex)

fun palette(theme: ThemeId, dark: Boolean): Palette = when (theme) {
    ThemeId.MIDNIGHT -> if (dark) Palette(theme, true, c(0xFF0B0E13), c(0xFF141922), c(0xFF1F2733), c(0xFF222A36), c(0xFFE6EAF0), c(0xFF9AA4B2), c(0xFF2DD4BF), c(0xFF04201C), c(0xFF141922), c(0xFFE6EAF0), c(0xFF9AA4B2), c(0xFF232B37), c(0xFF1F2733), 18.dp, FontWeight.Bold, FontFamily.SansSerif)
        else Palette(theme, false, c(0xFFF6F8FA), c(0xFFFFFFFF), c(0xFFEBEFF4), c(0xFFE1E6ED), c(0xFF0B0E13), c(0xFF556070), c(0xFF0F766E), c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFF0B0E13), c(0xFF556070), c(0xFFE6EAF0), c(0xFFEEF2F6), 18.dp, FontWeight.Bold, FontFamily.SansSerif)
    ThemeId.CLARITY -> if (dark) Palette(theme, true, c(0xFF0F172A), c(0xFF1E293B), c(0xFF273449), c(0xFF2C3A50), c(0xFFF1F5F9), c(0xFFA5B4C8), c(0xFF60A5FA), c(0xFF0B1220), c(0xFF1E293B), c(0xFFF1F5F9), c(0xFFA5B4C8), c(0xFF2C3A50), c(0xFF273449), 24.dp, FontWeight.Bold, FontFamily.Default)
        else Palette(theme, false, c(0xFFF4F6FA), c(0xFFFFFFFF), c(0xFFEEF2F7), c(0xFFEAEFF5), c(0xFF0F172A), c(0xFF475569), c(0xFF2563EB), c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFF0F172A), c(0xFF475569), c(0xFFEEF2F7), c(0xFFF1F5F9), 24.dp, FontWeight.Bold, FontFamily.Default)
    ThemeId.LANES -> if (dark) Palette(theme, true, c(0xFF0D0F12), c(0xFF1A1D23), c(0xFF252931), c(0xFF2D323B), c(0xFFF3F4F6), c(0xFFA1A8B3), c(0xFFF3F4F6), c(0xFF111827), c(0xFF1A1D23), c(0xFFF3F4F6), c(0xFFA1A8B3), c(0xFF2D323B), c(0xFF252931), 26.dp, FontWeight.ExtraBold, FontFamily.Default)
        else Palette(theme, false, c(0xFFEEF0F3), c(0xFFFFFFFF), c(0xFFF3F4F6), c(0xFFE5E7EB), c(0xFF111827), c(0xFF4B5563), c(0xFF111827), c(0xFFFFFFFF), c(0xFF111827), c(0xFFF9FAFB), c(0xFFA1A8B3), c(0xFF262E3B), c(0xFF1F2937), 26.dp, FontWeight.ExtraBold, FontFamily.Default)
    ThemeId.MONO -> if (dark) Palette(theme, true, c(0xFF0A0A0A), c(0xFF0A0A0A), c(0xFF1A1A1A), c(0xFF262626), c(0xFFFAFAFA), c(0xFFA3A3A3), c(0xFFFB923C), c(0xFF0A0A0A), c(0xFFF5F5F5), c(0xFF0A0A0A), c(0xFF525252), c(0xFFDDDDDD), c(0xFFE8E8E8), 0.dp, FontWeight.Black, FontFamily.SansSerif)
        else Palette(theme, false, c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFFF4F4F4), c(0xFFEBEBEB), c(0xFF0A0A0A), c(0xFF525252), c(0xFFC2410C), c(0xFFFFFFFF), c(0xFF0A0A0A), c(0xFFFAFAFA), c(0xFFA3A3A3), c(0xFF262626), c(0xFF1C1C1C), 0.dp, FontWeight.Black, FontFamily.SansSerif)
    ThemeId.CONVERSATIONS -> if (dark) Palette(theme, true, c(0xFF13111F), c(0xFF1E1B2E), c(0xFF2A2640), c(0xFF2F2A48), c(0xFFEDE9FE), c(0xFFB3ACD6), c(0xFFA78BFA), c(0xFF1E1B4B), c(0xFF1E1B2E), c(0xFFEDE9FE), c(0xFFB3ACD6), c(0xFF2F2A48), c(0xFF2A2640), 28.dp, FontWeight.ExtraBold, FontFamily.Default)
        else Palette(theme, false, c(0xFFF3F1FF), c(0xFFFFFFFF), c(0xFFE7E3FF), c(0xFFE4E0FF), c(0xFF1E1B4B), c(0xFF4C4677), c(0xFF6D28D9), c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFF1E1B4B), c(0xFF4C4677), c(0xFFEEEBFF), c(0xFFF1EEFF), 28.dp, FontWeight.ExtraBold, FontFamily.Default)
}

val LocalPalette = staticCompositionLocalOf { palette(ThemeId.MIDNIGHT, true) }

@Composable
fun OneInboxTheme(theme: ThemeId, mode: Mode, textScale: Float, content: @Composable () -> Unit) {
    val dark = when (mode) { Mode.DARK -> true; Mode.LIGHT -> false; Mode.SYSTEM -> isSystemInDarkTheme() }
    val p = palette(theme, dark)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.text,
        surface = p.surface, onSurface = p.text, surfaceVariant = p.surface2, onSurfaceVariant = p.muted,
        outline = p.line, outlineVariant = p.line, secondaryContainer = p.surface2, onSecondaryContainer = p.text,
        surfaceContainer = p.surface, surfaceContainerHigh = p.surface, surfaceContainerLow = p.surface,
        surfaceContainerHighest = p.surface2, error = p.important,
    )
    val base = Typography()
    val typography = base.copy(
        headlineSmall = TextStyle(fontFamily = p.headFamily, fontWeight = p.headWeight, fontSize = 24.sp, letterSpacing = (-0.3).sp),
        titleLarge = TextStyle(fontFamily = p.headFamily, fontWeight = p.headWeight, fontSize = 20.sp),
        titleMedium = TextStyle(fontFamily = p.headFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp),
    )
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalPalette provides p,
        LocalDensity provides Density(density.density, density.fontScale * textScale),
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography) {
            // Icons and text without an explicit colour follow the design (otherwise they default to black in dark mode).
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides p.text, content = content)
        }
    }
}
