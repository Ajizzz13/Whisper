package app.whisper.messenger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

private val IconInk = Color(0xFF0F1F1E)
private val IconPaper = Color(0xFFF4F7F5)
private val IconJade = Color(0xFF16A37A)

@Composable
fun WhisperMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 108f
        val sy = size.height / 108f

        drawRoundRect(
            color = IconInk,
            cornerRadius = CornerRadius(24f * sx, 24f * sy)
        )

        fun poly(vararg pts: Pair<Float, Float>): Path = Path().apply {
            moveTo(pts[0].first * sx, pts[0].second * sy)
            for (i in 1 until pts.size) {
                lineTo(pts[i].first * sx, pts[i].second * sy)
            }
            close()
        }

        drawPath(poly(24f to 32f, 34.5f to 32f, 45.5f to 76f, 35.5f to 76f), color = IconPaper)
        drawPath(poly(84f to 32f, 73.5f to 32f, 62.5f to 76f, 72.5f to 76f), color = IconPaper)
        drawPath(poly(35.5f to 76f, 45.5f to 76f, 58.5f to 41f, 54f to 32f, 49.5f to 41f), color = IconJade)
        drawPath(poly(72.5f to 76f, 62.5f to 76f, 49.5f to 41f, 54f to 32f, 58.5f to 41f), color = IconJade)
        drawPath(poly(49.5f to 41f, 54f to 32f, 58.5f to 41f, 54f to 53f), color = IconPaper)
    }
}
