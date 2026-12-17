package net.thirteenpoints.tapertv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.thirteenpoints.tapertv.data.LiveCams
import net.thirteenpoints.tapertv.data.Recording
import net.thirteenpoints.tapertv.playback.PlayerConnection
import kotlin.math.max

@Composable
fun NowPlayingScreen(player: PlayerConnection, nav: Nav) {
    val listState = rememberLazyListState()
    val context = LocalContext.current
    var look by remember { mutableStateOf(Look.load(context)) }
    var saver by remember { mutableStateOf(SaverMode.load(context)) }
    // Keep the playing track in view as the show moves along.
    LaunchedEffect(player.trackIndex) {
        if (player.trackIndex >= 0) runCatching { listState.animateScrollToItem(max(0, player.trackIndex - 2)) }
    }
    val fraction = if (player.durationMs > 0) {
        (player.positionMs.toFloat() / player.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val tape = player.tape

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(0.58f).fillMaxHeight().padding(end = 30.dp)) {
            Label(player.trackTitle.ifBlank { "Nothing queued" }, size = 30, weight = FontWeight.Bold, maxLines = 2)
            if (tape != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Label(tape.artist, size = 20, display = true)
                    Spacer(Modifier.width(12.dp))
                    Label(
                        listOf(Dates.medium(tape.date), tape.place).filter { it.isNotBlank() }.joinToString(", "),
                        size = 16, color = Palette.Dim,
                    )
                }
            } else {
                Label(player.showLine, size = 16, color = Palette.Dim)
            }

            Visualizer(
                look, fraction,
                Modifier.fillMaxWidth().weight(1f).padding(vertical = 18.dp),
                tape = tape, playing = player.isPlaying,
            )

            ProgressLine(fraction, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Label(clock(player.positionMs / 1000), size = 15, color = Palette.Dim)
                Spacer(Modifier.weight(1f))
                if (player.isBuffering) Label("Buffering…", size = 15, color = Palette.Gold)
                Spacer(Modifier.weight(1f))
                Label(clock(player.durationMs / 1000), size = 15, color = Palette.Dim)
            }
            player.error?.let { Label(it, size = 15, color = Palette.Flame, maxLines = 2, modifier = Modifier.padding(top = 4.dp)) }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconKey(Glyph.Previous, { player.previous() }, Modifier.size(56.dp, 44.dp))
                Chip("−30s", onClick = { player.seekBy(-30_000) })
                IconKey(
                    if (player.isPlaying) Glyph.Pause else Glyph.Play, { player.toggle() }, Modifier.size(72.dp, 44.dp),
                    requestFocus = true,
                )
                Chip("+30s", onClick = { player.seekBy(30_000) })
                IconKey(Glyph.Next, { player.next() }, Modifier.size(56.dp, 44.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("Screensaver: ${saver.label}", onClick = {
                    saver = SaverMode.values()[(saver.ordinal + 1) % SaverMode.values().size]
                    SaverMode.save(context, saver)
                })
                if (saver != SaverMode.Off) Chip("Start it now", onClick = { Idle.start() })
                if (saver == SaverMode.LiveCam) Chip("Cam: ${LiveCams.choiceName()}", onClick = { nav.go(Screen.Cams) })
            }
        }
        Column(Modifier.weight(0.42f).fillMaxHeight()) {
            Label(
                if (player.queue.size == 1) "This show, 1 track" else "This show, ${player.queue.size} tracks",
                size = 16, bold = true, color = Palette.Dim, modifier = Modifier.padding(bottom = 8.dp),
            )
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                itemsIndexed(player.queue) { i, title ->
                    TrackRow(
                        number = i + 1,
                        title = title.ifBlank { "Track ${i + 1}" },
                        length = "",
                        playing = i == player.trackIndex,
                        onClick = { player.jumpTo(i) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("Look: ${look.label}", onClick = {
                    look = Look.values()[(look.ordinal + 1) % Look.values().size]
                    Look.save(context, look)
                })
                player.recordingId?.let { id ->
                    Chip("Go to show", onClick = { nav.go(Screen.RecordingPage(stub(id))) })
                }
            }
        }
    }
}

/** The recording page loads everything it shows from the id, so an id is all we need to get back. */
private fun stub(id: String) = Recording(
    id = id, title = "", artist = "", date = "", year = "", venue = "", city = "",
    taper = "", source = "", rating = 0.0, downloads = 0L,
)
