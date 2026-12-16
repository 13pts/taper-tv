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
import androidx.core.content.res.ResourcesCompat
import net.thirteenpoints.tapertv.R
import net.thirteenpoints.tapertv.data.Recording
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Each show's cassette: the TaperTV logo's own cassette (true proportions, 1.59:1), with the band
 * where the logo says TAPERTV and the date and venue under the reels. The app draws it on its
 * screens; the TV's home screen gets the same picture on the Now Playing card and on each Recently
 * Played card.
 *
 * Nothing is stored ahead of time. A link carries the words to write, and [ArtProvider] draws the
 * picture the first time anything asks for it, then keeps it in the cache folder.
 */
object Art {
    /** The cassette's size in the logo's own units. Everything is drawn in these, then scaled. */
    const val W = 1908.88f
    const val H = 1200.64f
    const val RATIO = W / H

    /** Corner radius of the shell as a share of its width, for shadows and focus rings that follow it. */
    const val CORNER = 52.7f / W

    // Bump when the drawing changes, so cards drawn the old way get redrawn (Recently Played row too).
    const val STYLE = "2"
    private const val MAX_FILES = 300

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /**
     * A link to this show's picture. Safe to hand to other apps: it holds nothing but the label text.
     * [wide] is a 3:2 picture for the Recently Played row; otherwise a square, the cassette centred.
     */
    fun uri(context: Context, rec: Recording, wide: Boolean = false): Uri = Uri.Builder()
        .scheme("content")
        .authority(context.packageName + ".art")
        .appendPath(if (wide) "show-wide.png" else "show.png")
        .appendQueryParameter("a", rec.artist.ifBlank { rec.title })
        .appendQueryParameter("d", rec.date)
        .appendQueryParameter("p", rec.place)
        .appendQueryParameter("s", if (wide) "wide" else "square")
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

    // ---- Painters ---------------------------------------------------------------------------

    private var screenPainter: Painter? = null
    private var filePainter: Painter? = null

    /** The painter the app's screens share. Main thread only. */
    fun screenPainter(context: Context): Painter =
        screenPainter ?: Painter(context.applicationContext).also { screenPainter = it }

    // ---- Pictures for the TV's home screen --------------------------------------------------

    /** The picture for a link made by [uri], drawn now if it isn't in the cache yet. */
    @Synchronized
    fun file(context: Context, uri: Uri): File {
        val artist = uri.getQueryParameter("a").orEmpty().trim().take(80)
        val date = uri.getQueryParameter("d").orEmpty().trim().take(20)
        val place = uri.getQueryParameter("p").orEmpty().trim().take(140)
        val wide = uri.getQueryParameter("s") == "wide"
        val dir = File(context.cacheDir, "art").apply { mkdirs() }
        val out = File(dir, key(artist, date, place, if (wide) "wide" else "square") + ".png")
        if (out.length() > 0) return out

        prune(dir)
        // The whole cassette always shows, at its true shape: a 3:2 card for the row, a square for Now Playing.
        val width = if (wide) 768 else 512
        val height = 512
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val painter = filePainter ?: Painter(context.applicationContext).also { filePainter = it }
        val scale = width / W
        canvas.translate(0f, (height - H * scale) / 2f)
        canvas.scale(scale, scale)
        painter.draw(canvas, painter.label(artist, date, place))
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

    /** What's written on one cassette, measured once so drawing it again is cheap. */
    class Label(val lines: List<String>, val size: Float, val date: String, val place: String)

    /**
     * Draws cassettes in the logo's units (call [Canvas.scale] first). Holds its own paints, so use one
     * painter per thread: [screenPainter] on the main thread, the file painter under [file]'s lock.
     */
    class Painter(context: Context) {
        private val bandFace: Typeface = runCatching { ResourcesCompat.getFont(context, R.font.caprasimo) }.getOrNull()
            ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
        private val boldFace: Typeface = runCatching { ResourcesCompat.getFont(context, R.font.barlow_bold) }.getOrNull()
            ?: Typeface.create("sans-serif-condensed", Typeface.BOLD)
        private val plainFace: Typeface = runCatching { ResourcesCompat.getFont(context, R.font.barlow_medium) }.getOrNull()
            ?: Typeface.create("sans-serif-condensed", Typeface.NORMAL)

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG)

        private val shell = Path().apply { addRoundRect(RectF(0f, 0f, W, H), 52.7f, 52.7f, Path.Direction.CW) }

        // The paper label, its top corners cut off, as on the logo.
        private val paper = Path().apply {
            moveTo(201.05f, 105.35f); lineTo(1713.93f, 105.35f); lineTo(1790.33f, 181.75f); lineTo(1790.33f, 848.52f)
            quadTo(1790.33f, 859.21f, 1779.64f, 859.21f); lineTo(135.33f, 859.21f)
            quadTo(124.65f, 859.21f, 124.65f, 848.52f); lineTo(124.65f, 181.75f); close()
        }

        // The raised panel round the tape opening at the bottom edge.
        private val opening = Path().apply {
            moveTo(322.9f, H); lineTo(385.4f, 923.2f); quadTo(387f, 916f, 393f, 916f)
            lineTo(1516f, 916f); quadTo(1522f, 916f, 1523.5f, 923.2f); lineTo(1586f, H)
        }

        private val housing = RectF(402.8f, 394.6f, 1512.2f, 684.5f)
        private val window = RectF(762.9f, 433.7f, 1152f, 578.6f)
        private val badge = RectF(213.3f, 167.3f, 287.3f, 248.3f)
        private val star = Path()
        private val pack = Path()

        /** Fits the band on one line as big as the logo's lettering, or on two smaller ones. */
        fun label(artist: String, date: String, place: String): Label {
            val band = artist.ifBlank { "Live tape" }.uppercase()
            val width = 1370f
            text.typeface = bandFace
            var size = 205f
            while (size >= 112f) {
                text.textSize = size
                if (text.measureText(band) <= width) return Label(listOf(band), size, date, place)
                size -= 4f
            }
            val words = band.split(Regex("\\s+")).filter { it.isNotEmpty() }
            var best: Label? = null
            for (cut in 1 until words.size) {
                val a = words.subList(0, cut).joinToString(" ")
                val b = words.subList(cut, words.size).joinToString(" ")
                var s = 124f
                while (s >= 64f) {
                    text.textSize = s
                    if (text.measureText(a) <= width && text.measureText(b) <= width) {
                        if (best == null || s > best.size) best = Label(listOf(a, b), s, date, place)
                        break
                    }
                    s -= 4f
                }
            }
            if (best != null) return best
            text.textSize = 64f
            return Label(listOf(ellipsize(band, width)), 64f, date, place)
        }

        /**
         * One cassette, in the logo's units. [spin] turns the reels (degrees); [progress] is how far
         * through the tape is, 0..1, which moves tape from the left pack to the right one.
         */
        fun draw(c: Canvas, label: Label, spin: Float = 0f, progress: Float = 0.36f) {
            // Shell.
            fill.style = Paint.Style.FILL
            fill.color = YELLOW
            c.drawPath(shell, fill)

            // Bottom edge: the tape opening's panel, capstan holes, guide holes, and the middle screw.
            line.color = Color.WHITE
            line.strokeWidth = 9f
            c.drawPath(opening, line)
            fill.color = INK
            c.drawCircle(494.9f, 1117.8f, 38.5f, fill)
            c.drawCircle(1414f, 1117.8f, 38.5f, fill)
            c.drawRoundRect(649f, 1057f, 710.8f, 1118.8f, 5.5f, 5.5f, fill)
            c.drawRoundRect(1198.1f, 1057f, 1259.9f, 1118.8f, 5.5f, 5.5f, fill)
            screw(c, 59.2f, 53.3f, 34.2f)
            screw(c, 1849.7f, 53.3f, 34.2f)
            screw(c, 59.2f, 1147.3f, 34.2f)
            screw(c, 1849.7f, 1147.3f, 34.2f)
            screw(c, 953.6f, 980.8f, 19.8f)

            // Label and its side-A badge.
            fill.color = PAPER
            c.drawPath(paper, fill)
            fill.color = INK
            c.drawRoundRect(badge, 7f, 7f, fill)
            text.typeface = boldFace
            text.textSize = 70f
            text.color = Color.WHITE
            text.textAlign = Paint.Align.CENTER
            c.drawText("A", 250.3f, 232f, text)
            text.textAlign = Paint.Align.LEFT

            // The band, red with a dark outline like the logo's lettering, centred in the strip above the reels.
            text.typeface = bandFace
            text.textSize = label.size
            line.typeface = bandFace
            line.textSize = label.size
            line.color = OUTLINE
            line.strokeWidth = label.size * 0.075f
            text.color = RED
            val lineHeight = label.size
            var y = 105f + (290f - label.lines.size * lineHeight) / 2f + lineHeight * 0.78f
            for (l in label.lines) {
                c.drawText(l, 330f, y, line)
                c.drawText(l, 330f, y, text)
                y += lineHeight
            }

            // Reel housing, tape window, tape packs, reels.
            fill.color = INK
            c.drawRoundRect(housing, 144.9f, 144.9f, fill)
            fill.color = PAPER
            c.drawRoundRect(window, 5f, 5f, fill)
            val p = progress.coerceIn(0f, 1f)
            fill.color = INK
            drawPack(c, left = true, width = 30f + 181f * (1f - p))
            drawPack(c, left = false, width = 30f + 181f * p)
            reel(c, 553f, 539.6f, spin)
            reel(c, 1362f, 539.6f, spin + 12f)

            // Date and venue under the reels.
            text.typeface = boldFace
            text.textSize = 64f
            text.color = INK
            if (label.date.isNotBlank()) {
                c.drawText(ellipsize(prettyDate(label.date).uppercase(), 1560f), 213f, 758f, text)
            }
            if (label.place.isNotBlank()) {
                text.typeface = plainFace
                text.textSize = 52f
                text.color = GRAY
                c.drawText(ellipsize(label.place, 1560f), 213f, 826f, text)
            }
        }

        /** A pack of tape in the window: flat against its side, rounded where it meets the gap. */
        private fun drawPack(c: Canvas, left: Boolean, width: Float) {
            pack.reset()
            val top = 440.6f
            val bottom = 571.7f
            if (left) {
                val apex = 769.8f + width
                pack.moveTo(apex - 15f, top)
                pack.cubicTo(apex - 5.4f, 462.2f, apex, 486.1f, apex, 511.2f)
                pack.cubicTo(apex, 532.5f, apex - 3.8f, 552.8f, apex - 10.8f, bottom)
                pack.lineTo(769.8f, bottom)
                pack.lineTo(769.8f, top)
            } else {
                val apex = 1145.1f - width
                pack.moveTo(apex + 10.7f, bottom)
                pack.cubicTo(apex + 3.8f, 552.8f, apex, 532.5f, apex, 511.2f)
                pack.cubicTo(apex, 486.1f, apex + 5.3f, 462.2f, apex + 14.8f, top)
                pack.lineTo(1145.1f, top)
                pack.lineTo(1145.1f, bottom)
            }
            pack.close()
            c.drawPath(pack, fill)
        }

        /** A reel: white hub with six notches, turned [spin] degrees. */
        private fun reel(c: Canvas, cx: Float, cy: Float, spin: Float) {
            fill.color = Color.WHITE
            c.drawCircle(cx, cy, 106.6f, fill)
            fill.color = INK
            for (k in 0 until 6) {
                c.save()
                c.rotate(30f + k * 60f + spin, cx, cy)
                c.drawRoundRect(cx - 17f, cy - 107f, cx + 17f, cy - 88f, 3f, 3f, fill)
                c.restore()
            }
        }

        /** The logo's screw: a white disc with a four-point star cut into it. */
        private fun screw(c: Canvas, x: Float, y: Float, r: Float) {
            fill.color = Color.WHITE
            c.drawCircle(x, y, r, fill)
            star.reset()
            for (i in 0 until 8) {
                val a = i * Math.PI / 4 + Math.PI / 10
                val rr = if (i % 2 == 0) r * 0.62f else r * 0.2f
                val px = x + (rr * Math.cos(a)).toFloat()
                val py = y + (rr * Math.sin(a)).toFloat()
                if (i == 0) star.moveTo(px, py) else star.lineTo(px, py)
            }
            star.close()
            fill.color = YELLOW
            c.drawPath(star, fill)
        }

        private fun ellipsize(s: String, width: Float): String {
            if (text.measureText(s) <= width) return s
            var cut = s
            while (cut.isNotEmpty() && text.measureText("$cut…") > width) cut = cut.dropLast(1)
            return cut.trimEnd() + "…"
        }
    }

    private val YELLOW = Color.rgb(0xF6, 0xB0, 0x21)
    private val RED = Color.rgb(0xCA, 0x36, 0x3B)
    private val INK = Color.rgb(0x21, 0x1D, 0x1E)
    private val OUTLINE = Color.rgb(0x11, 0x11, 0x11)
    private val PAPER = Color.rgb(0xFB, 0xF6, 0xEA)
    private val GRAY = Color.rgb(0x5E, 0x58, 0x52)
}
