package net.thirteenpoints.tapertv.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import net.thirteenpoints.tapertv.data.Recording
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Tape-label artwork for one show: the band, the date and the room, written on a yellow TaperTV
 * cassette. The TV's home screen shows it on the Now Playing card and on each Recently Played card.
 *
 * Nothing is stored ahead of time. The link carries the words to write, and [ArtProvider] draws
 * the picture the first time anything asks for it, then keeps it in the cache folder.
 */
object Art {
    private const val SIZE = 512

    // Bump when the drawing changes, so cards drawn the old way get redrawn.
    private const val STYLE = "1"
    private const val MAX_FILES = 300

    private val GOLD = Color.rgb(0xF6, 0xB0, 0x21)
    private val RED = Color.rgb(0xCA, 0x36, 0x3B)
    private val INK = Color.rgb(0x21, 0x1D, 0x1E)
    private val OUTLINE = Color.rgb(0x11, 0x11, 0x11)
    private val GRAY = Color.rgb(0x5E, 0x58, 0x52)

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /** A link to this show's picture. Safe to hand to other apps: it holds nothing but the label text. */
    fun uri(context: Context, rec: Recording): Uri = Uri.Builder()
        .scheme("content")
        .authority(context.packageName + ".art")
        .appendPath("show.png")
        .appendQueryParameter("a", rec.artist.ifBlank { rec.title })
        .appendQueryParameter("d", rec.date)
        .appendQueryParameter("p", rec.place)
        .build()

    /** "1977-05-08" reads as "May 8, 1977". Anything that isn't a full date comes back as it was. */
    fun prettyDate(date: String): String {
        val parts = date.trim().split("-")
        val year = parts.getOrNull(0).orEmpty()
        val month = parts.getOrNull(1)?.toIntOrNull()?.let { MONTHS.getOrNull(it - 1) }
        val day = parts.getOrNull(2)?.toIntOrNull()
        return when {
            year.length != 4 || month == null -> date
            day == null || day == 0 -> "$month $year"
            else -> "$month $day, $year"
        }
    }

    /** The picture for a link made by [uri], drawn now if it isn't in the cache yet. */
    @Synchronized
    fun file(context: Context, uri: Uri): File {
        val artist = uri.getQueryParameter("a").orEmpty().trim().take(80)
        val date = uri.getQueryParameter("d").orEmpty().trim().take(20)
        val place = uri.getQueryParameter("p").orEmpty().trim().take(140)
        val dir = File(context.cacheDir, "art").apply { mkdirs() }
        val out = File(dir, key(artist, date, place) + ".png")
        if (out.length() > 0) return out

        prune(dir)
        val bitmap = draw(context, artist, date, place)
        val tmp = File(dir, out.name + ".tmp")
        FileOutputStream(tmp).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        if (!tmp.renameTo(out)) tmp.copyTo(out, overwrite = true).also { tmp.delete() }
        return out
    }

    private fun key(vararg parts: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest((listOf(STYLE) + parts).joinToString("\u0000").toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** Keeps the cache from growing forever: past [MAX_FILES], the oldest pictures go. */
    private fun prune(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        if (files.size < MAX_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES * 3 / 4).forEach { it.delete() }
    }

    private var bandFace: Typeface? = null

    /** Caprasimo (SIL Open Font License), the closest free match for the logo's lettering. */
    private fun bandTypeface(context: Context): Typeface =
        bandFace ?: runCatching { Typeface.createFromAsset(context.assets, "fonts/caprasimo.ttf") }
            .getOrDefault(Typeface.create(Typeface.SERIF, Typeface.BOLD))
            .also { bandFace = it }

    private fun draw(context: Context, artist: String, date: String, place: String): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // The shell.
        c.drawColor(GOLD)

        // The paper label, top corners cut off like a real cassette's.
        paint.color = Color.WHITE
        c.drawPath(
            Path().apply {
                moveTo(80f, 44f); lineTo(432f, 44f); lineTo(474f, 86f); lineTo(474f, 360f)
                quadTo(474f, 370f, 464f, 370f); lineTo(48f, 370f); quadTo(38f, 370f, 38f, 360f)
                lineTo(38f, 86f); close()
            },
            paint,
        )

        // Side A.
        paint.color = INK
        c.drawRoundRect(RectF(58f, 64f, 92f, 98f), 5f, 5f, paint)
        val badge = text(Typeface.DEFAULT_BOLD, 24f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        c.drawText("A", 75f, 81f - (badge.ascent() + badge.descent()) / 2f, badge)

        // Screws in the corners, and the one above the tape opening.
        screw(c, paint, 26f, 26f, 12f)
        screw(c, paint, 486f, 26f, 12f)
        screw(c, paint, 26f, 486f, 12f)
        screw(c, paint, 486f, 486f, 12f)
        screw(c, paint, 256f, 422f, 9f)

        // The bottom edge: the tape opening, two capstan holes and two guide holes.
        paint.color = INK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.strokeJoin = Paint.Join.ROUND
        c.drawPath(Path().apply { moveTo(124f, 516f); lineTo(150f, 396f); lineTo(362f, 396f); lineTo(388f, 516f) }, paint)
        paint.style = Paint.Style.FILL
        c.drawCircle(190f, 470f, 13f, paint)
        c.drawCircle(322f, 470f, 13f, paint)
        c.drawRoundRect(RectF(219f, 452f, 237f, 470f), 3f, 3f, paint)
        c.drawRoundRect(RectF(275f, 452f, 293f, 470f), 3f, 3f, paint)

        writeLabel(c, context, artist, date, place)
        return bitmap
    }

    /** Band in big red letters, then the date, then the room, centred between the badge and the label's bottom. */
    private fun writeLabel(c: Canvas, context: Context, artist: String, date: String, place: String) {
        val left = 58f
        val width = 396f
        val top = 110f
        val bottom = 356f

        // Biggest size that fits the band in three lines or fewer.
        val band = artist.ifBlank { "Live tape" }.uppercase()
        val face = bandTypeface(context)
        var size = 92f
        var lines: List<String>
        while (true) {
            val p = text(face, size, RED)
            lines = wrap(band, p, width)
            val fits = lines.size <= 3 && lines.all { p.measureText(it) <= width } && lines.size * size * 1.02f <= 150f
            if (fits || size <= 30f) break
            size -= 2f
        }
        val bandFill = text(face, size, RED)
        if (lines.size > 3) lines = lines.take(3)
        lines = lines.map { ellipsize(it, bandFill, width) }
        val bandLine = size * 1.02f

        val datePaint = text(Typeface.create("sans-serif-condensed", Typeface.BOLD), 42f, INK)
        val dateText = prettyDate(date).uppercase()
        val dateLine = 50f
        val placePaint = text(Typeface.create("sans-serif-condensed", Typeface.NORMAL), 25f, GRAY)
        val placeLine = 30f

        val bandHeight = lines.size * bandLine
        val dateHeight = if (dateText.isBlank()) 0f else 12f + dateLine
        val room = bottom - top - bandHeight - dateHeight
        val placeLines = if (place.isBlank()) emptyList() else {
            val wrapped = wrap(place, placePaint, width)
            val keep = (room / placeLine).toInt().coerceIn(0, 2)
            when {
                keep == 0 -> emptyList()
                wrapped.size <= keep -> wrapped
                else -> wrapped.take(keep - 1) + ellipsize(wrapped.drop(keep - 1).joinToString(" "), placePaint, width)
            }
        }
        val total = bandHeight + dateHeight + placeLines.size * placeLine
        var y = top + ((bottom - top - total) / 2f).coerceAtLeast(0f)

        // Outline first, then the red fill on top, like the logo's lettering.
        val bandOutline = text(face, size, OUTLINE).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.09f
            strokeJoin = Paint.Join.ROUND
        }
        for (line in lines) {
            val baseline = baselineIn(y, bandLine, bandFill)
            c.drawText(line, left, baseline, bandOutline)
            c.drawText(line, left, baseline, bandFill)
            y += bandLine
        }
        if (dateText.isNotBlank()) {
            y += 12f
            c.drawText(ellipsize(dateText, datePaint, width), left, baselineIn(y, dateLine, datePaint), datePaint)
            y += dateLine
        }
        for (line in placeLines) {
            c.drawText(line, left, baselineIn(y, placeLine, placePaint), placePaint)
            y += placeLine
        }
    }

    private fun screw(c: Canvas, paint: Paint, x: Float, y: Float, r: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        c.drawCircle(x, y, r, paint)
        paint.color = GOLD
        val arm = r * 0.6f
        val half = r * 0.22f
        c.drawRect(x - arm, y - half, x + arm, y + half, paint)
        c.drawRect(x - half, y - arm, x + half, y + arm, paint)
    }

    private fun text(face: Typeface, size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = size
        this.color = color
    }

    /** Where to put the baseline so a line of text sits in the middle of a row [height] tall. */
    private fun baselineIn(rowTop: Float, height: Float, p: Paint): Float {
        val fm = p.fontMetrics
        return rowTop + (height - (fm.descent - fm.ascent)) / 2f - fm.ascent
    }

    private fun wrap(text: String, p: Paint, width: Float): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val tryLine = if (current.isEmpty()) word else "$current $word"
            if (current.isEmpty() || p.measureText(tryLine) <= width) current = tryLine
            else { lines += current; current = word }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }

    private fun ellipsize(text: String, p: Paint, width: Float): String {
        if (p.measureText(text) <= width) return text
        var cut = text
        while (cut.isNotEmpty() && p.measureText("$cut…") > width) cut = cut.dropLast(1)
        return cut.trimEnd() + "…"
    }
}
