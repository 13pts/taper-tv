package net.thirteenpoints.tapertv.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * A public webcam. Every cam here is run by a US agency (the Park Service, USGS, NOAA, NASA), so
 * what it shows is public domain; [credit] names the agency anyway.
 *
 * Most are one picture at [url] that the agency replaces every [everyMin] minutes. A cam with a
 * [youtube] id is live video instead: [url] is the agency's short link to its current stream, and
 * [youtube] the last stream id we knew, for when the link doesn't answer.
 *
 * [lat]/[lon] place a cam on the ground, so the tour can skip places where the sun is down. Cams
 * without them look the same day or night (pictures from space). [fit] shows the whole picture
 * rather than filling the screen, for round things on black.
 */
data class LiveCam(
    val id: String,
    val name: String,
    val place: String,
    val credit: String,
    val url: String,
    val everyMin: Int,
    val group: Group,
    val lat: Double? = null,
    val lon: Double? = null,
    val fit: Boolean = false,
    val youtube: String? = null,
) {
    val isVideo: Boolean get() = youtube != null

    enum class Group(val label: String) { Video("Live video"), Parks("National parks"), Space("From space") }
}

/** A cam's picture, and when the cam took it (from the server's Last-Modified, else when it arrived). */
class Shot(val camId: String, val bitmap: Bitmap, val takenAt: Long, val fit: Boolean)

/** The live cams the screensaver can show, the one picked (or the tour), and fetching their pictures. */
object LiveCams {
    const val TOUR = "tour"

    /** How long the tour stays on one cam. */
    const val TOUR_MS = 10 * 60_000L

    private const val UA = "TaperTV/0.1 (Android TV; https://github.com/13pts/taper-tv)"
    private const val MAX_BYTES = 12 * 1024 * 1024

    private val video = LiveCam.Group.Video
    private val parks = LiveCam.Group.Parks
    private val space = LiveCam.Group.Space

    private const val HALEMAUMAU = "Halemaʻumaʻu crater, Hawaiʻi Volcanoes National Park"

    val all = listOf(
        // USGS's three livestream cameras on the rim of Kīlauea's summit crater. The ids are the
        // streams USGS was running in Dec 2026; the short links follow any restart.
        LiveCam(
            "havo-v1", "Kīlauea from the west rim", HALEMAUMAU, "USGS",
            "https://url.usgs.gov/v1cam", 0, video, 19.41, -155.29, youtube = "HggWKlZv9yk",
        ),
        LiveCam(
            "havo-v2", "Kīlauea from the east rim", HALEMAUMAU, "USGS",
            "https://url.usgs.gov/v2cam", 0, video, 19.41, -155.27, youtube = "fiyttmA7YkA",
        ),
        LiveCam(
            "havo-v3", "Kīlauea from the south rim", HALEMAUMAU, "USGS",
            "https://url.usgs.gov/v3cam", 0, video, 19.40, -155.28, youtube = "gXKuUyKt8mc",
        ),
        LiveCam(
            "crla-rim", "Crater Lake", "Crater Lake National Park, Oregon", "NPS",
            "https://www.nps.gov/webcams-crla/camerasinnott.jpg", 1, parks, 42.91, -122.14,
        ),
        LiveCam(
            "mora-mountain", "Mount Rainier from Paradise", "Mount Rainier National Park, Washington", "NPS",
            "https://www.nps.gov/webcams-mora/mountain.jpg", 1, parks, 46.79, -121.74,
        ),
        LiveCam(
            "mora-tatoosh", "The Tatoosh Range", "Mount Rainier National Park, Washington", "NPS",
            "https://www.nps.gov/webcams-mora/tatoosh.jpg", 1, parks, 46.79, -121.74,
        ),
        LiveCam(
            "olym-crescent", "Lake Crescent", "Olympic National Park, Washington", "NPS",
            "https://www.nps.gov/featurecontent/ard/webcams/images/olymlarge.jpg", 15, parks, 48.06, -123.80,
        ),
        LiveCam(
            "glac-mcdonald", "Lake McDonald", "Glacier National Park, Montana", "NPS",
            "https://www.nps.gov/webcams-glac/LakeMcDonald1.jpg", 1, parks, 48.53, -113.99,
        ),
        LiveCam(
            "glac-risingwolf", "Rising Wolf Mountain", "Glacier National Park, Montana", "NPS",
            "https://www.nps.gov/webcams-glac/TwoMedicine1.jpg", 1, parks, 48.49, -113.37,
        ),
        LiveCam(
            "yell-mammoth", "Mammoth Hot Springs", "Yellowstone National Park, Wyoming", "NPS",
            "https://www.nps.gov/webcams-yell/mammoth_parade.jpg", 1, parks, 44.97, -110.70,
        ),
        LiveCam(
            "yell-washburn", "Mount Washburn, looking south", "Yellowstone National Park, Wyoming", "NPS",
            "https://www.nps.gov/webcams-yell/washburn_sw.jpg", 1, parks, 44.80, -110.43,
        ),
        LiveCam(
            "grca-yavapai", "Yavapai Point", "Grand Canyon National Park, Arizona", "NPS",
            "https://www.nps.gov/featurecontent/ard/webcams/images/grcalarge.jpg", 15, parks, 36.07, -112.12,
        ),
        LiveCam(
            "grsm-kuwohi", "Kuwohi", "Great Smoky Mountains National Park, Tennessee", "NPS",
            "https://www.nps.gov/featurecontent/ard/webcams/images/grcdlarge.jpg", 15, parks, 35.56, -83.50,
        ),
        LiveCam(
            "goes-pnw", "The Pacific Northwest from space", "GOES West weather satellite", "NOAA",
            "https://cdn.star.nesdis.noaa.gov/GOES18/ABI/SECTOR/pnw/GEOCOLOR/1200x1200.jpg", 5, space, fit = true,
        ),
        LiveCam(
            "goes-west", "Earth over the Pacific", "GOES West weather satellite", "NOAA",
            "https://cdn.star.nesdis.noaa.gov/GOES18/ABI/FD/GEOCOLOR/1808x1808.jpg", 10, space, fit = true,
        ),
        LiveCam(
            "goes-east", "Earth over the Americas", "GOES East weather satellite", "NOAA",
            "https://cdn.star.nesdis.noaa.gov/GOES19/ABI/FD/GEOCOLOR/1808x1808.jpg", 10, space, fit = true,
        ),
        LiveCam(
            "sdo-sun", "The Sun", "Solar Dynamics Observatory", "NASA",
            "https://sdo.gsfc.nasa.gov/assets/img/latest/latest_1024_0171.jpg", 15, space, fit = true,
        ),
    )

    fun byId(id: String): LiveCam? = all.firstOrNull { it.id == id }

    // ---- The pick, kept on the device -------------------------------------------------

    /** A cam's id, or [TOUR]. */
    var choice by mutableStateOf(TOUR)
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs = p
        val saved = p.getString("livecam", TOUR) ?: TOUR
        choice = if (saved == TOUR || byId(saved) != null) saved else TOUR
    }

    fun choose(id: String) {
        choice = id
        prefs?.edit()?.putString("livecam", id)?.apply()
    }

    /** "Tour", or the picked cam's name. */
    fun choiceName(): String = byId(choice)?.name ?: "Tour"

    // ---- Daylight ----------------------------------------------------------------------

    /** How high the sun is over [lat],[lon] at [epochMs], in degrees; good to about one degree. */
    fun sunHeight(lat: Double, lon: Double, epochMs: Long): Double {
        val days = epochMs / 86_400_000.0 - 10_957.5 // days since noon, Jan 1 2000 (UTC)
        val anomaly = Math.toRadians((357.529 + 0.98560028 * days).mod(360.0))
        val meanLon = (280.459 + 0.98564736 * days).mod(360.0)
        val eclipticLon = Math.toRadians(meanLon + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val tilt = Math.toRadians(23.439 - 0.00000036 * days)
        val rightAscension = atan2(cos(tilt) * sin(eclipticLon), cos(eclipticLon))
        val declination = asin(sin(tilt) * sin(eclipticLon))
        val siderealHours = (18.697374558 + 24.06570982441908 * days).mod(24.0)
        val hourAngle = Math.toRadians(siderealHours * 15.0 + lon) - rightAscension
        val latRad = Math.toRadians(lat)
        return Math.toDegrees(
            asin(sin(latRad) * sin(declination) + cos(latRad) * cos(declination) * cos(hourAngle))
        )
    }

    /** False when the sun is down at the cam, so its picture is mostly dark. Space cams are always lit. */
    fun lit(cam: LiveCam, now: Long = System.currentTimeMillis()): Boolean {
        val lat = cam.lat ?: return true
        val lon = cam.lon ?: return true
        return sunHeight(lat, lon, now) > 4.0
    }

    /** The tour's next stop after [current]: the next cam in daylight, skipping any in [skip]. */
    fun nextOnTour(current: String?, now: Long = System.currentTimeMillis(), skip: Set<String> = emptySet()): LiveCam {
        val start = all.indexOfFirst { it.id == current }
        for (step in 1..all.size) {
            val cam = all[(start + step).mod(all.size)]
            if (cam.id !in skip && lit(cam, now)) return cam
        }
        return all.firstOrNull { it.id !in skip && it.group == space } ?: all.last()
    }

    // ---- Live video --------------------------------------------------------------------

    private val videoIdPattern = Regex("""(?:[?&]v=|youtu\.be/|/live/|/embed/)([A-Za-z0-9_-]{11})""")
    private val videoIds = HashMap<String, Pair<String, Long>>()

    /**
     * The YouTube id of [cam]'s live stream right now. The agency's short link is followed one
     * redirect at a time until an address names the stream; no YouTube page is ever fetched. When
     * the link doesn't lead to one, the last id we knew stands in.
     */
    suspend fun videoId(cam: LiveCam): String? {
        val known = cam.youtube ?: return null
        val now = System.currentTimeMillis()
        synchronized(videoIds) {
            videoIds[cam.id]?.let { (id, at) -> if (now - at < 3 * 60 * 60_000L) return id }
        }
        val found = withContext(Dispatchers.IO) { runCatching { followToVideo(cam.url) }.getOrNull() }
        if (found != null) synchronized(videoIds) { videoIds[cam.id] = found to now }
        return found ?: known
    }

    private fun followToVideo(start: String): String? {
        var link = start
        repeat(6) {
            videoIdPattern.find(link)?.let { return it.groupValues[1] }
            val url = URL(link)
            // At YouTube's door with no stream named: stop rather than read its page.
            if (url.host.endsWith("youtube.com") || url.host == "youtu.be") return null
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                conn.setRequestProperty("User-Agent", UA)
                val code = conn.responseCode
                val next = conn.getHeaderField("Location")
                if (code !in 300..399 || next.isNullOrBlank()) return null
                link = URL(url, next).toString()
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    // ---- Pictures ----------------------------------------------------------------------

    /** How often to ask a cam for a newer picture. Asking is cheap: the server says "same one" in a few bytes. */
    fun checkEveryMs(cam: LiveCam): Long = (cam.everyMin * 60_000L / 3).coerceIn(60_000L, 300_000L)

    private class Slot {
        val lock = Mutex()
        var shot: Shot? = null
        var etag: String? = null
        var modified: String? = null
        var checkedAt = 0L
    }

    private val slots = HashMap<String, Slot>()

    /** Cams whose pictures are kept, newest first. Two is enough to fade from one to the next. */
    private val kept = ArrayList<String>()

    private fun keep(id: String) = synchronized(slots) {
        kept.remove(id)
        kept.add(0, id)
        while (kept.size > 2) slots[kept.removeAt(kept.lastIndex)]?.shot = null
    }

    /**
     * The cam's latest picture, scaled to about [width]×[height]. The server is asked only when the
     * copy here is due a check, so the screensaver and anything else showing the same cam share one
     * download. Null when the cam doesn't answer with a picture.
     */
    suspend fun latest(cam: LiveCam, width: Int, height: Int): Shot? {
        val slot = synchronized(slots) { slots.getOrPut(cam.id) { Slot() } }
        return slot.lock.withLock {
            val now = System.currentTimeMillis()
            val have = slot.shot
            if (have != null && now - slot.checkedAt < checkEveryMs(cam) - 5_000L) return@withLock have
            val fresh = withContext(Dispatchers.IO) { runCatching { download(cam, slot, width, height) }.getOrNull() }
            slot.checkedAt = now
            when (fresh) {
                null -> null
                Unchanged -> have
                is Shot -> fresh.also { slot.shot = it; keep(cam.id) }
                else -> null
            }
        }
    }

    private object Unchanged

    /** A [Shot], [Unchanged] when the server says the picture here is still current, or null. */
    private fun download(cam: LiveCam, slot: Slot, width: Int, height: Int): Any? {
        val conn = URL(cam.url).openConnection() as HttpURLConnection
        var ok = false
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "image/jpeg,image/*;q=0.8")
            if (slot.shot != null) {
                slot.etag?.let { conn.setRequestProperty("If-None-Match", it) }
                slot.modified?.let { conn.setRequestProperty("If-Modified-Since", it) }
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                ok = true
                return Unchanged
            }
            if (code !in 200..299) return null
            val bytes = conn.inputStream.use { readCapped(it) } ?: return null
            val bitmap = decode(bytes, width, height) ?: return null
            ok = true
            slot.etag = conn.getHeaderField("ETag")
            slot.modified = conn.getHeaderField("Last-Modified")
            val taken = conn.getHeaderFieldDate("Last-Modified", 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
            return Shot(cam.id, bitmap, taken, cam.fit)
        } finally {
            // A connection that finished cleanly goes back to the pool for the next check.
            if (!ok) conn.disconnect()
        }
    }

    private fun readCapped(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream(256 * 1024)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
        return out.toByteArray()
    }

    /** Decodes at the smallest power-of-two step that still covers [width]×[height]. */
    private fun decode(bytes: ByteArray, width: Int, height: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
