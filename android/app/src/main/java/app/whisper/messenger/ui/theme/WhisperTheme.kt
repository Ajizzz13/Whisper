package app.whisper.messenger.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.whisper.messenger.data.ThemeMode

data class WhisperExtraColors(
    val canvas: Color,
    val surface: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val divider: Color,
    val outgoingBubble: Color,
    val incomingBubble: Color,
    val readTick: Color
)

private val LightExtra = WhisperExtraColors(
    canvas = Color(0xFFF7F8F7),
    surface = Color(0xFFFFFFFF),
    primaryInk = Color(0xFF14211F),
    secondaryInk = Color(0xFF51625F),
    divider = Color(0xFFDDE3E0),
    outgoingBubble = Color(0xFFDCF2EA),
    incomingBubble = Color(0xFFFFFFFF),
    readTick = Color(0xFF0D7A5C)
)

private val DarkExtra = WhisperExtraColors(
    canvas = Color(0xFF0E1615),
    surface = Color(0xFF162220),
    primaryInk = Color(0xFFEEF3F1),
    secondaryInk = Color(0xFF9FB1AD),
    divider = Color(0xFF243431),
    outgoingBubble = Color(0xFF173B32),
    incomingBubble = Color(0xFF1D2C29),
    readTick = Color(0xFF2CC498)
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0D7A5C),
    onPrimary = Color(0xFFFFFFFF),
    background = LightExtra.canvas,
    onBackground = LightExtra.primaryInk,
    surface = LightExtra.surface,
    onSurface = LightExtra.primaryInk,
    surfaceVariant = Color(0xFFECEFED),
    onSurfaceVariant = LightExtra.secondaryInk,
    outline = LightExtra.divider,
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF2CC498),
    onPrimary = Color(0xFF09211A),
    background = DarkExtra.canvas,
    onBackground = DarkExtra.primaryInk,
    surface = DarkExtra.surface,
    onSurface = DarkExtra.primaryInk,
    surfaceVariant = Color(0xFF20302D),
    onSurfaceVariant = DarkExtra.secondaryInk,
    outline = DarkExtra.divider,
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410)
)

val LocalWhisperColors = staticCompositionLocalOf { LightExtra }

@Composable
fun WhisperTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val extra = if (darkTheme) DarkExtra else LightExtra
    val scheme = if (darkTheme) DarkScheme else LightScheme

    CompositionLocalProvider(LocalWhisperColors provides extra) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
