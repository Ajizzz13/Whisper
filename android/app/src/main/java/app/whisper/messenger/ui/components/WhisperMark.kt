package app.whisper.messenger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

private val BrandGreenDark = Color(0xFF008069)
private val BrandGreenBright = Color(0xFF1DAA61)
private val BrandWhite = Color(0xFFFFFFFF)

@Composable
fun WhisperMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 108f
        val sy = size.height / 108f

        drawRoundRect(
            color = BrandGreenDark,
            cornerRadius = CornerRadius(24f * sx, 24f * sy)
        )

        val wave = Path().apply {
            moveTo(0f, 0f)
            lineTo(108f * sx, 0f)
            lineTo(108f * sx, 54f * sy)
            cubicTo(82f * sx, 72f * sy, 44f * sx, 82f * sy, 0f, 76f * sy)
            close()
        }
        drawPath(wave, color = BrandGreenBright)

        val bubble = Path().apply {
            moveTo(54f * sx, 26f * sy)
            cubicTo(38f * sx, 26f * sy, 26f * sx, 38f * sy, 26f * sx, 52.5f * sy)
            cubicTo(26f * sx, 57.6f * sy, 27.6f * sx, 62.3f * sy, 30.3f * sx, 66.2f * sy)
            lineTo(26.5f * sx, 80.5f * sy)
            lineTo(41.2f * sx, 76.8f * sy)
            cubicTo(45f * sx, 78.7f * sy, 49.4f * sx, 79.8f * sy, 54f * sx, 79.8f * sy)
            cubicTo(70f * sx, 79.8f * sy, 82f * sx, 68f * sy, 82f * sx, 53f * sy)
            cubicTo(82f * sx, 38f * sy, 70f * sx, 26f * sy, 54f * sx, 26f * sy)
            close()
        }
        drawPath(bubble, color = BrandWhite)

        val letterW = Path().apply {
            moveTo(37f * sx, 44.5f * sy)
            lineTo(42.5f * sx, 44.5f * sy)
            lineTo(47f * sx, 61f * sy)
            lineTo(51.5f * sx, 45.5f * sy)
            lineTo(56.5f * sx, 45.5f * sy)
            lineTo(61f * sx, 61f * sy)
            lineTo(65.5f * sx, 44.5f * sy)
            lineTo(71f * sx, 44.5f * sy)
            lineTo(63.8f * sx, 67f * sy)
            lineTo(58.6f * sx, 67f * sy)
            lineTo(54f * sx, 52.5f * sy)
            lineTo(49.4f * sx, 67f * sy)
            lineTo(44.2f * sx, 67f * sy)
            close()
        }
        drawPath(letterW, color = BrandGreenDark)
    }
}
