package net.thirteenpoints.tapertv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import net.thirteenpoints.tapertv.data.Recording
import net.thirteenpoints.tapertv.data.SourceKind

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Err(val message: String) : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
}

/** The loaded value, or null while it's loading, failed, or not asked for. */
val <T> Load<T>?.okValue: T? get() = (this as? Load.Ok<T>)?.value

@Composable
fun <T> LoadBox(load: Load<T>, content: @Composable (T) -> Unit) {
    when (load) {
        is Load.Loading -> Label("Loading…", size = 16, color = Palette.Dim)
        is Load.Err -> Label(load.message, size = 16, color = Palette.Flame, maxLines = 3)
        is Load.Ok -> content(load.value)
    }
}

/** Waits for typing to pause before handing the text on, so we don't search on every keypress. */
@Composable
fun debounced(text: String, ms: Long = 700): String {
    var out by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        if (text != out) {
            delay(ms)
            out = text
        }
    }
    return out
}

// ---- Type -----------------------------------------------------------------------------------

/** Text in the app's two faces: Barlow by default, Caprasimo when [display] (band names, titles). */
@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 16,
    color: Color = Palette.Text,
    bold: Boolean = false,
    maxLines: Int = 1,
    display: Boolean = false,
    weight: FontWeight? = null,
    align: TextAlign? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        lineHeight = (size * (if (display) 1.12f else 1.25f)).sp,
        fontFamily = if (display) Display else Ui,
        fontWeight = if (display) FontWeight.Normal else weight ?: if (bold) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

/** A screen's name, in the tape-label lettering. [crumb] is where it sits, a step up. */
@Composable
fun ScreenTitle(title: String, subtitle: String = "", crumb: String = "", display: Boolean = true) {
    Column(Modifier.padding(bottom = 16.dp)) {
        if (crumb.isNotBlank()) Label(crumb, size = 17, bold = true, color = Palette.Dim)
        Label(title, size = 36, display = display, weight = if (display) null else FontWeight.Bold)
        if (subtitle.isNotBlank()) Label(subtitle, size = 16, color = Palette.Dim, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Label(text, size = 18, bold = true, modifier = modifier.padding(bottom = 2.dp))
}

// ---- Focus ----------------------------------------------------------------------------------

// How long the remote has to rest on a card before what it opens starts loading.
private const val WARM_AFTER_MS = 350L

/** A focusable surface's state and the modifiers that make it focusable and clickable. */
class Focusable(val focused: Boolean, val pressed: Boolean, val modifier: Modifier)

/**
 * The focus wiring every card, key and tape shares. [requestFocus] takes focus when the screen opens
 * (once per visit, see [FocusClaim]). [onFocus] runs whenever it gains focus. [warm] runs once the
 * remote has rested on it a moment, to start loading whatever it opens.
 */
@Composable
fun rememberFocusable(
    onClick: () -> Unit,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    warm: (() -> Unit)? = null,
): Focusable {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    if (requestFocus) {
        val claim = LocalFocusClaim.current
        LaunchedEffect(Unit) {
            if (claim.take()) runCatching { requester.requestFocus() }
        }
    }
    if (warm != null) {
        val latestWarm by rememberUpdatedState(warm)
        LaunchedEffect(focused) {
            if (focused) {
                delay(WARM_AFTER_MS)
                latestWarm()
            }
        }
    }
    val latestOnFocus by rememberUpdatedState(onFocus)
    val modifier = Modifier
        .focusRequester(requester)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) latestOnFocus?.invoke()
        }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    return Focusable(focused, pressed, modifier)
}

/**
 * What a surface looks like before the remote lands on it. Every one turns the shell's yellow with
 * dark print on focus, so there's one thing to look for.
 * Card: a smoked-case panel. Key: a tape-deck key that presses down. Ghost: an outline that stays
 * out of the way (the rail). Plain: nothing until focused (track lists).
 */
enum class Face { Card, Key, Ghost, Plain }

/** How a surface answers focus: lift toward you, or slide out of the stack like a tape. */
enum class Motion { Lift, Slide, None }

object Shapes {
    val Card = RoundedCornerShape(8.dp)
    val Key = RoundedCornerShape(6.dp)
    val Spine = RoundedCornerShape(5.dp)
}

/**
 * The one focusable surface in the app. [selected] shows a card raised, or a key held down.
 * [underlay] draws over the background and under the content (a spine's stripe).
 */
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    warm: (() -> Unit)? = null,
    face: Face = Face.Card,
    motion: Motion = Motion.Lift,
    shape: Shape = if (face == Face.Key || face == Face.Ghost) Shapes.Key else Shapes.Card,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    underlay: (DrawScope.(focused: Boolean) -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val f = rememberFocusable(onClick, requestFocus, onFocus, warm)
    val focused = f.focused
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(110), label = "lift")
    // A key stays down while it's the option that's on, and goes down while it's being pressed.
    val down = face == Face.Key && ((selected && !focused) || f.pressed)
    val bg = when {
        focused -> Palette.Gold
        face == Face.Key -> if (selected) Palette.Pressed else Palette.PanelHi
        face == Face.Card -> if (selected) Palette.PanelHi else Palette.Panel
        else -> Color.Transparent
    }
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                when (motion) {
                    Motion.Lift -> {
                        val s = 1f + 0.04f * lift
                        scaleX = s
                        scaleY = s
                    }
                    Motion.Slide -> translationX = 10.dp.toPx() * lift
                    Motion.None -> Unit
                }
                if (down) translationY = 2.dp.toPx()
            }
            .then(if (focused) Modifier.shadow(12.dp, shape) else Modifier)
            .then(
                // A raised key has a dark lip under it.
                if (face == Face.Key && !down && !focused) {
                    Modifier.drawBehind {
                        val r = 6.dp.toPx()
                        drawRoundRect(Palette.KeyEdge, topLeft = Offset(0f, 3.dp.toPx()), size = size, cornerRadius = CornerRadius(r, r))
                    }
                } else Modifier
            )
            .clip(shape)
            .background(bg)
            .then(if (face == Face.Ghost && !focused) Modifier.border(1.5.dp, Palette.Text.copy(alpha = 0.16f), shape) else Modifier)
            .then(if (underlay != null) Modifier.drawBehind { underlay(focused) } else Modifier)
            .then(f.modifier)
            .padding(padding)
    ) {
        content(focused)
    }
}

/** A tape deck's indicator light: lit for the option that's on. */
@Composable
fun Led(lit: Boolean, onFocus: Boolean = false) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(
                when {
                    onFocus -> if (lit) Palette.Ink else Palette.Ink.copy(alpha = 0.3f)
                    lit -> Palette.Gold
                    else -> Palette.Led
                }
            )
    )
}

// ---- Cards, keys, rows ----------------------------------------------------------------------

@Composable
fun RowItem(
    title: String,
    onClick: () -> Unit,
    subtitle: String = "",
    trailing: String = "",
    selected: Boolean = false,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    warm: (() -> Unit)? = null,
    display: Boolean = false,
    chevron: Glyph? = null,
) {
    FocusCard(
        onClick, Modifier.fillMaxWidth(), selected, requestFocus, onFocus, warm,
        padding = PaddingValues(horizontal = 18.dp, vertical = 11.dp),
    ) { focused ->
        val main = if (focused) Palette.Ink else Palette.Text
        val dim = if (focused) Palette.Ink else Palette.Dim
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(title, size = if (display) 19 else 18, color = main, bold = true, display = display)
                if (subtitle.isNotBlank()) Label(subtitle, size = 14, color = dim)
            }
            if (trailing.isNotBlank()) {
                Spacer(Modifier.width(16.dp))
                Label(trailing, size = 15, color = dim)
            }
            if (chevron != null) {
                Spacer(Modifier.width(10.dp))
                GlyphIcon(chevron, dim, 18.dp)
            }
        }
    }
}

/**
 * A tape-deck key. [toggle] keys carry an indicator light that's lit, and stay pressed, while
 * [selected]. Other keys show [selected] by staying pressed.
 */
@Composable
fun Chip(
    label: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    warm: (() -> Unit)? = null,
    icon: Glyph? = null,
    toggle: Boolean = false,
    modifier: Modifier = Modifier,
    center: Boolean = false,
) {
    FocusCard(
        onClick, modifier.height(44.dp), selected = selected,
        requestFocus = requestFocus, onFocus = onFocus, warm = warm, face = Face.Key,
        padding = PaddingValues(horizontal = 16.dp),
    ) { focused ->
        Row(
            if (center) Modifier.fillMaxSize() else Modifier.fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, if (center) Alignment.CenterHorizontally else Alignment.Start),
        ) {
            if (toggle) Led(selected, onFocus = focused)
            if (icon != null) {
                GlyphIcon(icon, if (focused) Palette.Ink else if (icon == Glyph.Play) Palette.Gold else Palette.Text, 18.dp)
            }
            Label(label, size = 17, bold = true, color = if (focused) Palette.Ink else Palette.Text)
        }
    }
}

/** A key with just an icon: transport buttons, the rail. */
@Composable
fun IconKey(
    glyph: Glyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    face: Face = Face.Key,
    requestFocus: Boolean = false,
    iconColor: Color = if (face == Face.Ghost) Palette.Tan else Palette.Text,
) {
    FocusCard(onClick, modifier, requestFocus = requestFocus, face = face, padding = PaddingValues(0.dp)) { focused ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, if (focused) Palette.Ink else iconColor, 22.dp)
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(hint, fontFamily = Ui) },
        textStyle = BaseText.copy(fontSize = 19.sp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.moveFocus(FocusDirection.Down) }),
        shape = Shapes.Card,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text,
            focusedContainerColor = Palette.Panel,
            unfocusedContainerColor = Palette.Panel,
            focusedBorderColor = Palette.Gold,
            unfocusedBorderColor = Palette.Text.copy(alpha = 0.16f),
            focusedLabelColor = Palette.Gold,
            unfocusedLabelColor = Palette.Dim,
            cursorColor = Palette.Gold,
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
    )
}

/** A small dark tab with a fact about a show: its source, its rating, its plays. */
@Composable
fun Badge(text: String, swatch: Color? = null, star: Boolean = false) {
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).background(Palette.Panel).padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (swatch != null) Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(swatch))
        if (star) GlyphIcon(Glyph.StarFilled, Palette.Text, 14.dp)
        Label(text, size = 15, bold = true)
    }
}

/** A star and a rating, or nothing for unrated tapes. */
@Composable
fun Rating(rating: Double, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        if (rating > 0) {
            GlyphIcon(Glyph.StarFilled, color, 14.dp)
            Spacer(Modifier.width(4.dp))
            Label("%.1f".format(rating), size = 15, color = color)
        }
    }
}

// ---- Spines: a stack of tapes ----------------------------------------------------------------

/**
 * One show in a list, drawn like a cassette's spine in a stack: a colored stripe for where the best
 * tape came from, a date block, what and where, then rating and a count. Focus slides it out.
 */
@Composable
fun Spine(
    onClick: () -> Unit,
    stripe: Color,
    dateTop: String,
    dateBottom: String,
    title: String,
    sub: String,
    rating: Double = 0.0,
    aside: String = "",
    titleDisplay: Boolean = false,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    warm: (() -> Unit)? = null,
) {
    FocusCard(
        onClick, Modifier.fillMaxWidth().height(56.dp),
        requestFocus = requestFocus, onFocus = onFocus, warm = warm,
        motion = Motion.Slide, shape = Shapes.Spine,
        padding = PaddingValues(start = 26.dp, end = 18.dp),
        underlay = { focused ->
            val w = 9.dp.toPx()
            drawRect(stripe, size = Size(w, size.height))
            if (focused) drawRect(Palette.Ink, topLeft = Offset(w, 0f), size = Size(2.dp.toPx(), size.height))
        },
    ) { focused ->
        val main = if (focused) Palette.Ink else Palette.Text
        val dim = if (focused) Palette.Ink else Palette.Dim
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (dateTop.isNotBlank()) {
                Column(Modifier.width(78.dp)) {
                    Label(dateTop, size = 20, weight = FontWeight.Bold, color = main)
                    if (dateBottom.isNotBlank()) Label(dateBottom, size = 13, color = dim)
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Label(title, size = 18, bold = true, display = titleDisplay, color = main)
                if (sub.isNotBlank()) Label(sub, size = 14, color = dim)
            }
            Rating(rating, dim, Modifier.width(64.dp))
            if (aside.isNotBlank()) {
                Spacer(Modifier.width(14.dp))
                Label(aside, size = 15, color = dim, modifier = Modifier.widthIn(min = 84.dp), align = TextAlign.End)
            }
        }
    }
}

/** Every tape of one night by one artist, with the one we'd play by default. */
data class ShowGroup(val best: Recording, val versions: List<Recording>)

/** Highest rated wins; unrated tapes fall back to most played. */
fun bestOf(versions: List<Recording>): Recording =
    versions.sortedWith(compareByDescending<Recording> { it.rating }.thenByDescending { it.downloads }).first()

/** Collapses a flat list of recordings into one entry per show, keeping the list's order. */
fun groupByShow(recs: List<Recording>): List<ShowGroup> =
    recs.groupBy { if (it.date.isBlank()) it.id else it.artist.lowercase() + "|" + it.date }
        .values.map { ShowGroup(bestOf(it), it) }

/** The best kind of source among a show's tapes: any soundboard beats a matrix beats the room. */
fun bestSource(versions: List<Recording>): SourceKind {
    val kinds = versions.map { it.sourceKind }.toSet()
    return when {
        SourceKind.Soundboard in kinds -> SourceKind.Soundboard
        SourceKind.Matrix in kinds -> SourceKind.Matrix
        else -> SourceKind.Audience
    }
}

/** A show in a list of many bands: date and year, the band in its lettering, where they played. */
@Composable
fun ShowGroupRow(group: ShowGroup, nav: Nav, requestFocus: Boolean = false, onFocus: (() -> Unit)? = null) {
    val rec = group.best
    val n = group.versions.size
    val place = group.versions.firstOrNull { it.place.isNotBlank() }?.place.orEmpty()
    Spine(
        onClick = { nav.go(Screen.RecordingPage(rec, group.versions)) },
        stripe = sourceColor(bestSource(group.versions)),
        dateTop = Dates.short(rec.date),
        dateBottom = Dates.year(rec.date),
        title = rec.artist.ifBlank { rec.title },
        titleDisplay = rec.artist.isNotBlank(),
        sub = place,
        rating = rec.rating,
        aside = if (n > 1) "$n versions" else plays(rec),
        requestFocus = requestFocus,
        onFocus = onFocus,
        warm = { Loads.warm(Specs.detail(rec.id)) },
    )
}

/** One saved or played show as a spine. [aside] replaces the play count (Recently Played puts when there). */
@Composable
fun RecordingRow(
    rec: Recording,
    onClick: () -> Unit,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
    aside: String = "",
) {
    Spine(
        onClick = onClick,
        stripe = sourceColor(rec.sourceKind),
        dateTop = Dates.short(rec.date),
        dateBottom = Dates.year(rec.date),
        title = rec.artist.ifBlank { rec.title },
        titleDisplay = rec.artist.isNotBlank(),
        sub = listOf(rec.place, taperLine(rec)).filter { it.isNotBlank() }.joinToString(", "),
        rating = rec.rating,
        aside = aside.ifBlank { plays(rec) },
        requestFocus = requestFocus,
        onFocus = onFocus,
        warm = { Loads.warm(Specs.detail(rec.id)) },
    )
}

/** One track on a show's J-card: number, title, length. The playing one is lit. */
@Composable
fun TrackRow(
    number: Int,
    title: String,
    length: String,
    playing: Boolean,
    onClick: () -> Unit,
    requestFocus: Boolean = false,
    onFocus: (() -> Unit)? = null,
) {
    FocusCard(
        onClick, Modifier.fillMaxWidth().height(38.dp),
        requestFocus = requestFocus, onFocus = onFocus,
        face = Face.Plain, motion = Motion.None, shape = Shapes.Spine,
        padding = PaddingValues(horizontal = 12.dp),
    ) { focused ->
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Label(
                "$number", size = 16, bold = true, color = if (focused) Palette.Ink else Palette.Gold,
                modifier = Modifier.width(28.dp), align = TextAlign.End,
            )
            Spacer(Modifier.width(14.dp))
            Label(
                title, size = 18, modifier = Modifier.weight(1f),
                bold = playing,
                color = when {
                    focused -> Palette.Ink
                    playing -> Palette.Gold
                    else -> Palette.Text
                },
            )
            if (playing) {
                EqBars(if (focused) Palette.Ink else Palette.Gold)
                Spacer(Modifier.width(10.dp))
            }
            Label(length, size = 15, color = if (focused) Palette.Ink else Palette.Dim)
        }
    }
}

/** Three little bars: this one's playing. */
@Composable
fun EqBars(color: Color) {
    Row(Modifier.height(14.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (h in listOf(9, 14, 6)) Box(Modifier.width(4.dp).height(h.dp).background(color, RoundedCornerShape(1.dp)))
    }
}

fun taperLine(rec: Recording): String = if (rec.taper.isBlank()) "" else "taped by ${rec.taper}"

/** "12.3k plays", or blank. */
fun plays(rec: Recording): String = if (rec.downloads > 0) compact(rec.downloads) + " plays" else ""

fun compact(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fk".format(n / 1_000.0)
    else -> n.toString()
}

fun clock(totalSec: Long): String {
    val s = totalSec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
