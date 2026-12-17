package net.thirteenpoints.tapertv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import net.thirteenpoints.tapertv.data.LiveCam
import net.thirteenpoints.tapertv.data.LiveCams
import net.thirteenpoints.tapertv.data.Shot
import net.thirteenpoints.tapertv.playback.PlayerConnection

/**
 * What the live cam is showing, for the screensaver's caption. With [video] on, the caption stays
 * off: YouTube's rules don't allow anything drawn over its player.
 */
class CamNow(val cam: LiveCam, val takenAt: Long, val video: Boolean = false)

/** A picture older than this means the cam is down; the tour moves past it. */
private const val STALE_MS = 6 * 60 * 60_000L

/**
 * The picked live cam, filling [modifier]. Pictures get a slow push-in so they never sit still;
 * video plays in YouTube's own player with nothing over it. On the tour it moves to a new place
 * every ten minutes, and straight on when a cam doesn't answer. [onFailed] fires when nothing
 * answers at all, so the caller can show something else.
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
    // The stream to play, and which cam it belongs to, so a stale one never shows for a new cam.
    var stream by remember { mutableStateOf<Pair<String, String>?>(null) }
    val showing by rememberUpdatedState(onShowing)
    val failed by rememberUpdatedState(onFailed)

    /** The tour moves past a cam that stopped answering; a picked cam hands back to the caller. */
    fun dropped(gone: LiveCam) {
        if (!touring) {
            failed()
            return
        }
        tourMisses++
        if (tourMisses >= LiveCams.all.size) failed() else camId = LiveCams.nextOnTour(gone.id, skip = setOf(gone.id)).id
    }

    if (touring) {
        LaunchedEffect(camId) {
            delay(LiveCams.TOUR_MS)
            camId = LiveCams.nextOnTour(camId).id
        }
    }
    if (cam.isVideo) {
        LaunchedEffect(cam.id) {
            val id = LiveCams.videoId(cam)
            if (id == null) {
                dropped(cam)
                return@LaunchedEffect
            }
            // Caption off first, so nothing is ever drawn over the player.
            showing(CamNow(cam, System.currentTimeMillis(), video = true))
            stream = cam.id to id
        }
    } else LaunchedEffect(cam.id, touring) {
        var misses = 0
        while (true) {
            val got = LiveCams.latest(cam, screen.widthPixels, screen.heightPixels)
            if (got != null && !(touring && System.currentTimeMillis() - got.takenAt > STALE_MS)) {
                shot = got
                misses = 0
                tourMisses = 0
                showing(CamNow(cam, got.takenAt))
            } else if (touring) {
                dropped(cam)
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
        val playing = stream?.takeIf { it.first == cam.id }?.second
        if (cam.isVideo && playing != null) {
            // A new player for each stream: YouTube's own, full screen, and nothing else here.
            key(playing) {
                YouTubePlayer(
                    playing, Modifier.fillMaxSize(),
                    onPlaying = { tourMisses = 0 },
                    onFailed = { dropped(cam) },
                )
            }
        } else if (cam.isVideo) {
            Label("Tuning in to ${cam.name}…", Modifier.align(Alignment.Center), size = 20, color = Palette.Dim)
        } else {
            StillPicture(shot) { push }
            if (shot == null) {
                Label("Tuning in to ${cam.name}…", Modifier.align(Alignment.Center), size = 20, color = Palette.Dim)
            }
        }
    }
}

/**
 * The latest picture, faded in over the last one. [push] is the slow zoom, read only while the
 * picture is drawn, so it moves the picture without recomposing anything.
 */
@Composable
private fun StillPicture(shot: Shot?, push: () -> Float) {
    Crossfade(targetState = shot, animationSpec = tween(1600), label = "cam") { s ->
        if (s != null) {
            val image = remember(s) { s.bitmap.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = if (s.fit) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val p = push()
                    val zoom = if (s.fit) 1f + (p - 1f) * 0.5f else p
                    scaleX = zoom
                    scaleY = zoom
                },
            )
        }
    }
}

/** The page address the player runs under. YouTube asks embedders to name their app here. */
private const val PLAYER_ORIGIN = "https://net.thirteenpoints.tapertv"

/**
 * YouTube's own embedded player in a web view, muted so the show plays over it, with no controls.
 * [onPlaying] fires once the stream is moving; [onFailed] fires once, on an error, a stream that
 * ends, or one that hasn't started after half a minute.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubePlayer(videoId: String, modifier: Modifier, onPlaying: () -> Unit, onFailed: () -> Unit) {
    val playingNow by rememberUpdatedState(onPlaying)
    val failedNow by rememberUpdatedState(onFailed)
    var started by remember { mutableStateOf(false) }
    var over by remember { mutableStateOf(false) }
    fun fail() {
        if (over) return
        over = true
        failedNow()
    }
    LaunchedEffect(Unit) {
        delay(30_000)
        if (!started) fail()
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                // The remote stays with TaperTV: any key ends the screensaver.
                isFocusable = false
                isFocusableInTouchMode = false
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun playing() = post {
                            if (!started) {
                                started = true
                                playingNow()
                            }
                        }

                        @JavascriptInterface
                        fun failed(code: Int) = post { fail() }
                    },
                    "TaperTV",
                )
                loadDataWithBaseURL("$PLAYER_ORIGIN/", playerPage(videoId), "text/html", "utf-8", null)
            }
        },
        onRelease = { web ->
            web.stopLoading()
            web.loadUrl("about:blank")
            web.destroy()
        },
    )
}

/** The page around the player: black, full screen, and the IFrame Player API wired to TaperTV. */
private fun playerPage(videoId: String): String = """
<!DOCTYPE html>
<html><head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>
html, body { margin: 0; height: 100%; background: #000; overflow: hidden; }
#player { position: fixed; top: 0; left: 0; width: 100%; height: 100%; border: 0; }
</style>
</head><body>
<div id="player"></div>
<script>
function onYouTubeIframeAPIReady() {
  new YT.Player('player', {
    width: '100%', height: '100%', videoId: '$videoId',
    playerVars: { autoplay: 1, mute: 1, controls: 0, disablekb: 1, fs: 0, iv_load_policy: 3,
                  playsinline: 1, rel: 0, origin: '$PLAYER_ORIGIN' },
    events: {
      onReady: function (e) { e.target.mute(); e.target.playVideo(); },
      onStateChange: function (e) {
        if (e.data === 1) TaperTV.playing();
        else if (e.data === 0) TaperTV.failed(0);
      },
      onError: function (e) { TaperTV.failed(e.data); }
    }
  });
}
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
"""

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

private fun every(cam: LiveCam): String = when {
    cam.isVideo -> "live video, full screen with no caption"
    cam.everyMin <= 1 -> "a new picture every minute"
    else -> "a new picture every ${cam.everyMin} minutes"
}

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
        ScreenTitle("Live cams", "Public cams for the screensaver, from volcano watchers, park rangers and weather satellites.")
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
