package net.thirteenpoints.tapertv.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import net.thirteenpoints.tapertv.data.TapeInfo
import net.thirteenpoints.tapertv.playback.Spectrum
import net.thirteenpoints.tapertv.tv.Art
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The visualizer looks you can cycle through on Now Playing. The choice is remembered. */
enum class Look(val label: String) {
    Bars("Bars"),
    Mirror("Mirror"),
    Scope("Scope"),
    Reels("Reels"),
    Meters("VU meters");

    companion object {
        fun load(context: Context): Look {
            val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("look", null)
            return values().firstOrNull { it.name == saved } ?: Bars
        }

        fun save(context: Context, look: Look) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("look", look.name).apply()
        }
    }
}

/**
 * [progress] is how far through the track we are, 0..1. The Reels look is the show's own cassette
 * ([tape]): its reels turn while it plays and tape winds across with [progress].
 */
@Composable
fun Visualizer(
    look: Look,
    progress: Float,
    modifier: Modifier = Modifier,
    tape: TapeInfo? = null,
    playing: Boolean = false,
) {
    val context = LocalContext.current
    val painter = remember { Art.screenPainter(context) }
    val label = remember(tape) {
        if (tape == null) painter.label("TaperTV", "", "") else painter.label(tape.artist, tape.date, tape.place)
    }
    val turning by rememberUpdatedState(playing)
    val levels = remember { FloatArray(Spectrum.BANDS) }
    val peaks = remember { FloatArray(Spectrum.BANDS) }
    val wave = remember { FloatArray(Spectrum.WAVE) }
    val needles = remember { FloatArray(2) }
    val spin = remember { FloatArray(1) }
    val columns = remember { BarColumns() }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                val dt = if (last == 0L) 0f else ((t - last) / 1_000_000_000f).coerceAtMost(0.1f)
                last = t
                val fresh = System.nanoTime() - Spectrum.updatedAt < 250_000_000L
                val bands = Spectrum.bands
                for (i in levels.indices) {
                    val target = if (fresh && i < bands.size) bands[i] else 0f
                    levels[i] = if (target > levels[i]) target else max(0f, levels[i] - 0.04f)
                    peaks[i] = if (levels[i] >= peaks[i]) levels[i] else max(0f, peaks[i] - 0.010f)
                }
                val source = Spectrum.wave
                for (i in wave.indices) {
                    val target = if (fresh && i < source.size) source[i] else 0f
                    wave[i] += (target - wave[i]) * 0.6f
                }
                val left = if (fresh) Spectrum.levelLeft else 0f
                val right = if (fresh) Spectrum.levelRight else 0f
                // Needles jump up quickly and fall back slowly, like the real thing.
                needles[0] += (left - needles[0]) * (if (left > needles[0]) 0.35f else 0.08f)
                needles[1] += (right - needles[1]) * (if (right > needles[1]) 0.35f else 0.08f)
                if (fresh || turning) spin[0] = (spin[0] + 100f * dt) % 360f
                frame = t
            }
        }
    }
    Canvas(modifier) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frame // reading it here is what redraws the canvas each frame
        when (look) {
            Look.Bars -> bars(levels, peaks, mirrored = false, columns)
            Look.Mirror -> bars(levels, peaks, mirrored = true, columns)
            Look.Scope -> scope(wave)
            Look.Reels -> reels(painter, label, spin[0], max(needles[0], needles[1]), progress.coerceIn(0f, 1f))
            Look.Meters -> meters(needles)
        }
    }
}

/**
 * The bar looks' segments, drawn once per size into two pictures one bar wide: every segment lit
 * (gold at the bottom to flame at the top) and every segment dark. A frame then copies one dark
 * column and one lit slice per bar, a few dozen copies instead of thousands of little rectangles.
 */
private class BarColumns {
    private var key = ""
    var lit: ImageBitmap? = null
        private set
    var dark: ImageBitmap? = null
        private set

    fun prepare(width: Int, height: Int, rows: Int, base: Float, step: Float, segHeight: Float, segGap: Float, mirrored: Boolean) {
        val k = "$width/$height/$rows/$base/$step/$segHeight/$segGap/$mirrored"
        if (k == key) return
        val litImage = ImageBitmap(width, height)
        val darkImage = ImageBitmap(width, height)
        val litCanvas = GraphicsCanvas(litImage)
        val darkCanvas = GraphicsCanvas(darkImage)
        // Hard edges, so a lit slice lands exactly on top of the dark segment under it.
        val paint = Paint().apply { isAntiAlias = false }
        val right = width.toFloat()
        for (r in 0 until rows) {
            val top = base - (r + 1) * step + segGap
            val lowTop = base + r * step + segGap
            paint.color = lerp(Palette.Gold, Palette.Flame, r.toFloat() / rows)
            litCanvas.drawRect(0f, top, right, top + segHeight, paint)
            if (mirrored) litCanvas.drawRect(0f, lowTop, right, lowTop + segHeight, paint)
            paint.color = Palette.Panel
            darkCanvas.drawRect(0f, top, right, top + segHeight, paint)
            if (mirrored) darkCanvas.drawRect(0f, lowTop, right, lowTop + segHeight, paint)
        }
        lit = litImage
        dark = darkImage
        key = k
    }
}

/** Segmented spectrum bars with falling peak caps; mirrored grows both ways from the middle. */
private fun DrawScope.bars(levels: FloatArray, peaks: FloatArray, mirrored: Boolean, columns: BarColumns) {
    val count = levels.size
    val gap = 4.dp.toPx()
    val barWidth = (size.width - gap * (count - 1)) / count
    val segHeight = 5.dp.toPx()
    val segGap = 2.dp.toPx()
    val step = segHeight + segGap
    val span = if (mirrored) size.height / 2f else size.height
    val rows = (span / step).toInt().coerceAtLeast(1)
    val base = if (mirrored) size.height / 2f else size.height
    val colWidth = ceil(barWidth).toInt()
    val colHeight = ceil(size.height).toInt()
    if (colWidth < 1 || colHeight < 1) return
    columns.prepare(colWidth, colHeight, rows, base, step, segHeight, segGap, mirrored)
    val lit = columns.lit ?: return
    val dark = columns.dark ?: return
    val whole = IntSize(colWidth, colHeight)
    for (i in 0 until count) {
        val x = (i * (barWidth + gap)).roundToInt()
        drawImage(dark, srcOffset = IntOffset.Zero, srcSize = whole, dstOffset = IntOffset(x, 0), dstSize = whole)
        val on = (levels[i] * rows).toInt().coerceIn(0, rows)
        if (on > 0) {
            // The lit segments and the gaps between them, which are see-through in the lit picture.
            val top = floor(base - on * step).toInt().coerceIn(0, colHeight)
            val bottom = ceil(if (mirrored) base + on * step else base).toInt().coerceIn(top, colHeight)
            if (bottom > top) {
                val slice = IntSize(colWidth, bottom - top)
                drawImage(lit, srcOffset = IntOffset(0, top), srcSize = slice, dstOffset = IntOffset(x, top), dstSize = slice)
            }
        }
        if (peaks[i] > 0.02f) {
            val peakRow = (peaks[i] * rows).toInt().coerceIn(0, rows - 1)
            val cap = Size(colWidth.toFloat(), segHeight * 0.6f)
            drawRect(Palette.Text, Offset(x.toFloat(), base - (peakRow + 1) * step + segGap), cap)
            if (mirrored) drawRect(Palette.Text, Offset(x.toFloat(), base + peakRow * step + segGap), cap)
        }
    }
}

/** Oscilloscope: the waveform itself as one glowing line. */
private fun DrawScope.scope(wave: FloatArray) {
    val mid = size.height / 2f
    val amp = size.height * 0.46f
    drawLine(Palette.Panel, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 1.dp.toPx())
    val path = Path()
    for (i in wave.indices) {
        val x = size.width * i / (wave.size - 1)
        val y = mid - (wave[i] * 2.2f).coerceIn(-1f, 1f) * amp
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, Palette.Flame.copy(alpha = 0.35f), style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round))
    drawPath(path, Palette.Gold, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
}

/** The show's cassette, big: reels turn while music plays, and a ring around it glows with the level. */
private fun DrawScope.reels(painter: Art.Painter, label: Art.Label, spinDegrees: Float, level: Float, progress: Float) {
    val w = min(size.width, size.height * Art.RATIO) * 0.92f
    val h = w / Art.RATIO
    val ox = (size.width - w) / 2f
    val oy = (size.height - h) / 2f
    val r = w * Art.CORNER
    val pad = 10.dp.toPx()
    drawRoundRect(
        Palette.Flame.copy(alpha = (level * 0.85f).coerceIn(0f, 1f)),
        Offset(ox - pad, oy - pad), Size(w + pad * 2, h + pad * 2), CornerRadius(r + pad, r + pad),
        style = Stroke(width = 4.dp.toPx()),
    )
    drawIntoCanvas { canvas ->
        val c = canvas.nativeCanvas
        c.save()
        c.translate(ox, oy)
        c.scale(w / Art.W, h / Art.H)
        painter.draw(c, label, spinDegrees, progress)
        c.restore()
    }
}

/** A pair of tape-deck VU meters, left and right channel. */
private fun DrawScope.meters(needles: FloatArray) {
    val gap = size.width * 0.04f
    val boxW = (size.width - gap) / 2f
    val boxH = min(size.height, boxW * 0.72f)
    val top = (size.height - boxH) / 2f
    for (m in 0 until 2) {
        val left = m * (boxW + gap)
        drawRoundRect(Palette.Text, Offset(left, top), Size(boxW, boxH), CornerRadius(12.dp.toPx(), 12.dp.toPx()))
        val pivot = Offset(left + boxW / 2f, top + boxH * 0.92f)
        val radius = boxH * 0.72f
        val arcBox = Size(radius * 2f, radius * 2f)
        val arcTopLeft = Offset(pivot.x - radius, pivot.y - radius)
        val scale = Stroke(width = 5.dp.toPx())
        // dial runs from 215 to 325 degrees across the top; the last quarter is the red zone
        drawArc(Palette.Ink, 215f, 82f, false, arcTopLeft, arcBox, style = scale)
        drawArc(Palette.Red, 297f, 28f, false, arcTopLeft, arcBox, style = scale)
        for (t in 0..10) {
            val a = (215f + 110f * t / 10f) * (PI.toFloat() / 180f)
            val inner = radius * (if (t % 5 == 0) 0.86f else 0.92f)
            drawLine(
                if (t >= 8) Palette.Red else Palette.Ink,
                Offset(pivot.x + inner * cos(a), pivot.y + inner * sin(a)),
                Offset(pivot.x + radius * cos(a), pivot.y + radius * sin(a)),
                strokeWidth = 2.dp.toPx(),
            )
        }
        val angle = (215f + 110f * needles[m].coerceIn(0f, 1f)) * (PI.toFloat() / 180f)
        drawLine(
            Palette.Ink, pivot,
            Offset(pivot.x + radius * 0.96f * cos(angle), pivot.y + radius * 0.96f * sin(angle)),
            strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round,
        )
        drawCircle(Palette.Ink, boxH * 0.05f, pivot)
    }
}
