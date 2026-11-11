package app.clipforge.core.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** "Dark Pro" design system (selected in design/DESIGN_COMPARISON.md). */
object Cf {
    val Bg = Color(0xFF0E0F13); val Panel = Color(0xFF16181E); val Panel2 = Color(0xFF1E2129); val Line = Color(0xFF2A2E38)
    val Text = Color(0xFFE8EAF0); val Muted = Color(0xFF7B8294); val Accent = Color(0xFF4F9DFF); val Playhead = Color(0xFFFF5A5F)
    val Ok = Color(0xFF34D399); val Warn = Color(0xFFF59E0B); val Danger = Color(0xFFEF4444)
    val VideoClip = Color(0xFF3B6FD4); val ImageClip = Color(0xFF8B5CF6); val AudioClip = Color(0xFF12806A); val TextClip = Color(0xFFD08A1E); val StickerClip = Color(0xFFD0457A)
    val ExportBrush = Brush.horizontalGradient(listOf(Color(0xFF4F9DFF), Color(0xFF8B5CF6), Color(0xFFFF5A5F)))
}

private val scheme = darkColorScheme(
    primary = Cf.Accent, onPrimary = Color(0xFF001226), secondary = Cf.Ok, tertiary = Cf.Playhead,
    background = Cf.Bg, onBackground = Cf.Text, surface = Cf.Panel, onSurface = Cf.Text,
    surfaceVariant = Cf.Panel2, onSurfaceVariant = Cf.Muted, outline = Cf.Line, outlineVariant = Cf.Line, error = Cf.Danger,
    surfaceContainer = Cf.Panel, surfaceContainerHigh = Cf.Panel2, surfaceContainerHighest = Cf.Panel2,
)

private val type = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 10.sp, letterSpacing = 0.4.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp),
)

@Composable
fun ClipForgeTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = type, content = content)
