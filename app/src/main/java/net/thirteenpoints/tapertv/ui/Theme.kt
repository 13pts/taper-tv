package net.thirteenpoints.tapertv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import net.thirteenpoints.tapertv.R
import net.thirteenpoints.tapertv.data.SourceKind
import java.util.Calendar

/**
 * The tape shelf. Colors come from the cassette itself: magnetic-tape brown behind everything,
 * smoked-case brown for cards and keys, J-card paper for text, and the TaperTV shell's yellow for
 * whatever the remote is on.
 */
object Palette {
    val Bg = Color(0xFF1A120C)        // tape oxide: the background
    val Panel = Color(0xFF2B1E15)     // smoked case: cards
    val PanelHi = Color(0xFF3A291C)   // a key's raised face
    val Pressed = Color(0xFF120C08)   // a key held down
    val KeyEdge = Color(0xFF0E0906)   // the shadow under a key
    val Text = Color(0xFFF2E6CC)      // J-card paper
    val Dim = Color(0xFFAE9C83)
    val Faint = Color(0xFF76654F)
    val Gold = Color(0xFFF6B021)      // the TaperTV shell: focus, lit LEDs
    val Flame = Color(0xFFE8783C)
    val Red = Color(0xFFCA363B)       // the logo's lettering
    val Tan = Color(0xFFCDBB9C)
    val Ink = Color(0xFF211D1E)       // print on paper and on yellow
    val Led = Color(0xFF4A3726)       // an LED that's off
    val Track = Color(0xFF46331F)     // the empty part of a progress bar
}

/** The stripe on a show's spine says where its best tape came from. */
fun sourceColor(kind: SourceKind): Color = when (kind) {
    SourceKind.Soundboard -> Palette.Gold
    SourceKind.Matrix -> Palette.Flame
    SourceKind.Audience -> Palette.Tan
}

/** Caprasimo, the tape labels' lettering: band names and screen titles. */
val Display = FontFamily(Font(R.font.caprasimo))

/** Barlow Semi Condensed: everything else. Reads well from across the room. */
val Ui = FontFamily(
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold),
)

/** The default for all text: Barlow, medium, with figures that line up in columns. */
val BaseText = TextStyle(fontFamily = Ui, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", color = Palette.Text)

/** Dates the way people say them. Partial dates ("1977-05", "1977-05-00") come back as far as they go. */
object Dates {
    private val SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val LONG = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )
    private val DAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    private class Parts(val year: Int?, val month: Int?, val day: Int?)

    private fun parts(date: String): Parts {
        val p = date.trim().split("-")
        val y = p.getOrNull(0)?.toIntOrNull()?.takeIf { it in 1000..2999 }
        val m = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 }
        val d = p.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 }
        return Parts(y, m, if (m == null) null else d)
    }

    /** "May 8", or "May" for a month-only date, or the year. */
    fun short(date: String): String {
        val p = parts(date)
        return when {
            p.month != null && p.day != null -> "${SHORT[p.month - 1]} ${p.day}"
            p.month != null -> SHORT[p.month - 1]
            p.year != null -> p.year.toString()
            else -> date.ifBlank { "Undated" }
        }
    }

    fun year(date: String): String = parts(date).year?.toString().orEmpty()

    /** "Sunday", or blank when the date isn't a whole one. */
    fun weekday(date: String): String {
        val p = parts(date)
        if (p.year == null || p.month == null || p.day == null) return ""
        val cal = Calendar.getInstance()
        cal.clear()
        cal.set(p.year, p.month - 1, p.day)
        return DAYS[cal.get(Calendar.DAY_OF_WEEK) - 1]
    }

    /** "Sunday, May 8, 1977". */
    fun long(date: String): String {
        val p = parts(date)
        return when {
            p.year != null && p.month != null && p.day != null ->
                "${weekday(date)}, ${LONG[p.month - 1]} ${p.day}, ${p.year}"
            p.year != null && p.month != null -> "${LONG[p.month - 1]} ${p.year}"
            p.year != null -> p.year.toString()
            else -> date
        }
    }

    /** "May 8, 1977". */
    fun medium(date: String): String {
        val p = parts(date)
        return when {
            p.year != null && p.month != null && p.day != null -> "${SHORT[p.month - 1]} ${p.day}, ${p.year}"
            p.year != null && p.month != null -> "${SHORT[p.month - 1]} ${p.year}"
            p.year != null -> p.year.toString()
            else -> date
        }
    }
}
