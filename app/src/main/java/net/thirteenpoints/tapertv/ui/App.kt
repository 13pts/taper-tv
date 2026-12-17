package net.thirteenpoints.tapertv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.thirteenpoints.tapertv.data.Artist
import net.thirteenpoints.tapertv.data.Recording
import net.thirteenpoints.tapertv.data.Show
import net.thirteenpoints.tapertv.playback.PlayerConnection

sealed interface Screen {
    data object Home : Screen
    data object Artists : Screen
    data object Tapers : Screen
    data object Search : Screen
    data object OnThisDay : Screen
    data object Favorites : Screen
    data object History : Screen
    data object Settings : Screen
    data object Cams : Screen
    data class DateYear(val year: Int) : Screen
    data object NowPlaying : Screen
    data class ArtistYears(val artist: Artist) : Screen
    data class Year(val artist: Artist, val year: Int) : Screen
    data class ShowSources(val artistName: String, val show: Show) : Screen
    /** [versions] holds every tape of the same show, so the page can offer a switch. */
    data class RecordingPage(val rec: Recording, val versions: List<Recording> = emptyList()) : Screen
    data class Taper(val name: String) : Screen
}

class Nav(private val stack: SnapshotStateList<Screen>) {
    fun go(screen: Screen) {
        stack.add(screen)
    }
}

/** Lets the remote's Back button, held down, ask for Home from outside the UI tree. */
object HomeSignal {
    var count by mutableIntStateOf(0)
        private set

    fun fire() {
        count++
    }
}

/**
 * Lets the TV's home screen open a screen in the app: the launcher's Now Playing card asks for
 * Now Playing, a Recently Played card asks for that show's page.
 */
object OpenSignal {
    var pending by mutableStateOf<Screen?>(null)
        private set

    fun open(screen: Screen) {
        pending = screen
    }

    fun take(): Screen? = pending.also { pending = null }
}

@Composable
fun App(player: PlayerConnection) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val nav = remember { Nav(stack) }
    val holder = rememberSaveableStateHolder()

    BackHandler(enabled = stack.size > 1) {
        val depth = stack.size
        stack.removeAt(stack.lastIndex)
        holder.removeState(depth)
    }

    // Drop every screen above Home in one go, however deep the trail got.
    val goHome: () -> Unit = {
        while (stack.size > 1) {
            val depth = stack.size
            stack.removeAt(stack.lastIndex)
            holder.removeState(depth)
        }
    }
    val homeRequests = HomeSignal.count
    LaunchedEffect(homeRequests) {
        if (homeRequests > 0) goHome()
    }

    // A home-screen card asked for a screen. Put it straight on top of Home, so Back lands on Home.
    val opened = OpenSignal.pending
    LaunchedEffect(opened) {
        val screen = OpenSignal.take() ?: return@LaunchedEffect
        goHome()
        if (screen != Screen.Home) stack.add(screen)
    }

    LaunchedEffect(Unit) {
        while (true) {
            player.tick()
            delay(500)
        }
    }

    // Two idle minutes with music playing brings up the screensaver. It never starts in silence.
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            val idleFor = android.os.SystemClock.elapsedRealtime() - Idle.lastInput
            if (!Idle.saver && player.isPlaying && idleFor > 120_000L && SaverMode.load(context) != SaverMode.Off) {
                Idle.start()
            }
            if (Idle.saver && !player.hasMedia) Idle.stop()
        }
    }
    // Hold the screen while ours is up, so the TV's own screensaver doesn't cover it.
    val view = LocalView.current
    val saverOn = Idle.saver
    DisposableEffect(saverOn) {
        view.keepScreenOn = saverOn
        onDispose { view.keepScreenOn = false }
    }

    // Made once: a new scheme on every recomposition would redraw everything that reads the theme.
    val colors = remember {
        darkColorScheme(
            primary = Palette.Gold,
            onPrimary = Palette.Ink,
            background = Palette.Bg,
            onBackground = Palette.Text,
            surface = Palette.Bg,
            onSurface = Palette.Text,
        )
    }
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = Palette.Bg) {
          ProvideTextStyle(BaseText) {
            if (saverOn) {
                Screensaver(player)
            } else {
            // 48 x 27 dp keeps everything inside the TV-safe area.
            val depth = stack.size
            val current = stack[depth - 1]
            val onHome = current is Screen.Home
            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                // The screen is composed before the rail, so a screen's own first item still
                // gets focus first. The rail sits to its right, one Right press from any row.
                Column(Modifier.fillMaxSize().padding(end = RailWidth + 16.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        holder.SaveableStateProvider(depth) {
                            // Each visit to a screen lets one card take focus by itself, then the remote rules.
                            val claim = remember(current) { FocusClaim() }
                            CompositionLocalProvider(LocalFocusClaim provides claim) {
                                ScreenHost(current, nav, player)
                            }
                        }
                    }
                    if (player.hasMedia && current !is Screen.NowPlaying) {
                        Spacer(Modifier.height(12.dp))
                        NowPlayingBar(player) { nav.go(Screen.NowPlaying) }
                    }
                }
                SideRail(
                    showSearch = current !is Screen.Search,
                    showNav = !onHome,
                    onSearch = { nav.go(Screen.Search) },
                    goHome = goHome,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
            }
          }
        }
    }
}

private val RailWidth = 56.dp

/**
 * The strip down the right edge, like the side of a deck: Search on top, then Home filling the rest.
 * Home is tall on purpose, so pressing Right from anywhere in a list lands on it. Both are outlines
 * until the remote lands on them. On the Home screen itself only Search shows. There is no Back
 * button: the remote has its own Back key.
 */
@Composable
private fun SideRail(
    showSearch: Boolean,
    showNav: Boolean,
    onSearch: () -> Unit,
    goHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.width(RailWidth).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showSearch) {
            IconKey(Glyph.Search, onSearch, Modifier.fillMaxWidth().height(52.dp), face = Face.Ghost)
        }
        if (showNav) {
            FocusCard(goHome, Modifier.weight(1f).fillMaxWidth(), face = Face.Ghost, padding = PaddingValues(0.dp)) { focused ->
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GlyphIcon(Glyph.Home, if (focused) Palette.Ink else Palette.Tan, 22.dp)
                    Spacer(Modifier.height(6.dp))
                    Label("Home", size = 14, bold = true, color = if (focused) Palette.Ink else Palette.Dim)
                }
            }
        }
    }
}

@Composable
private fun ScreenHost(screen: Screen, nav: Nav, player: PlayerConnection) {
    when (screen) {
        Screen.Home -> HomeScreen(nav)
        Screen.Artists -> ArtistsScreen(nav)
        Screen.Tapers -> TapersScreen(nav)
        Screen.Search -> SearchScreen(nav)
        Screen.OnThisDay -> OnThisDayScreen(nav)
        Screen.Favorites -> FavoritesScreen(nav)
        Screen.History -> HistoryScreen(nav)
        Screen.Settings -> SettingsScreen(nav)
        Screen.Cams -> LiveCamsScreen(player)
        is Screen.DateYear -> DateYearScreen(screen.year, nav)
        Screen.NowPlaying -> NowPlayingScreen(player, nav)
        is Screen.ArtistYears -> ArtistYearsScreen(screen.artist, nav)
        is Screen.Year -> YearScreen(screen.artist, screen.year, nav)
        is Screen.ShowSources -> ShowSourcesScreen(screen.artistName, screen.show, nav)
        is Screen.RecordingPage -> RecordingScreen(screen.rec, screen.versions, nav, player)
        is Screen.Taper -> TaperScreen(screen.name, nav)
    }
}

/**
 * The mini deck along the bottom while a show plays: its cassette (reels turning), the track, how far
 * in, and keys for pause and next. Selecting the middle opens Now Playing.
 */
@Composable
private fun NowPlayingBar(player: PlayerConnection, open: () -> Unit) {
    Row(Modifier.height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        FocusCard(open, Modifier.weight(1f).fillMaxHeight(), padding = PaddingValues(start = 8.dp, end = 18.dp)) { focused ->
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                player.tape?.let { Cassette(it, Modifier.width(70.dp), playing = player.isPlaying) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Label(player.trackTitle.ifBlank { "Now playing" }, size = 17, bold = true,
                        color = if (focused) Palette.Ink else Palette.Text)
                    Label(deckLine(player), size = 14, color = if (focused) Palette.Ink else Palette.Dim)
                }
                Spacer(Modifier.width(16.dp))
                ProgressLine(
                    if (player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f,
                    Modifier.width(170.dp),
                    onFocus = focused,
                )
                Spacer(Modifier.width(16.dp))
                Label(
                    clock(player.positionMs / 1000) + " / " + clock(player.durationMs / 1000),
                    size = 15, color = if (focused) Palette.Ink else Palette.Dim,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        IconKey(if (player.isPlaying) Glyph.Pause else Glyph.Play, { player.toggle() }, Modifier.size(52.dp, 46.dp))
        Spacer(Modifier.width(10.dp))
        IconKey(Glyph.Next, { player.next() }, Modifier.size(52.dp, 46.dp))
    }
}

/** "Grateful Dead, May 8, 1977": who and when, for the mini deck. */
private fun deckLine(player: PlayerConnection): String {
    val tape = player.tape ?: return player.showLine
    return listOf(tape.artist, Dates.medium(tape.date)).filter { it.isNotBlank() }.joinToString(", ")
        .ifBlank { player.showLine }
}

/** A thin progress line: gold for what's played. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, onFocus: Boolean = false) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (onFocus) Palette.Ink.copy(alpha = 0.25f) else Palette.Track)) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(if (onFocus) Palette.Ink else Palette.Gold)
        )
    }
}
