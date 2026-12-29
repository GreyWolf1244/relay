package com.greywolf.relay.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.greywolf.relay.R

/** Relay's palette: near-black, quiet greys and one accent (a soft signal blue). Amber only for "needs attention". */
object C {
    val Bg = Color(0xFF0A0B0F)
    val Surface = Color(0xFF121419)
    val Raised = Color(0xFF181B22)
    val Line = Color(0xFF20232B)
    val LineSoft = Color(0xFF191C23)
    val Text = Color(0xFFECEEF3)
    val Sub = Color(0xFFA3A9B6)
    val Muted = Color(0xFF6E7583)
    val Faint = Color(0xFF3A3F4A)
    val Accent = Color(0xFF8AB0FF)
    val AccentInk = Color(0xFF0B1631)
    val AccentSoft = Color(0x1F8AB0FF)
    val Warn = Color(0xFFF0C36A)
    val WarnSoft = Color(0x1FF0C36A)
    val Bad = Color(0xFFFF8F87)
    val BadSoft = Color(0x1FFF8F87)
    val Good = Color(0xFF8FE3B6)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Inter = FontFamily(inter(400), inter(500), inter(600), inter(650), inter(700))

object T {
    private fun s(size: Int, w: Int, ls: Double = 0.0, lh: TextUnit = TextUnit.Unspecified, c: Color = C.Text) =
        TextStyle(fontFamily = Inter, fontSize = size.sp, fontWeight = FontWeight(w), letterSpacing = ls.sp, lineHeight = lh, color = c)
    val display = s(30, 700, -0.8)
    val h1 = s(24, 700, -0.5)
    val title = s(16, 600, -0.15, 21.sp)
    val body = s(14, 400, 0.0, 20.sp)
    val bodyStrong = s(14, 600, -0.05, 20.sp)
    val small = s(12, 500, 0.1, 17.sp)
    val label = s(11, 650, 1.1)
    val button = s(14, 600, 0.0)
    val mono = s(12, 500, 0.0, 17.sp)
}

val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun rememberReduceMotion(): Boolean {
    val ctx = LocalContext.current
    return remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}

object Motion {
    @Composable fun <T> spring(stiff: Float = Spring.StiffnessMediumLow, damping: Float = 0.85f): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else spring(dampingRatio = damping, stiffness = stiff)
    @Composable fun <T> tween(ms: Int = 220): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else androidx.compose.animation.core.tween(ms, easing = FastOutSlowInEasing)
}

@Composable
fun RelayTheme(reduceMotion: Boolean = rememberReduceMotion(), content: @Composable () -> Unit) {
    val r = C
    val scheme = darkColorScheme(
        primary = r.Accent, onPrimary = r.AccentInk, secondary = r.Accent, background = r.Bg, surface = r.Surface,
        onBackground = r.Text, onSurface = r.Text, surfaceVariant = r.Raised, onSurfaceVariant = r.Sub, outline = r.Line,
        surfaceContainerLow = r.Surface, surfaceContainer = r.Surface, surfaceContainerHigh = r.Raised, surfaceContainerHighest = r.Raised,
        surfaceContainerLowest = r.Bg,
    )
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
