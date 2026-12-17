package net.thirteenpoints.tapertv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.thirteenpoints.tapertv.R
import net.thirteenpoints.tapertv.data.Archive
import net.thirteenpoints.tapertv.data.Artist
import net.thirteenpoints.tapertv.data.Favorites
import net.thirteenpoints.tapertv.data.History
import net.thirteenpoints.tapertv.data.LiveCams
import net.thirteenpoints.tapertv.data.Recording
import net.thirteenpoints.tapertv.data.Show
import net.thirteenpoints.tapertv.data.SourceKind
import net.thirteenpoints.tapertv.data.TileExport
import net.thirteenpoints.tapertv.data.Updater
import net.thirteenpoints.tapertv.tv.Art
import kotlinx.coroutines.launch
import net.thirteenpoints.tapertv.playback.PlayerConnection

private val gap = Arrangement.spacedBy(10.dp)
private val stack = Arrangement.spacedBy(8.dp)

/**
 * Lets a row of cards draw its focus lift and ring past its own edges without moving its first card:
 * the row is laid out [amount] wider on each side, and its content padded back in by the same.
 */
private fun Modifier.bleed(amount: Dp): Modifier = layout { measurable, constraints ->
    val extra = amount.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.maxWidth + extra * 2 else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout((placeable.width - extra * 2).coerceAtLeast(0), placeable.height) { placeable.place(-extra, 0) }
}

// ---- Home ------------------------------------------------------------------------------

private val homeTabs = listOf("Artist", "Taper", "Date", "On this day")

private fun <T> LazyListScope.loaded(load: Load<T>?, content: LazyListScope.(T) -> Unit) {
    when (load) {
        null, is Load.Loading -> item { Label("Loading…", color = Palette.Dim) }
        is Load.Err -> item { Label(load.message, color = Palette.Flame, maxLines = 3) }
        is Load.Ok -> content(load.value)
    }
}

/** One card in the Home favorites strip: a band, a taper, a saved show, or the way to all of them. */
@Composable
private fun FavCard(
    title: String,
    kind: String,
    requestFocus: Boolean,
    onFocus: () -> Unit,
    warm: (() -> Unit)? = null,
    band: Boolean = false,
    show: Recording? = null,
    onClick: () -> Unit,
) {
    FocusCard(
        onClick, Modifier.height(64.dp).widthIn(min = 150.dp),
        requestFocus = requestFocus, onFocus = onFocus, warm = warm,
        padding = PaddingValues(start = if (show != null) 9.dp else 16.dp, end = 18.dp),
    ) { focused ->
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (show != null) {
                Cassette(show.tape, Modifier.width(66.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column {
                Label(title, size = 18, bold = true, display = band, color = if (focused) Palette.Ink else Palette.Text)
                Label(kind, size = 14, color = if (focused) Palette.Ink else Palette.Dim)
            }
        }
    }
}

/**
 * Home, top to bottom: favorites, a shelf of the shows played lately, then deck keys for the four
 * ways to browse. It is one scrolling list, so a tab's content can run as long as it needs.
 */
@Composable
fun HomeScreen(nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Updater.check(context) }

    val favArtists = Favorites.artists.toList()
    val favTapers = Favorites.tapers.toList()
    val favShows = Favorites.recordings.toList()
    val noFavs = favArtists.isEmpty() && favTapers.isEmpty() && favShows.isEmpty()
    val played = History.played.take(15)
    // The first time Home opens, focus goes to the first favorite, else the latest show, else the
    // first tab. After that, Home opens on whatever you were on when you left it.
    val mem = rememberFocusMemory(
        when {
            favArtists.isNotEmpty() -> "fav-a-" + favArtists[0].id
            favTapers.isNotEmpty() -> "fav-t-" + favTapers[0]
            favShows.isNotEmpty() -> "fav-s-" + favShows[0].id
            played.isNotEmpty() -> "recent-" + played[0].recording.id
            else -> "tab-0"
        }
    )

    var tab by rememberSaveable { mutableStateOf(0) }
    var byYear by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf("") }
    val artists = if (tab == 0) rememberLoad(Specs.topArtists()) else null
    val today = if (tab == 3) rememberLoad(Specs.onThisDay()) else null
    val thisYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    // Laid out once per answer rather than every time Home redraws.
    val artistList = artists.okValue
    val artistRows = remember(artistList) { artistList?.chunked(4).orEmpty() }
    val todayList = today.okValue
    val sections = remember(todayList, byYear) { todayList?.let { daySections(it, byYear) }.orEmpty() }
    val yearRows = remember(thisYear) { (thisYear downTo 1959).toList().chunked(8) }

    LazyColumn(state = rememberLazyListState(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.height(52.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.taper_logo),
                    contentDescription = "TaperTV",
                    modifier = Modifier.height(52.dp),
                )
                Spacer(Modifier.weight(1f))
                Updater.available?.let { update ->
                    Chip(
                        Updater.status.ifBlank {
                            (if (update.beta) "Beta update" else "Update") + ": build ${update.build}, install"
                        },
                        onClick = { if (!Updater.busy) scope.launch { Updater.downloadAndInstall(context, update) } },
                        toggle = true,
                        selected = true,
                        requestFocus = mem.wants("update"),
                        onFocus = { mem.mark("update") },
                    )
                    Spacer(Modifier.width(10.dp))
                }
                FocusCard(
                    { nav.go(Screen.Settings) }, Modifier.height(52.dp),
                    requestFocus = mem.wants("settings"), onFocus = { mem.mark("settings") },
                    face = Face.Ghost, padding = PaddingValues(horizontal = 18.dp),
                ) { focused ->
                    Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyph.Gear, if (focused) Palette.Ink else Palette.Tan, 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Label("Settings", size = 18, bold = true, color = if (focused) Palette.Ink else Palette.Text)
                    }
                }
            }
        }

        item { SectionTitle("Favorites") }
        item {
            if (noFavs) {
                Label("Star a band, follow a taper or save a show, and it shows up here.",
                    size = 15, color = Palette.Dim, maxLines = 2)
            } else {
                LazyRow(
                    Modifier.fillMaxWidth().bleed(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    itemsIndexed(favArtists) { _, a ->
                        val k = "fav-a-" + a.id
                        FavCard(a.name, "Band", mem.wants(k), { mem.mark(k) }, { Loads.warm(Specs.years(a.id)) }, band = true) {
                            nav.go(Screen.ArtistYears(a))
                        }
                    }
                    itemsIndexed(favTapers) { _, t ->
                        val k = "fav-t-$t"
                        FavCard(t, "Taper", mem.wants(k), { mem.mark(k) }, { Loads.warm(Specs.taper(t)) }) {
                            nav.go(Screen.Taper(t))
                        }
                    }
                    itemsIndexed(favShows) { _, rec ->
                        val k = "fav-s-" + rec.id
                        FavCard(
                            rec.artist.ifBlank { rec.title }, Dates.medium(rec.date).ifBlank { "Saved show" },
                            mem.wants(k), { mem.mark(k) }, { Loads.warm(Specs.detail(rec.id)) },
                            band = rec.artist.isNotBlank(), show = rec,
                        ) {
                            nav.go(Screen.RecordingPage(rec))
                        }
                    }
                    item {
                        val n = favArtists.size + favTapers.size + favShows.size
                        FavCard("All favorites", if (n == 1) "1 saved" else "$n saved", mem.wants("fav-all"), { mem.mark("fav-all") }) {
                            nav.go(Screen.Favorites)
                        }
                    }
                }
            }
        }

        item { SectionTitle("Played lately", Modifier.padding(top = 4.dp)) }
        item {
            if (played.isEmpty()) {
                Label("Nothing played yet. Shows you play land here, as tapes.", size = 15, color = Palette.Dim)
            } else {
                LazyRow(
                    Modifier.fillMaxWidth().bleed(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp),
                ) {
                    itemsIndexed(played, key = { _, p -> "recent-" + p.recording.id }) { _, p ->
                        val rec = p.recording
                        val k = "recent-" + rec.id
                        TapeTile(
                            rec.tape, Dates.medium(rec.date).ifBlank { rec.title }, playedWhen(p.at), 168.dp,
                            onClick = { nav.go(Screen.RecordingPage(rec)) },
                            requestFocus = mem.wants(k),
                            onFocus = { mem.mark(k) },
                            warm = { Loads.warm(Specs.detail(rec.id)) },
                        )
                    }
                    item {
                        FocusCard(
                            { nav.go(Screen.History) }, Modifier.width(168.dp).aspectRatio(Art.RATIO),
                            requestFocus = mem.wants("recents-all"), onFocus = { mem.mark("recents-all") },
                        ) { focused ->
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                Label("See all", size = 18, bold = true, color = if (focused) Palette.Ink else Palette.Text)
                                val n = History.played.size
                                Label(if (n == 1) "1 show" else "$n shows", size = 14, color = if (focused) Palette.Ink else Palette.Dim)
                            }
                        }
                    }
                }
            }
        }

        // The four ways to browse, as tape-deck keys: the one that's on stays down with its light lit.
        item {
            Row(horizontalArrangement = gap, modifier = Modifier.padding(top = 6.dp)) {
                homeTabs.forEachIndexed { i, name ->
                    val k = "tab-$i"
                    Chip(
                        name, onClick = { tab = i }, selected = tab == i, toggle = true, center = true,
                        requestFocus = mem.wants(k), onFocus = { mem.mark(k) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        when (tab) {
            0 -> {
                item {
                    RowItem("Find a band", onClick = { nav.go(Screen.Artists) }, chevron = Glyph.ChevronRight,
                        subtitle = "Search every band in the archive",
                        requestFocus = mem.wants("bands"), onFocus = { mem.mark("bands") })
                }
                loaded(artists) {
                    artistRows.forEach { row ->
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { a ->
                                    val k = "artist-" + a.id
                                    BandCard(
                                        a, Modifier.weight(1f),
                                        requestFocus = mem.wants(k), onFocus = { mem.mark(k) },
                                    ) { nav.go(Screen.ArtistYears(a)) }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            1 -> {
                item {
                    RowItem("Find a taper", onClick = { nav.go(Screen.Tapers) }, chevron = Glyph.ChevronRight,
                        subtitle = "Search by name, then follow the ones you like",
                        requestFocus = mem.wants("tapers"), onFocus = { mem.mark("tapers") })
                }
                if (favTapers.isEmpty()) {
                    item {
                        Label("You're not following any tapers yet. Open a show and pick More from to find one.",
                            size = 15, color = Palette.Dim, maxLines = 2)
                    }
                } else {
                    itemsIndexed(favTapers) { _, name ->
                        val k = "taper-$name"
                        RowItem(name, onClick = { nav.go(Screen.Taper(name)) }, trailing = "Following",
                            chevron = Glyph.ChevronRight,
                            requestFocus = mem.wants(k), onFocus = { mem.mark(k) },
                            warm = { Loads.warm(Specs.taper(name)) })
                    }
                }
            }
            2 -> {
                item { Label("Pick a year for its most-played shows, every band.", size = 15, color = Palette.Dim) }
                yearRows.forEach { row ->
                    item {
                        Row(horizontalArrangement = gap) {
                            row.forEach { y ->
                                val k = "year-$y"
                                YearKey(y, Modifier.weight(1f), mem.wants(k), { mem.mark(k) }, { Loads.warm(Specs.topOfYear(y)) }) {
                                    nav.go(Screen.DateYear(y))
                                }
                            }
                            repeat(8 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            else -> {
                item {
                    Row(horizontalArrangement = gap) {
                        Chip("By band", onClick = { byYear = false; open = "" }, selected = !byYear, toggle = true,
                            requestFocus = mem.wants("otd-band"), onFocus = { mem.mark("otd-band") })
                        Chip("By year", onClick = { byYear = true; open = "" }, selected = byYear, toggle = true,
                            requestFocus = mem.wants("otd-year"), onFocus = { mem.mark("otd-year") })
                    }
                }
                loaded(today) { recs ->
                    if (recs.isEmpty()) {
                        item { Label("Nothing in the archive for today's date.", color = Palette.Dim) }
                    } else {
                        sections.forEach { section ->
                            val isOpen = open == section.title
                            val n = section.shows.size
                            val k = "otd-" + section.title
                            item {
                                RowItem(
                                    title = section.title,
                                    onClick = { open = if (isOpen) "" else section.title },
                                    trailing = if (n == 1) "1 show" else "$n shows",
                                    chevron = if (isOpen) Glyph.ChevronDown else Glyph.ChevronRight,
                                    selected = isOpen,
                                    display = !byYear,
                                    requestFocus = mem.wants(k),
                                    onFocus = { mem.mark(k) },
                                )
                            }
                            if (isOpen) {
                                itemsIndexed(section.shows) { _, group ->
                                    val sk = "otd-show-" + group.best.id
                                    Box(Modifier.padding(start = 28.dp)) {
                                        ShowGroupRow(group, nav, requestFocus = mem.wants(sk), onFocus = { mem.mark(sk) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A band in a grid: the name in the tape-label lettering, and how much is in the archive. */
@Composable
private fun BandCard(a: Artist, modifier: Modifier, requestFocus: Boolean, onFocus: () -> Unit, onClick: () -> Unit) {
    FocusCard(
        onClick, modifier.height(66.dp),
        requestFocus = requestFocus, onFocus = onFocus,
        warm = { Loads.warm(Specs.years(a.id)) },
        padding = PaddingValues(horizontal = 16.dp),
    ) { focused ->
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Label(a.name, size = 18, display = true, color = if (focused) Palette.Ink else Palette.Text)
            Label(
                when {
                    a.id.startsWith(Archive.CREATOR_PREFIX) -> "${a.count} community tapes"
                    a.count > 0 -> "%,d recordings".format(a.count)
                    else -> "Live recordings"
                },
                size = 14, color = if (focused) Palette.Ink else Palette.Dim,
            )
        }
    }
}

/** A year as a deck key. */
@Composable
private fun YearKey(year: Int, modifier: Modifier, requestFocus: Boolean, onFocus: () -> Unit, warm: () -> Unit, onClick: () -> Unit) {
    FocusCard(
        onClick, modifier.height(46.dp), requestFocus = requestFocus, onFocus = onFocus, warm = warm,
        face = Face.Key, padding = PaddingValues(0.dp),
    ) { focused ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Label("$year", size = 18, weight = FontWeight.Bold, color = if (focused) Palette.Ink else Palette.Text)
        }
    }
}

/** Every band's shows from one year, most-played first. Reached from Home's Date tab. */
@Composable
fun DateYearScreen(year: Int, nav: Nav) {
    val load = rememberLoad(Specs.topOfYear(year))
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle("$year", "The year's most-played shows, every band")
        LoadBox(load) { recs ->
            val groups = remember(recs) { groupByShow(recs) }
            if (groups.isEmpty()) Label("Nothing in the archive for $year.", color = Palette.Dim)
            else LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                itemsIndexed(groups) { i, group ->
                    val k = "show-" + group.best.id
                    ShowGroupRow(group, nav, requestFocus = mem.wants(k, i), onFocus = { mem.mark(k) })
                }
            }
        }
    }
}

/** The switches that used to sit at the bottom of Home. */
@Composable
fun SettingsScreen(nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tileStatus by remember { mutableStateOf("") }
    var beta by remember { mutableStateOf(Updater.betaEnabled(context)) }
    var saver by remember { mutableStateOf(SaverMode.load(context)) }
    Column {
        ScreenTitle("Settings", "TaperTV build ${Updater.currentBuild(context)}")
        Column(verticalArrangement = gap) {
            RowItem(
                "Beta builds",
                subtitle = "Get preview builds through the Update button before everyone else.",
                trailing = if (beta) "On" else "Off",
                selected = beta,
                requestFocus = true,
                onClick = {
                    beta = !beta
                    Updater.setBeta(context, beta)
                    scope.launch { Updater.check(context, force = true) }
                },
            )
            RowItem(
                "Screensaver",
                subtitle = "What plays after two idle minutes of music.",
                trailing = saver.label,
                onClick = {
                    saver = SaverMode.values()[(saver.ordinal + 1) % SaverMode.values().size]
                    SaverMode.save(context, saver)
                },
            )
            RowItem(
                "Live cams",
                subtitle = "Which park or sky the Live cam screensaver shows.",
                trailing = LiveCams.choiceName(),
                chevron = Glyph.ChevronRight,
                onClick = { nav.go(Screen.Cams) },
            )
            RowItem(
                "Save launcher tile to Pictures",
                subtitle = tileStatus.ifBlank { "For custom launchers: a transparent tile image you can set as this app's icon." },
                onClick = { tileStatus = TileExport.save(context) },
            )
        }
    }
}

// ---- Artists ---------------------------------------------------------------------------

/** [firstByDefault]: with nothing remembered, the first band takes focus (not while searching). */
@Composable
fun ArtistGrid(artists: List<Artist>, nav: Nav, mem: FocusMemory, firstByDefault: Boolean) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        state = rememberLazyGridState(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        gridItemsIndexed(artists) { i, a ->
            val k = "artist-" + a.id
            BandCard(
                a, Modifier.fillMaxWidth(),
                requestFocus = if (firstByDefault) mem.wants(k, i) else mem.wants(k),
                onFocus = { mem.mark(k) },
            ) { nav.go(Screen.ArtistYears(a)) }
        }
    }
}

@Composable
fun ArtistsScreen(nav: Nav) {
    var text by rememberSaveable { mutableStateOf("") }
    val query = debounced(text)
    val load = rememberLoad(if (query.isBlank()) Specs.topArtists() else Specs.artistSearch(query))
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle("Bands", if (query.isBlank()) "Most-played first" else "Matching \"$query\"")
        SearchField(text, { text = it }, "Find a band or artist")
        LoadBox(load) { list ->
            if (list.isEmpty()) Label("No bands by that name. Try fewer letters.", color = Palette.Dim)
            else ArtistGrid(list, nav, mem, firstByDefault = query.isBlank())
        }
    }
}

@Composable
fun ArtistYearsScreen(artist: Artist, nav: Nav) {
    val load = rememberLoad(Specs.years(artist.id))
    val fav = Favorites.hasArtist(artist.id)
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle(artist.name, "Pick a year")
        Row(Modifier.padding(bottom = 14.dp)) {
            Chip(if (fav) "Favorite band" else "Add to favorites", onClick = { Favorites.toggle(artist) },
                selected = fav, icon = if (fav) Glyph.StarFilled else Glyph.Star)
        }
        LoadBox(load) { years ->
            if (years.isEmpty()) Label("No dated recordings for this band.", color = Palette.Dim)
            else LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                state = rememberLazyGridState(),
                horizontalArrangement = gap,
                verticalArrangement = gap,
            ) {
                gridItemsIndexed(years) { i, y ->
                    val k = "year-$y"
                    YearKey(y, Modifier.fillMaxWidth(), mem.wants(k, i), { mem.mark(k) }, { Loads.warm(Specs.shows(artist.id, y)) }) {
                        nav.go(Screen.Year(artist, y))
                    }
                }
            }
        }
    }
}

/** What the spine colors mean, for the lists that use them. */
@Composable
private fun SourceLegend(trailing: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (kind in SourceKind.values()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp, 18.dp).clip(RoundedCornerShape(3.dp)).background(sourceColor(kind)))
                Spacer(Modifier.width(7.dp))
                Label(kind.label, size = 15, color = Palette.Dim)
            }
        }
        if (trailing.isNotBlank()) Label(trailing, size = 15, bold = true)
    }
}

@Composable
fun YearScreen(artist: Artist, year: Int, nav: Nav) {
    val load = rememberLoad(Specs.shows(artist.id, year))
    val mem = rememberFocusMemory()
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label(artist.name, size = 17, bold = true, color = Palette.Dim)
                Label("$year", size = 44, display = true)
            }
            val n = load.okValue?.size
            Box(Modifier.padding(bottom = 8.dp)) {
                SourceLegend(if (n == null) "" else if (n == 1) "1 show" else "$n shows")
            }
        }
        LoadBox(load) { shows ->
            if (shows.isEmpty()) Label("Nothing taped that year.", color = Palette.Dim)
            else LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                itemsIndexed(shows) { i, show ->
                    val n = show.sources.size
                    val k = "show-" + show.date
                    val best = bestOf(show.sources)
                    val at = show.sources.firstOrNull { it.venue.isNotBlank() } ?: best
                    Spine(
                        onClick = { nav.go(Screen.RecordingPage(best, show.sources)) },
                        stripe = sourceColor(bestSource(show.sources)),
                        dateTop = Dates.short(show.date),
                        dateBottom = Dates.weekday(show.date),
                        title = at.venue.ifBlank { show.place.ifBlank { "Venue not listed" } },
                        sub = at.city,
                        rating = best.rating,
                        aside = if (n == 1) "1 version" else "$n versions",
                        requestFocus = mem.wants(k, i),
                        onFocus = { mem.mark(k) },
                        warm = { Loads.warm(Specs.detail(best.id)) },
                    )
                }
            }
        }
    }
}

// ---- A show and its sources ------------------------------------------------------------

private enum class SourceSort(val label: String) {
    Rating("Top rated"), Taper("By taper"), Soundboard("Soundboards first"), Plays("Most played")
}

@Composable
fun ShowSourcesScreen(artistName: String, show: Show, nav: Nav) {
    var sortName by rememberSaveable { mutableStateOf(SourceSort.Rating.name) }
    val sort = SourceSort.valueOf(sortName)
    val mem = rememberFocusMemory()
    val sources = remember(show, sort) {
        when (sort) {
            SourceSort.Rating -> show.sources.sortedWith(
                compareByDescending<Recording> { it.rating }.thenByDescending { it.downloads })
            SourceSort.Taper -> show.sources.sortedWith(
                compareBy<Recording> { it.taper.isBlank() }.thenBy { it.taper.lowercase() })
            SourceSort.Soundboard -> show.sources.sortedWith(
                compareByDescending<Recording> { it.isSoundboard }.thenByDescending { it.rating })
            SourceSort.Plays -> show.sources.sortedByDescending { it.downloads }
        }
    }
    Column {
        ScreenTitle(Dates.medium(show.date).ifBlank { "Undated" }, show.place, crumb = artistName)
        Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = gap) {
            SourceSort.values().forEach { s ->
                Chip(s.label, onClick = { sortName = s.name }, selected = s == sort, toggle = true)
            }
        }
        LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
            itemsIndexed(sources) { i, rec ->
                val k = "src-" + rec.id
                Spine(
                    onClick = { nav.go(Screen.RecordingPage(rec, show.sources)) },
                    stripe = sourceColor(rec.sourceKind),
                    dateTop = "",
                    dateBottom = "",
                    title = rec.taper.ifBlank { "Taper not credited" },
                    sub = rec.source.ifBlank { rec.id },
                    rating = rec.rating,
                    aside = plays(rec),
                    requestFocus = mem.wants(k, i),
                    onFocus = { mem.mark(k) },
                    warm = { Loads.warm(Specs.detail(rec.id)) },
                )
            }
        }
    }
}

// ---- One recording ---------------------------------------------------------------------

/** "Betty Board. Reel > DAT > FLAC. Transferred by Charlie Miller." */
private fun provenance(source: String, lineage: String, transferer: String): String =
    listOf(source, lineage, if (transferer.isBlank()) "" else "Transferred by $transferer")
        .map { it.trim().trimEnd('.') }
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(". ")
        .let { if (it.isBlank()) it else "$it." }

@Composable
fun RecordingScreen(rec: Recording, versions: List<Recording>, nav: Nav, player: PlayerConnection) {
    val load = rememberLoad(Specs.detail(rec.id))
    val fav = Favorites.hasRecording(rec.id)
    val mem = rememberFocusMemory("play")
    LoadBox(load) { detail ->
        // Open the connections the first track needs now, so Play starts sooner.
        LaunchedEffect(detail.recording.id) {
            detail.tracks.firstOrNull()?.let { Archive.warmStream(it.url) }
        }
        val r = detail.recording
        val playingThis = player.recordingId == r.id
        // What the page shows: the detail's answer, with the list's where the detail left a gap.
        val shown = r.copy(
            artist = r.artist.ifBlank { rec.artist },
            date = r.date.ifBlank { rec.date },
            venue = r.venue.ifBlank { rec.venue },
            city = r.city.ifBlank { rec.city },
        )
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = gap,
            ) {
                Cassette(
                    shown.tape, Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    playing = playingThis && player.isPlaying,
                    progress = if (playingThis && player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0.36f,
                )
                Chip("Play show", onClick = { player.play(detail, 0) }, icon = Glyph.Play,
                    requestFocus = mem.wants("play"), onFocus = { mem.mark("play") }, modifier = Modifier.fillMaxWidth())
                if (versions.size > 1) {
                    Chip(
                        "${versions.size} versions",
                        onClick = {
                            nav.go(Screen.ShowSources(
                                r.artist.ifBlank { rec.artist },
                                Show(r.date.ifBlank { rec.date }, r.place.ifBlank { rec.place }, versions),
                            ))
                        },
                        icon = Glyph.List,
                        requestFocus = mem.wants("versions"),
                        onFocus = { mem.mark("versions") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Chip(
                    if (fav) "Saved" else "Save show",
                    onClick = { Favorites.toggle(rec.copy(taper = r.taper.ifBlank { rec.taper })) },
                    selected = fav,
                    icon = if (fav) Glyph.StarFilled else Glyph.Star,
                    requestFocus = mem.wants("save"),
                    onFocus = { mem.mark("save") },
                    modifier = Modifier.fillMaxWidth(),
                )
                // A recording can credit several tapers; link each one.
                r.taper.split(",", ";", "&", " and ").map { it.trim() }.filter { it.length > 1 }.distinct().take(3)
                    .forEach { name ->
                        val k = "taper-$name"
                        Chip("More from $name", onClick = { nav.go(Screen.Taper(name)) }, icon = Glyph.Mic,
                            requestFocus = mem.wants(k), onFocus = { mem.mark(k) },
                            warm = { Loads.warm(Specs.taper(name)) }, modifier = Modifier.fillMaxWidth())
                    }
            }
            Spacer(Modifier.width(30.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Label(shown.tape.artist.ifBlank { "Live tape" }, size = 40, display = true, maxLines = 2)
                Label(Dates.long(shown.date), size = 20, bold = true, modifier = Modifier.padding(top = 2.dp))
                if (shown.place.isNotBlank()) Label(shown.place, size = 17, color = Palette.Dim, maxLines = 2)
                Row(Modifier.padding(top = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val kind = r.sourceKind
                    Badge(kind.label, swatch = sourceColor(kind))
                    val rating = if (rec.rating > 0) rec.rating else r.rating
                    if (rating > 0) Badge("%.1f".format(rating), star = true)
                    val p = plays(rec)
                    if (p.isNotBlank()) Badge(p)
                    if (r.taper.isBlank()) Badge("Taper not credited")
                }
                val about = provenance(r.source, detail.lineage, detail.transferer)
                if (about.isNotBlank()) Label(about, size = 15, color = Palette.Dim, maxLines = 2)
                player.error?.let { Label(it, size = 15, color = Palette.Flame, maxLines = 2, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Text.copy(alpha = 0.10f)))
                Spacer(Modifier.height(6.dp))
                if (detail.tracks.isEmpty()) {
                    Label("No streamable tracks on this recording.", color = Palette.Dim)
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        state = rememberLazyListState(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(detail.tracks) { i, t ->
                            val k = "track-$i"
                            TrackRow(
                                number = i + 1,
                                title = t.title,
                                length = if (t.lengthSec > 0) clock(t.lengthSec.toLong()) else "",
                                playing = playingThis && player.trackIndex == i,
                                onClick = { player.play(detail, i) },
                                requestFocus = mem.wants(k),
                                onFocus = { mem.mark(k) },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---- Tapers ----------------------------------------------------------------------------

@Composable
fun TaperScreen(name: String, nav: Nav) {
    val load = rememberLoad(Specs.taper(name))
    var byArtist by rememberSaveable { mutableStateOf(false) }
    val fav = Favorites.hasTaper(name)
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle(name, "Everything this taper has in the archive", display = false)
        Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = gap) {
            Chip(if (fav) "Following" else "Follow", onClick = { Favorites.toggleTaper(name) }, selected = fav, toggle = true)
            Chip("Newest first", onClick = { byArtist = false }, selected = !byArtist, toggle = true)
            Chip("By band", onClick = { byArtist = true }, selected = byArtist, toggle = true)
        }
        LoadBox(load) { recs ->
            val sorted = remember(recs, byArtist) {
                if (byArtist) recs.sortedWith(compareBy<Recording> { it.artist.lowercase() }.thenBy { it.date })
                else recs.sortedByDescending { it.date }
            }
            if (sorted.isEmpty()) Label("No recordings credited to that name.", color = Palette.Dim)
            else {
                val bands = remember(sorted) { sorted.map { it.artist }.distinct().size }
                val groups = remember(sorted) { groupByShow(sorted) }
                Label(
                    "${groups.size} shows, ${sorted.size} recordings, $bands ${if (bands == 1) "band" else "bands"}",
                    size = 15, color = Palette.Dim, modifier = Modifier.padding(bottom = 10.dp),
                )
                LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                    itemsIndexed(groups) { i, group ->
                        val k = "show-" + group.best.id
                        ShowGroupRow(group, nav, requestFocus = mem.wants(k, i), onFocus = { mem.mark(k) })
                    }
                }
            }
        }
    }
}

@Composable
fun TapersScreen(nav: Nav) {
    var text by rememberSaveable { mutableStateOf("") }
    val query = debounced(text)
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle("Tapers", "Search a taper's name, or pick one you follow")
        SearchField(text, { text = it }, "Taper name")
        if (query.isBlank()) {
            if (Favorites.tapers.isEmpty()) {
                Label("You're not following any tapers yet. Open a show and pick More from to find one.",
                    color = Palette.Dim, maxLines = 3)
            } else {
                LazyColumn(verticalArrangement = stack) {
                    itemsIndexed(Favorites.tapers.toList()) { i, name ->
                        val k = "taper-$name"
                        RowItem(name, onClick = { nav.go(Screen.Taper(name)) }, trailing = "Following",
                            chevron = Glyph.ChevronRight,
                            requestFocus = mem.wants(k, i), onFocus = { mem.mark(k) },
                            warm = { Loads.warm(Specs.taper(name)) })
                    }
                }
            }
        } else {
            val load = rememberLoad(Specs.taperSearch(query))
            LoadBox(load) { hits ->
                if (hits.isEmpty()) Label("No tapers by that name. Try part of it.", color = Palette.Dim)
                else LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                    itemsIndexed(hits) { _, hit ->
                        val k = "taper-" + hit.name
                        RowItem(hit.name, onClick = { nav.go(Screen.Taper(hit.name)) },
                            trailing = "${hit.count} of the top matches",
                            chevron = Glyph.ChevronRight,
                            requestFocus = mem.wants(k), onFocus = { mem.mark(k) },
                            warm = { Loads.warm(Specs.taper(hit.name)) })
                    }
                }
            }
        }
    }
}

// ---- Search / On this day / Favorites --------------------------------------------------

@Composable
fun SearchScreen(nav: Nav) {
    var text by rememberSaveable { mutableStateOf("") }
    val query = debounced(text)
    // Nothing takes focus on its own here, so typing isn't interrupted; coming Back lands on the result you opened.
    val mem = rememberFocusMemory(FocusMemory.NONE)
    Column {
        ScreenTitle("Search", "A band, a venue, a city, or a date like 1977-05-08")
        SearchField(text, { text = it }, "Search the Live Music Archive")
        if (query.isNotBlank()) {
            val load = rememberLoad(Specs.search(query))
            LoadBox(load) { (artists, recs) ->
                val groups = remember(recs) { groupByShow(recs) }
                if (artists.isEmpty() && recs.isEmpty()) Label("Nothing matched. Try a shorter search.", color = Palette.Dim)
                else LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                    itemsIndexed(artists) { _, a ->
                        val k = "band-" + a.id
                        RowItem(a.name, onClick = { nav.go(Screen.ArtistYears(a)) }, trailing = "Band",
                            display = true, chevron = Glyph.ChevronRight,
                            requestFocus = mem.wants(k), onFocus = { mem.mark(k) },
                            warm = { Loads.warm(Specs.years(a.id)) })
                    }
                    itemsIndexed(groups) { _, group ->
                        val k = "show-" + group.best.id
                        ShowGroupRow(group, nav, requestFocus = mem.wants(k), onFocus = { mem.mark(k) })
                    }
                }
            }
        }
    }
}

/** One collapsible group on On This Day: a band or a year, and its shows. */
private data class DaySection(val title: String, val shows: List<ShowGroup>)

private fun showPlays(shows: List<ShowGroup>): Long = shows.sumOf { g -> g.versions.sumOf { it.downloads } }

/** Bands with the most-played tapes first; years newest first. */
private fun daySections(recs: List<Recording>, byYear: Boolean): List<DaySection> {
    val shows = groupByShow(recs)
    return if (byYear) {
        shows.groupBy { it.best.year.ifBlank { "Unknown year" } }
            .map { (year, list) -> DaySection(year, list.sortedByDescending { showPlays(listOf(it)) }) }
            .sortedWith(compareBy<DaySection> { !it.title.first().isDigit() }.thenByDescending { it.title })
    } else {
        shows.groupBy { it.best.artist.trim().lowercase() }
            .map { (_, list) ->
                DaySection(list.first().best.artist.trim().ifBlank { "Unknown artist" },
                    list.sortedByDescending { it.best.date })
            }
            .sortedWith(compareByDescending<DaySection> { showPlays(it.shows) }.thenBy { it.title.lowercase() })
    }
}

@Composable
fun OnThisDayScreen(nav: Nav) {
    val load = rememberLoad(Specs.onThisDay())
    var byYear by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf("") }
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle("On this day", "Shows played on today's date. Pick a band or a year to open it.")
        Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = gap) {
            Chip("By band", onClick = { byYear = false; open = "" }, selected = !byYear, toggle = true)
            Chip("By year", onClick = { byYear = true; open = "" }, selected = byYear, toggle = true)
        }
        LoadBox(load) { recs ->
            if (recs.isEmpty()) Label("Nothing in the archive for today's date.", color = Palette.Dim)
            else {
                val sections = remember(recs, byYear) { daySections(recs, byYear) }
                val total = sections.sumOf { it.shows.size }
                Label("$total shows, ${sections.size} ${if (byYear) "years" else "bands"}", size = 15,
                    color = Palette.Dim, modifier = Modifier.padding(bottom = 10.dp))
                // One group open at a time, so the list stays a screen or two long.
                LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                    sections.forEachIndexed { i, section ->
                        val isOpen = open == section.title
                        val n = section.shows.size
                        val k = "section-" + section.title
                        item {
                            RowItem(
                                title = section.title,
                                onClick = { open = if (isOpen) "" else section.title },
                                trailing = if (n == 1) "1 show" else "$n shows",
                                chevron = if (isOpen) Glyph.ChevronDown else Glyph.ChevronRight,
                                selected = isOpen,
                                display = !byYear,
                                requestFocus = mem.wants(k, i),
                                onFocus = { mem.mark(k) },
                            )
                        }
                        if (isOpen) {
                            itemsIndexed(section.shows) { _, group ->
                                val sk = "show-" + group.best.id
                                Box(Modifier.padding(start = 28.dp)) {
                                    ShowGroupRow(group, nav, requestFocus = mem.wants(sk), onFocus = { mem.mark(sk) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(nav: Nav) {
    val artists = Favorites.artists.toList()
    val tapers = Favorites.tapers.toList()
    val recs = Favorites.recordings.toList()
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle("Favorites")
        if (artists.isEmpty() && tapers.isEmpty() && recs.isEmpty()) {
            Label("Nothing saved yet. Star a band, follow a taper, or save a show.", color = Palette.Dim, maxLines = 2)
        } else {
            LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                // Indexes run across all three lists, so with nothing remembered the very first row takes focus.
                itemsIndexed(artists) { i, a ->
                    val k = "band-" + a.id
                    RowItem(a.name, onClick = { nav.go(Screen.ArtistYears(a)) }, trailing = "Band",
                        display = true, chevron = Glyph.ChevronRight,
                        requestFocus = mem.wants(k, i), onFocus = { mem.mark(k) },
                        warm = { Loads.warm(Specs.years(a.id)) })
                }
                itemsIndexed(tapers) { i, t ->
                    val k = "taper-$t"
                    RowItem(t, onClick = { nav.go(Screen.Taper(t)) }, trailing = "Taper",
                        chevron = Glyph.ChevronRight,
                        requestFocus = mem.wants(k, artists.size + i), onFocus = { mem.mark(k) },
                        warm = { Loads.warm(Specs.taper(t)) })
                }
                itemsIndexed(recs) { i, rec ->
                    val k = "show-" + rec.id
                    RecordingRow(rec, onClick = { nav.go(Screen.RecordingPage(rec)) },
                        requestFocus = mem.wants(k, artists.size + tapers.size + i), onFocus = { mem.mark(k) })
                }
            }
        }
    }
}

// ---- Recently played -------------------------------------------------------------------

/** "Today", "Yesterday", "3 days ago", then a plain date. */
private fun playedWhen(at: Long): String {
    val day = 24L * 60 * 60 * 1000
    val zone = java.util.TimeZone.getDefault()
    fun dayNumber(t: Long) = (t + zone.getOffset(t)) / day
    val days = dayNumber(System.currentTimeMillis()) - dayNumber(at)
    return when {
        at <= 0L -> ""
        days <= 0L -> "Today"
        days == 1L -> "Yesterday"
        days < 7L -> "$days days ago"
        else -> java.text.SimpleDateFormat("MMM d", java.util.Locale.US).format(java.util.Date(at))
    }
}

@Composable
fun HistoryScreen(nav: Nav) {
    val played = History.played.toList()
    var confirm by remember { mutableStateOf(false) }
    val mem = rememberFocusMemory()
    Column {
        ScreenTitle("Played lately", "Shows played on this TV, newest first")
        if (played.isEmpty()) {
            Label("Nothing yet. Play a show and it lands here.", color = Palette.Dim)
        } else {
            LazyColumn(state = rememberLazyListState(), verticalArrangement = stack) {
                itemsIndexed(played, key = { _, p -> p.recording.id }) { i, p ->
                    val rec = p.recording
                    val k = "show-" + rec.id
                    RecordingRow(
                        rec, onClick = { nav.go(Screen.RecordingPage(rec)) },
                        requestFocus = mem.wants(k, i), onFocus = { mem.mark(k) },
                        aside = playedWhen(p.at),
                    )
                }
                item {
                    Row(Modifier.padding(top = 8.dp)) {
                        Chip(
                            if (confirm) "Press again to clear the whole list" else "Clear list",
                            onClick = { if (confirm) History.clear() else confirm = true },
                            selected = confirm,
                        )
                    }
                }
            }
        }
    }
}
