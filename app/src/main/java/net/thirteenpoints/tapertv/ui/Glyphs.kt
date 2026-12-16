package net.thirteenpoints.tapertv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The few icons the app needs, drawn here so no icon font or extra library comes along. */
enum class Glyph { Search, Home, Gear, Play, Pause, Next, Previous, List, Star, StarFilled, Mic, ChevronRight, ChevronDown }

/** [glyph] drawn in a 24-unit box scaled to [size]. */
@Composable
fun GlyphIcon(glyph: Glyph, color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, this.size.height / 24f, pivot = Offset.Zero) {
            drawGlyph(glyph, color)
        }
    }
}

private fun DrawScope.drawGlyph(glyph: Glyph, color: Color) {
    val line = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (glyph) {
        Glyph.Search -> {
            drawCircle(color, 6f, Offset(10.5f, 10.5f), style = line)
            drawLine(color, Offset(15f, 15f), Offset(20f, 20f), 2.4f, StrokeCap.Round)
        }
        Glyph.Home -> drawPath(
            Path().apply {
                moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f)
                moveTo(6.5f, 9.5f); lineTo(6.5f, 20f); lineTo(17.5f, 20f); lineTo(17.5f, 9.5f)
            },
            color, style = line,
        )
        Glyph.Gear -> {
            drawCircle(color, 3.2f, Offset(12f, 12f), style = line)
            for (k in 0 until 8) {
                val a = k * PI.toFloat() / 4f
                drawLine(
                    color,
                    Offset(12f + 6.2f * cos(a), 12f + 6.2f * sin(a)),
                    Offset(12f + 9f * cos(a), 12f + 9f * sin(a)),
                    2.4f, StrokeCap.Round,
                )
            }
        }
        Glyph.Play -> drawPath(Path().apply { moveTo(7f, 4.5f); lineTo(19f, 12f); lineTo(7f, 19.5f); close() }, color)
        Glyph.Pause -> {
            drawRect(color, Offset(6.5f, 5f), Size(3.6f, 14f))
            drawRect(color, Offset(13.9f, 5f), Size(3.6f, 14f))
        }
        Glyph.Next -> {
            drawPath(Path().apply { moveTo(5f, 5f); lineTo(14.5f, 12f); lineTo(5f, 19f); close() }, color)
            drawRect(color, Offset(16f, 5f), Size(3f, 14f))
        }
        Glyph.Previous -> {
            drawPath(Path().apply { moveTo(19f, 5f); lineTo(9.5f, 12f); lineTo(19f, 19f); close() }, color)
            drawRect(color, Offset(5f, 5f), Size(3f, 14f))
        }
        Glyph.List -> for (y in listOf(7f, 12f, 17f)) {
            drawLine(color, Offset(4f, y), Offset(if (y == 17f) 14f else 20f, y), 2.4f, StrokeCap.Round)
        }
        Glyph.Star, Glyph.StarFilled -> {
            val star = Path()
            for (i in 0 until 10) {
                val a = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
                val r = if (i % 2 == 0) 9f else 3.9f
                val x = 12f + r * cos(a)
                val y = 12.6f + r * sin(a)
                if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
            }
            star.close()
            if (glyph == Glyph.StarFilled) drawPath(star, color) else drawPath(star, color, style = Stroke(2f, join = StrokeJoin.Round))
        }
        Glyph.Mic -> {
            drawRoundRect(color, Offset(9f, 3f), Size(6f, 11f), androidx.compose.ui.geometry.CornerRadius(3f, 3f), style = line)
            drawArc(color, 0f, 180f, false, Offset(5.5f, 4.5f), Size(13f, 13f), style = line)
            drawLine(color, Offset(12f, 17.5f), Offset(12f, 21f), 2.4f, StrokeCap.Round)
        }
        Glyph.ChevronRight -> drawPath(Path().apply { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) }, color, style = line)
        Glyph.ChevronDown -> drawPath(Path().apply { moveTo(6f, 9.5f); lineTo(12f, 15.5f); lineTo(18f, 9.5f) }, color, style = line)
    }
}
