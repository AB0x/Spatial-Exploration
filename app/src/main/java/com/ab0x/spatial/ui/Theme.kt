package com.ab0x.spatial.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.ab0x.spatial.R

/**
 * Look: utility-marking paint on asphalt (dark) or concrete (light).
 * Each tool family owns one marking colour, after the code surveyors spray on the ground.
 */
class Ink(
    val dark: Boolean, val ground: Color, val slab: Color, val raised: Color, val line: Color,
    val text: Color, val dim: Color,
)

private val Asphalt = Ink(true, Color(0xFF1B1E21), Color(0xFF24282C), Color(0xFF30353A), Color(0xFF434A50), Color(0xFFF1EFE8), Color(0xFFABB1B5))
private val Concrete = Ink(false, Color(0xFFDCDDDA), Color(0xFFEBECE9), Color(0xFFF8F8F6), Color(0xFFB4B8B6), Color(0xFF1B1E21), Color(0xFF515A5F))
val LocalInk = staticCompositionLocalOf { Asphalt }

enum class Paint(private val onDark: Long, private val onLight: Long) {
    PINK(0xFFFF5C93, 0xFFC01A57), RED(0xFFFF5A47, 0xFFBE2516), ORANGE(0xFFFF8A33, 0xFFAD4A00),
    YELLOW(0xFFF7CB15, 0xFF7D6000), BLUE(0xFF4DAEFF, 0xFF0A62B0), GREEN(0xFF46CC82, 0xFF117340), PURPLE(0xFFB49AFF, 0xFF5F3DB5);

    val color: Color @Composable @ReadOnlyComposable get() = Color(if (LocalInk.current.dark) onDark else onLight)
    val raw get() = onDark.toInt()
}

private val Body = FontFamily(Font(R.font.barlow_400), Font(R.font.barlow_500, FontWeight.Medium), Font(R.font.barlow_600, FontWeight.SemiBold))
private val Sign = FontFamily(Font(R.font.barlow_condensed_500, FontWeight.Medium), Font(R.font.barlow_condensed_600, FontWeight.SemiBold), Font(R.font.barlow_condensed_700, FontWeight.Bold))

object T {
    val hero = TextStyle(fontFamily = Sign, fontWeight = FontWeight.SemiBold, fontSize = 92.sp, lineHeight = 92.sp, fontFeatureSettings = "tnum")
    val big = hero.copy(fontSize = 44.sp, lineHeight = 46.sp)
    val mid = hero.copy(fontSize = 26.sp, lineHeight = 28.sp)
    val title = TextStyle(fontFamily = Sign, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 32.sp)
    val head = title.copy(fontSize = 22.sp, lineHeight = 25.sp)
    val body = TextStyle(fontFamily = Body, fontSize = 16.sp, lineHeight = 23.sp)
    val strong = body.copy(fontWeight = FontWeight.SemiBold)
    val small = body.copy(fontSize = 14.sp, lineHeight = 19.sp)
    val data = small.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    val tick = small.copy(fontSize = 12.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum")
}

@Composable
fun SpatialTheme(content: @Composable () -> Unit) {
    val ink = if (isSystemInDarkTheme()) Asphalt else Concrete
    val scheme = if (ink.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(scheme.copy(background = ink.ground, surface = ink.slab, onSurface = ink.text, onBackground = ink.text, primary = ink.text,
        onPrimary = ink.ground, surfaceContainerHigh = ink.raised, onSurfaceVariant = ink.dim, outline = ink.line)) {
        CompositionLocalProvider(LocalInk provides ink, content = content)
    }
}
