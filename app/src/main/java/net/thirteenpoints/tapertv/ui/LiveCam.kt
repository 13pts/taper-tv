package net.thirteenpoints.tapertv.ui

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.thirteenpoints.tapertv.data.LiveCam
import net.thirteenpoints.tapertv.data.LiveCams
import net.thirteenpoints.tapertv.data.Shot
import net.thirteenpoints.tapertv.playback.PlayerConnection

/** What the live cam is showing, for the screensaver's caption. */
class CamNow(val cam: LiveCam, val takenAt: Long)

/** A picture older than this means the cam is down; the tour moves past it. */
private const val STALE_MS = 6 * 60 * 60_000L

/**
 * The picked live cam, filling [modifier], with a slow push-in so the picture never sits still.
 * On the tour it moves to a new place every ten minutes, and straight on when a cam doesn't
 * answer. [onFailed] fires when nothing answers at all, so the caller can show something else.
 */
@Composable
fun LiveCamBackdrop(
    modifier: Modifier = Modifier,
    onShowing: (CamNow) -> Unit = {},
    onFailed: () -> Unit = {},
) {
    val context = LocalContext.current
    val screen = context.resources.displayMetrics
    val choice = LiveCams.choice
    val touring = choice == LiveCams.TOUR
    var camId by remember(choice) { mutableStateOf(if (touring) LiveCams.nextOnTour(null).id else choice) }
    val cam = LiveCams.byId(camId) ?: LiveCams.all.first()
    // Kept across cams, so the old picture stays up until the new one fades in over it.
    var shot by remember { mutableStateOf<Shot?>(null) }
    var tourMisses by remember { mutableIntStateOf(0) }
    val showing by rememberUpdatedState(onShowing)
    val failed by rememberUpdatedState(onFailed)

    if (touring) {
        LaunchedEffect(camId) {
            delay(LiveCams.TOUR_MS)
            camId = LiveCams.nextOnTour(camId).id
        }
    }
    LaunchedEffect(cam.id, touring) {
        var misses = 0
        while (true) {
            val got = LiveCams.latest(cam, screen.widthPixels, screen.heightPixels)
            val down = got == null || (touring && System.currentTimeMillis() - got.takenAt > STALE_MS)
            if (!down && got != null) {
                shot = got
                misses = 0
                tourMisses = 0
                showing(CamNow(cam, got.takenAt))
            } else if (touring) {
                tourMisses++
                if (tourMisses >= LiveCams.all.size) {
                    failed()
                } else {
                    camId = LiveCams.nextOnTour(cam.id, skip = setOf(cam.id)).id
                }
                return@LaunchedEffect
            } else {
                misses++
                // A cam that has never answered gets three tries; one that has keeps its last picture.
                if (shot == null && misses >= 3) {
                    failed()
                    return@LaunchedEffect
                }
            }
            delay(LiveCams.checkEveryMs(cam))
        }
    }

    val push by rememberInfiniteTransition(label = "push").animateFloat(
        initialValue = 1f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(90_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "zoom",
    )
    Box(modifier.background(Color.Black)) {
        Crossfade(targetState = shot, animationSpec = tween(1600), label = "cam") { s ->
            if (s != null) {
                val image = remember(s) { s.bitmap.asImageBitmap() }
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = if (s.fit) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        // Read here, so the push-in moves the picture without redrawing it.
                        val zoom = if (s.fit) 1f + (push - 1f) * 0.5f else push
                        scaleX = zoom
                        scaleY = zoom
                    },
                )
            }
        }
        if (shot == null) {
            Label("Tuning in to ${cam.name}…", Modifier.align(Alignment.Center), size = 20, color = Palette.Dim)
        }
    }
}

/** "just now", "4 min ago", "2 hr ago", "3 days ago". */
fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = ((now - at) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1L -> "just now"
        minutes < 60L -> "$minutes min ago"
        minutes < 48L * 60L -> "${minutes / 60L} hr ago"
        else -> "${minutes / (24L * 60L)} days ago"
    }
}

private fun every(cam: LiveCam): String =
    if (cam.everyMin <= 1) "a new picture every minute" else "a new picture every ${cam.everyMin} minutes"

/** Picks a cam (or the tour) and makes the screensaver use it. */
private fun pick(context: Context, id: String) {
    LiveCams.choose(id)
    SaverMode.save(context, SaverMode.LiveCam)
}

/** The cams to pick from, by group, with the tour first. */
@Composable
fun LiveCamsScreen(player: PlayerConnection) {
    val context = LocalContext.current
    val choice = LiveCams.choice
    val mem = rememberFocusMemory("cam-$choice")
    // Worked out once per visit: which places are dark right now.
    val now = remember { System.currentTimeMillis() }
    Column {
        ScreenTitle("Live cams", "Public webcams for the screensaver, from park rangers, volcano watchers and weather satellites.")
        if (player.hasMedia) {
            Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(
                    "Watch it now",
                    onClick = {
                        SaverMode.save(context, SaverMode.LiveCam)
                        Idle.start()
                    },
                    icon = Glyph.Play,
                    requestFocus = mem.wants("watch"),
                    onFocus = { mem.mark("watch") },
                )
            }
        }
        LazyColumn(state = rememberLazyListState(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                RowItem(
                    "Tour",
                    subtitle = "A new place every 10 minutes, wherever the sun is up",
                    trailing = if (choice == LiveCams.TOUR) "On" else "",
                    selected = choice == LiveCams.TOUR,
                    onClick = { pick(context, LiveCams.TOUR) },
                    requestFocus = mem.wants("cam-tour"),
                    onFocus = { mem.mark("cam-tour") },
                )
            }
            LiveCam.Group.values().forEach { group ->
                item { SectionTitle(group.label, Modifier.padding(top = 10.dp)) }
                items(LiveCams.all.filter { it.group == group }, key = { it.id }) { cam ->
                    val on = choice == cam.id
                    val k = "cam-" + cam.id
                    RowItem(
                        cam.name,
                        subtitle = "${cam.place}. ${cam.credit}, ${every(cam)}.",
                        trailing = when {
                            on -> "On"
                            !LiveCams.lit(cam, now) -> "Dark now"
                            else -> ""
                        },
                        selected = on,
                        onClick = { pick(context, cam.id) },
                        requestFocus = mem.wants(k),
                        onFocus = { mem.mark(k) },
                    )
                }
            }
        }
    }
}
