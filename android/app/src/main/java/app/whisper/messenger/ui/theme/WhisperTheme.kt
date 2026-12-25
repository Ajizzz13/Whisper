package app.whisper.messenger.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.whisper.messenger.data.ThemeMode

data class WhisperExtraColors(
    val canvas: Color,
    val chatBackdrop: Color,
    val surface: Color,
    val elevatedSurface: Color,
    val topBar: Color,
    val onTopBar: Color,
    val onTopBarMuted: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val divider: Color,
    val outgoingBubble: Color,
    val incomingBubble: Color,
    val readTick: Color,
    val mentionLink: Color,
    val accentGreen: Color,
    val quoteHighlight: Color,
    val quoteBarSelf: Color,
    val quoteBarOther: Color
)

private val LightExtra = WhisperExtraColors(
    canvas = Color(0xFFFFFFFF),
    chatBackdrop = Color(0xFFEFEAE2),
    surface = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFF0F2F5),
    topBar = Color(0xFF008069),
    onTopBar = Color(0xFFFFFFFF),
    onTopBarMuted = Color(0xFFD9F0EA),
    primaryInk = Color(0xFF111B21),
    secondaryInk = Color(0xFF54656F),
    divider = Color(0xFFE4E8EA),
    outgoingBubble = Color(0xFFD9FDD3),
    incomingBubble = Color(0xFFFFFFFF),
    readTick = Color(0xFF53BDEB),
    mentionLink = Color(0xFF027EB5),
    accentGreen = Color(0xFF25D366),
    quoteHighlight = Color(0xFF008069).copy(alpha = 0.14f),
    quoteBarSelf = Color(0xFF06CF9C),
    quoteBarOther = Color(0xFF00A884)
)

private val DarkExtra = WhisperExtraColors(
    canvas = Color(0xFF111B21),
    chatBackdrop = Color(0xFF0B141A),
    surface = Color(0xFF111B21),
    elevatedSurface = Color(0xFF202C33),
    topBar = Color(0xFF1F2C34),
    onTopBar = Color(0xFFE9EDEF),
    onTopBarMuted = Color(0xFF8696A0),
    primaryInk = Color(0xFFE9EDEF),
    secondaryInk = Color(0xFF8696A0),
    divider = Color(0xFF222E35),
    outgoingBubble = Color(0xFF005C4B),
    incomingBubble = Color(0xFF202C33),
    readTick = Color(0xFF53BDEB),
    mentionLink = Color(0xFF53BDEB),
    accentGreen = Color(0xFF25D366),
    quoteHighlight = Color(0xFF00A884).copy(alpha = 0.22f),
    quoteBarSelf = Color(0xFF06CF9C),
    quoteBarOther = Color(0xFF53BDEB)
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF008069),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF1DAA61),
    onSecondary = Color(0xFFFFFFFF),
    background = LightExtra.canvas,
    onBackground = LightExtra.primaryInk,
    surface = LightExtra.surface,
    onSurface = LightExtra.primaryInk,
    surfaceVariant = Color(0xFFF0F2F5),
    onSurfaceVariant = LightExtra.secondaryInk,
    outline = LightExtra.divider,
    error = Color(0xFFEA0038),
    onError = Color(0xFFFFFFFF)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF00A884),
    onPrimary = Color(0xFF0B141A),
    secondary = Color(0xFF25D366),
    onSecondary = Color(0xFF0B141A),
    background = DarkExtra.canvas,
    onBackground = DarkExtra.primaryInk,
    surface = DarkExtra.surface,
    onSurface = DarkExtra.primaryInk,
    surfaceVariant = Color(0xFF202C33),
    onSurfaceVariant = DarkExtra.secondaryInk,
    outline = DarkExtra.divider,
    error = Color(0xFFF15C6D),
    onError = Color(0xFF260309)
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

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            // Top bar is dark green (#008069) in light mode and dark slate (#1F2C34) in dark mode,
            // so status bar icons always stay bright white for strong contrast.
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalWhisperColors provides extra) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
