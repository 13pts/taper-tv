package net.thirteenpoints.tapertv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.thirteenpoints.tapertv.data.TapeInfo
import net.thirteenpoints.tapertv.tv.Art

private const val REEL_DEGREES_PER_MS = 0.1f

/**
 * A show's cassette, at the logo's true proportions. While [playing], the reels turn; [progress]
 * (0..1) winds tape from the left pack to the right one.
 */
@Composable
fun Cassette(tape: TapeInfo, modifier: Modifier = Modifier, playing: Boolean = false, progress: Float = 0.36f) {
    val context = LocalContext.current
    val painter = remember { Art.screenPainter(context) }
    val label = remember(tape) { painter.label(tape.artist, tape.date, tape.place) }
    // Read only while drawing, so turning reels redraw the picture without recomposing anything.
    // About 30 turns of the picture a second is plenty for a reel, and leaves the remote more room
    // than redrawing on every frame would. Paused, the reels stop where they are.
    val spin = remember { mutableFloatStateOf(0f) }
    if (playing) {
        LaunchedEffect(Unit) {
            var last = -1L
            while (true) {
                withFrameMillis { now ->
                    if (last < 0) last = now
                    val dt = now - last
                    if (dt >= 33) {
                        spin.floatValue = (spin.floatValue + REEL_DEGREES_PER_MS * dt) % 360f
                        last = now
                    }
                }
            }
        }
    }
    Spacer(
        modifier
            .aspectRatio(Art.RATIO)
            .drawBehind {
                drawIntoCanvas { canvas ->
                    val c = canvas.nativeCanvas
                    c.save()
                    c.scale(size.width / Art.W, size.height / Art.H)
                    painter.draw(c, label, spin.floatValue, progress)
                    c.restore()
                }
            }
    )
}

/**
 * A cassette on a shelf, with two lines under it. Focus lifts it inside a paper-colored ring; the
 * others sit back a touch, so the one the remote is on stands out from across the room.
 */
@Composable
fun TapeTile(
    tape: TapeInfo,
    line1: String,
    line2: String,
    width: Dp,
    onClick: () -> Unit,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    warm: (() -> Unit)? = null,
    playing: Boolean = false,
) {
    val f = rememberFocusable(onClick, requestFocus, onFocus, warm)
    val lift by animateFloatAsState(if (f.focused) 1f else 0f, tween(120), label = "lift")
    val corner = width * Art.CORNER
    Column(Modifier.width(width)) {
        Cassette(
            tape,
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val s = 1f + 0.04f * lift
                    scaleX = s
                    scaleY = s
                    translationY = -3.dp.toPx() * lift
                }
                // No clip, so the focus ring can sit outside the cassette.
                .shadow(if (f.focused) 14.dp else 5.dp, RoundedCornerShape(corner), clip = false)
                .drawWithContent {
                    drawContent()
                    val r = corner.toPx()
                    if (f.focused) {
                        val gap = 4.dp.toPx() + 1.5.dp.toPx()
                        drawRoundRect(
                            Palette.Text,
                            topLeft = Offset(-gap, -gap),
                            size = Size(size.width + gap * 2, size.height + gap * 2),
                            cornerRadius = CornerRadius(r + gap, r + gap),
                            style = Stroke(3.dp.toPx()),
                        )
                    } else {
                        drawRoundRect(Color.Black.copy(alpha = 0.12f), cornerRadius = CornerRadius(r, r))
                    }
                }
                .then(f.modifier),
            playing = playing,
        )
        Spacer(Modifier.height(10.dp))
        Label(line1, size = 15, bold = true)
        Label(line2, size = 14, color = if (f.focused) Palette.Text else Palette.Dim)
    }
}
