package net.thirteenpoints.tapertv.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

data class Artist(val id: String, val name: String, val count: Int = 0)

/** One taped source of one show. A show (artist + date) usually has several. */
data class Recording(
    val id: String,
    val title: String,
    val artist: String,
    val date: String,
    val year: String,
    val venue: String,
    val city: String,
    val taper: String,
    val source: String,
    val rating: Double,
    val downloads: Long,
) {
    val isSoundboard: Boolean
        get() {
            val hay = (id + " " + source).lowercase()
            return "sbd" in hay || "soundboard" in hay || "matrix" in hay
        }
    val place: String
        get() = listOf(venue, city).filter { it.isNotBlank() }.joinToString(", ")

    /** Where the tape came from, as tapers sort it: a soundboard, a matrix of board and mics, or the room. */
    val sourceKind: SourceKind
        get() {
            val hay = (id + " " + source).lowercase()
            return when {
                "matrix" in hay || "mtx" in hay -> SourceKind.Matrix
                "sbd" in hay || "soundboard" in hay -> SourceKind.Soundboard
                else -> SourceKind.Audience
            }
        }

    val tape: TapeInfo
        get() = TapeInfo(artist.ifBlank { title }, date, place)
}

enum class SourceKind(val label: String) { Soundboard("Soundboard"), Matrix("Matrix"), Audience("Audience") }

data class Track(val title: String, val lengthSec: Int, val url: String)

/** What's written on a show's cassette. */
data class TapeInfo(val artist: String, val date: String, val place: String)

data class RecordingDetail(
    val recording: Recording,
    val description: String,
    val lineage: String,
    val transferer: String,
    val notes: String,
    val tracks: List<Track>,
)

data class Show(val date: String, val place: String, val sources: List<Recording>)

data class TaperHit(val name: String, val count: Int)

data class Clip(val id: String, val title: String)

/** Where screensaver footage comes from. Both collections are free-to-use film on archive.org. */
enum class VideoSet(val collection: String) {
    Nature("stock_footage"),
    Vintage("prelinger"),
}

/**
 * Thin client for archive.org's public search + metadata endpoints. Every answer is kept on the TV
 * ([Cache]) for a while, so a screen you've seen before opens at once, and independent questions go
 * out together rather than one after another.
 */
object Archive {
    private const val BASE = "https://archive.org"
    private const val UA = "TaperTV/0.1 (Android TV; https://github.com/13pts/taper-tv)"
    private const val REC_FIELDS =
        "identifier,title,creator,date,year,venue,coverage,taper,source,avg_rating,downloads"
    // Three homes for taped shows. The Live Music Archive (etree) gives each opted-in band its own
    // collection. The Tapers Section and Community Audio hold everything else, filed under the
    // artist's name. Community Audio also holds podcasts and the like, so it is only ever searched
    // by artist name or taper name, never browsed wholesale.
    private const val LIVE = "collection:(etree OR taperssection) AND mediatype:(etree OR audio)"
    private const val ANY_TAPE =
        "collection:(etree OR taperssection OR opensource_audio) AND mediatype:(etree OR audio)"
    private const val TAPERS_SECTION = "collection:(taperssection OR opensource_audio) AND mediatype:audio"
    const val CREATOR_PREFIX = "creator:"

    // How long an answer counts as fresh. Older copies still show at once; a fresh one follows.
    private const val HOUR = 60L * 60 * 1000
    private const val DAY = 24 * HOUR
    private const val WEEK = 7 * DAY
    private const val SEARCHES = 6 * HOUR

    /** Points the cache at the app's cache folder. Call once at startup. */
    fun init(context: Context) = Cache.init(context)

    /** The query that scopes to one artist, whichever home their tapes live in. */
    private fun artistScope(artistId: String): String =
        if (artistId.startsWith(CREATOR_PREFIX)) {
            "creator:${phrase(artistId.removePrefix(CREATOR_PREFIX))} AND $TAPERS_SECTION"
        } else {
            "collection:$artistId AND mediatype:etree"
        }

    // ---- Cache passes ----------------------------------------------------------------------

    /** How one load may use the cache: see [quickPass] and [freshPass]. */
    private class CachePass(val takeStale: Boolean) : AbstractCoroutineContextElement(CachePass) {
        companion object Key : CoroutineContext.Key<CachePass>

        @Volatile
        var usedStale = false
    }

    /**
     * Runs [block] taking any cached copy, however old, so a screen can draw straight away. The flag
     * says whether any of it was past its fresh-for time, in which case a [freshPass] should follow.
     */
    suspend fun <T> quickPass(block: suspend () -> T): Pair<T, Boolean> {
        val pass = CachePass(takeStale = true)
        val value = withContext(pass) { block() }
        return value to pass.usedStale
    }

    /** Runs [block] going back to archive.org for anything past its fresh-for time. */
    suspend fun <T> freshPass(block: suspend () -> T): T = withContext(CachePass(takeStale = false)) { block() }

    /**
     * One archive.org answer: the cached copy if it's younger than [maxAge], otherwise a new one. In a
     * quick pass any cached copy will do. If archive.org can't be reached, an old copy beats an error.
     */
    private suspend fun get(url: String, maxAge: Long): String {
        val pass = currentCoroutineContext()[CachePass]
        val cached = Cache.memory(url) ?: withContext(Dispatchers.IO) { Cache.disk(url) }
        if (cached != null) {
            if (System.currentTimeMillis() - cached.at < maxAge) return cached.body
            if (pass != null && pass.takeStale) {
                pass.usedStale = true
                return cached.body
            }
        }
        return try {
            withContext(Dispatchers.IO) {
                val body = fetch(url)
                if (keepable(body)) Cache.put(url, body, System.currentTimeMillis())
                body
            }
        } catch (e: IOException) {
            cached?.body ?: throw e
        }
    }

    /** Only JSON that isn't an error report goes in the cache, so one bad answer can't stick around. */
    private fun keepable(body: String): Boolean {
        val start = body.trimStart()
        return start.startsWith("{") && !start.contains("\"error\"")
    }

    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 45000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        var done = false
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("archive.org answered HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            done = true
            return body
        } finally {
            // A call that read its answer to the end hands its connection back to the pool for the
            // next one, which skips a TLS handshake with archive.org. Only a failed call hangs up.
            if (!done) conn.disconnect()
        }
    }

    /**
     * Opens the connections a track needs, archive.org and the storage server it redirects to, and
     * leaves them in the pool, so pressing Play skips both handshakes. Any failure is ignored.
     */
    suspend fun warmStream(url: String) {
        withContext(Dispatchers.IO) {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "HEAD"
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.setRequestProperty("User-Agent", UA)
                if (conn.responseCode in 200..299) conn.inputStream.close() else conn.disconnect()
            } catch (e: Exception) {
                // Only a head start; the player connects on its own either way.
            }
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private suspend fun search(q: String, fields: String, sort: String, rows: Int, maxAge: Long): List<JSONObject> {
        val url = "$BASE/advancedsearch.php?q=${enc(q)}&fl=${enc(fields)}" +
            "&sort=${enc(sort)}&rows=$rows&page=1&output=json"
        val docs = JSONObject(get(url, maxAge)).optJSONObject("response")?.optJSONArray("docs") ?: JSONArray()
        return (0 until docs.length()).mapNotNull { docs.optJSONObject(it) }
    }

    /** archive.org fields are loosely typed: a value can be a string, a number or an array. */
    private fun JSONObject.str(key: String): String {
        val v = opt(key) ?: return ""
        return when (v) {
            is JSONArray -> if (v.length() > 0) v.opt(0)?.toString().orEmpty() else ""
            JSONObject.NULL -> ""
            else -> v.toString()
        }.trim()
    }

    private fun JSONObject.strAll(key: String): List<String> {
        val v = opt(key) ?: return emptyList()
        return when (v) {
            is JSONArray -> (0 until v.length()).mapNotNull { v.opt(it)?.toString()?.trim() }
            JSONObject.NULL -> emptyList()
            else -> listOf(v.toString().trim())
        }.filter { it.isNotBlank() }
    }

    private fun toRecording(d: JSONObject): Recording {
        val date = d.str("date").take(10)
        return Recording(
            id = d.str("identifier"),
            title = d.str("title"),
            artist = d.str("creator"),
            date = date,
            year = d.str("year").ifBlank { date.take(4) },
            venue = d.str("venue"),
            city = d.str("coverage"),
            taper = d.strAll("taper").joinToString(", "),
            source = d.str("source"),
            rating = d.str("avg_rating").toDoubleOrNull() ?: 0.0,
            downloads = d.str("downloads").toDoubleOrNull()?.toLong() ?: 0L,
        )
    }

    /** Strip Solr syntax out of typed text so a stray quote or colon can't break the query. */
    private fun clean(text: String): String =
        text.replace(Regex("[\"():\\[\\]{}^~*?\\\\/!+\\-&|]"), " ").trim().replace(Regex("\\s+"), " ")

    private fun words(text: String): String = clean(text).split(" ").filter { it.isNotBlank() }.joinToString(" AND ")

    private fun phrase(text: String): String = "\"" + text.replace("\"", " ").replace("\\", " ").trim() + "\""

    private fun thisYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

    // ---- Artists -------------------------------------------------------------------------

    suspend fun topArtists(): List<Artist> =
        search("mediatype:collection AND collection:etree", "identifier,title,item_count", "downloads desc", 300, DAY)
            .map(::toArtist).filter { it.id.isNotBlank() && it.id != "etree" }

    suspend fun searchArtists(text: String): List<Artist> {
        val w = words(text)
        if (w.isBlank()) return emptyList()
        return coroutineScope {
            val bandsAsked = async {
                search(
                    "mediatype:collection AND collection:etree AND title:($w)",
                    "identifier,title,item_count", "downloads desc", 60, SEARCHES,
                ).map { toArtist(it) }.filter { it.id.isNotBlank() }
            }
            // Artists with no Live Music Archive collection of their own (John Scofield, say) only
            // exist as a name on Tapers Section and Community Audio recordings, so tally those too.
            val namesAsked = async {
                search("$TAPERS_SECTION AND creator:($w)", "creator", "downloads desc", 1000, SEARCHES)
                    .map { it.str("creator") }
            }
            val bands = bandsAsked.await()
            val known = bands.map { it.name.lowercase() }.toSet()
            val others = namesAsked.await()
                .filter { it.isNotBlank() && it.lowercase() !in known }
                .groupingBy { it }.eachCount()
                .map { Artist(CREATOR_PREFIX + it.key, it.key, it.value) }
                .sortedByDescending { it.count }
            bands + others
        }
    }

    private fun toArtist(d: JSONObject) = Artist(
        id = d.str("identifier"),
        name = d.str("title").ifBlank { d.str("identifier") },
        count = d.str("item_count").toDoubleOrNull()?.toInt() ?: 0,
    )

    /** Years an artist has recordings for, newest first. Two tiny queries, asked at the same time. */
    suspend fun artistYears(artistId: String): List<Int> = coroutineScope {
        val q = "${artistScope(artistId)} AND year:[1900 TO 2100]"
        val firstAsked = async { search(q, "year", "year asc", 1, DAY).firstOrNull()?.str("year")?.toDoubleOrNull()?.toInt() }
        val lastAsked = async { search(q, "year", "year desc", 1, DAY).firstOrNull()?.str("year")?.toDoubleOrNull()?.toInt() }
        val first = firstAsked.await()
        val last = lastAsked.await()
        if (first == null || last == null) emptyList() else (last downTo first).toList()
    }

    suspend fun showsForYear(artistId: String, year: Int): List<Show> {
        // This year's list grows as tapers upload; older years hardly change.
        val age = if (year >= thisYear()) SEARCHES else DAY
        return groupShows(search("${artistScope(artistId)} AND year:$year", REC_FIELDS, "date asc", 2000, age)
            .map(::toRecording))
    }

    fun groupShows(recs: List<Recording>): List<Show> =
        recs.filter { it.id.isNotBlank() }
            .groupBy { it.date }
            .map { (date, sources) ->
                Show(date, sources.firstOrNull { it.place.isNotBlank() }?.place.orEmpty(), sources)
            }
            .sortedBy { it.date }

    // ---- Tapers --------------------------------------------------------------------------

    suspend fun byTaper(name: String): List<Recording> =
        search("$ANY_TAPE AND taper:${phrase(name)}", REC_FIELDS, "date desc", 1000, 12 * HOUR)
            .map(::toRecording).filter { it.id.isNotBlank() }

    /** There is no taper index to browse, so we search recordings and tally the taper names on them. */
    suspend fun findTapers(text: String): List<TaperHit> {
        val w = words(text)
        if (w.isBlank()) return emptyList()
        val needle = clean(text).lowercase().split(" ")
        return search("$ANY_TAPE AND taper:($w)", "taper", "downloads desc", 2000, 12 * HOUR)
            .flatMap { it.strAll("taper") }
            .filter { name -> needle.all { it in name.lowercase() } }
            .groupingBy { it }.eachCount()
            .map { TaperHit(it.key, it.value) }
            .sortedByDescending { it.count }
    }

    // ---- Search / discovery --------------------------------------------------------------

    suspend fun searchRecordings(text: String): List<Recording> {
        val w = words(text)
        if (w.isBlank()) return emptyList()
        return coroutineScope {
            // Shows BY the artist come first, newest first. Without this, a search for a sideman
            // is buried under the famous bands he sat in with.
            val byArtist = async { search("$ANY_TAPE AND creator:($w)", REC_FIELDS, "date desc", 200, SEARCHES) }
            val mentions = async { search("$LIVE AND ($w)", REC_FIELDS, "downloads desc", 150, SEARCHES) }
            (byArtist.await() + mentions.await()).map { toRecording(it) }
                .filter { it.id.isNotBlank() }
                .distinctBy { it.id }
        }
    }

    /** What the Search screen shows: up to six bands, then shows. All four lookups go out at once. */
    suspend fun searchAll(text: String): Pair<List<Artist>, List<Recording>> = coroutineScope {
        val artists = async { searchArtists(text).take(6) }
        val recs = async { searchRecordings(text) }
        artists.await() to recs.await()
    }

    /** Today's month and day, like "05-08": the date On This Day looks up. */
    fun today(): String {
        val cal = Calendar.getInstance()
        return String.format(Locale.US, "%02d-%02d", cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
    }

    suspend fun onThisDay(): List<Recording> {
        val md = today()
        val dates = (1959..thisYear()).joinToString(" OR ") { "date:$it-$md" }
        return search("$LIVE AND ($dates)", REC_FIELDS, "downloads desc", 300, 12 * HOUR)
            .map(::toRecording).filter { it.id.isNotBlank() }
    }

    /** Every band's tapes from one year, most-played first. */
    suspend fun topShowsOfYear(year: Int): List<Recording> =
        search("$LIVE AND year:$year", REC_FIELDS, "downloads desc", 300, if (year >= thisYear()) SEARCHES else 12 * HOUR)
            .map(::toRecording).filter { it.id.isNotBlank() }

    // ---- Screensaver footage ---------------------------------------------------------------

    // These collections also hold disaster reels and bomb tests. Nobody wants those behind a show.
    private val grim = listOf(
        "bomb", "atomic", "nuclear", "hydrogen", "disaster", "war", "crash", "collapse", "explosion",
        "hindenburg", "riot", "death", "dead", "kill", "nazi", "hitler", "execution", "shoot", "gun",
        "accident", "terror", "attack", "military", "army", "weapon", "missile", "surgery", "disease",
        "venereal", "drug", "narcotic", "murder", "funeral", "9/11", "assassin",
    )
    private val scenic = listOf(
        "sky", "cloud", "star", "time lapse", "timelapse", "time-lapse", "ocean", "sea ", "water", "wave",
        "river", "waterfall", "flame", "fire", "flower", "forest", "tree", "sunset", "sunrise", "moon",
        "aurora", "rain", "snow", "mountain", "aquarium", "fish", "jellyfish", "space", "earth", "nebula",
        "lava", "smoke", "ink", "lake", "beach", "garden", "bird", "butterfl", "night", "city lights", "leaves",
    )

    suspend fun videoClips(set: VideoSet): List<Clip> =
        search("collection:${set.collection} AND mediatype:movies", "identifier,title", "downloads desc", 400, WEEK)
            .map { Clip(it.str("identifier"), it.str("title")) }
            .filter { clip ->
                val t = " " + clip.title.lowercase() + " "
                clip.id.isNotBlank() && grim.none { it in t } && (set != VideoSet.Nature || scenic.any { it in t })
            }

    /** The small streaming copy of a film, or null if the item has none. */
    suspend fun videoUrl(id: String): String? {
        val files = JSONObject(get("$BASE/metadata/${Uri.encode(id)}", WEEK)).optJSONArray("files") ?: return null
        val all = (0 until files.length()).mapNotNull { files.optJSONObject(it) }
            .filter { it.str("name").endsWith(".mp4", ignoreCase = true) }
        val pick = all.filter { it.str("format") == "h.264" }.minByOrNull { it.str("size").toLongOrNull() ?: Long.MAX_VALUE }
            ?: all.firstOrNull { it.str("format") == "512Kb MPEG4" }
            ?: return null
        return "$BASE/download/${Uri.encode(id)}/${Uri.encode(pick.str("name"), "/")}"
    }

    // ---- One recording -------------------------------------------------------------------

    suspend fun detail(id: String): RecordingDetail {
        val root = JSONObject(get("$BASE/metadata/${Uri.encode(id)}", DAY))
        val m = root.optJSONObject("metadata") ?: throw IOException("That recording isn't on archive.org any more")
        val rec = toRecording(m)
        val files = root.optJSONArray("files") ?: JSONArray()
        val all = (0 until files.length()).mapNotNull { files.optJSONObject(it) }

        fun pick(test: (JSONObject) -> Boolean) = all.filter(test)
        // MP3 first: every Live Music Archive item has it and every TV decodes it.
        val chosen = pick { it.str("format") == "VBR MP3" }
            .ifEmpty { pick { it.str("name").endsWith(".mp3", ignoreCase = true) } }
            .ifEmpty { pick { it.str("format") == "Ogg Vorbis" } }
            .ifEmpty { pick { it.str("format").contains("Flac", ignoreCase = true) } }

        val tracks = chosen
            .sortedWith(compareBy({ trackNo(it.str("track")) }, { it.str("name") }))
            .map { f ->
                val name = f.str("name")
                Track(
                    title = f.str("title").ifBlank { name.substringAfterLast('/').substringBeforeLast('.') },
                    lengthSec = parseLength(f.str("length")),
                    url = "$BASE/download/${Uri.encode(id)}/${Uri.encode(name, "/")}",
                )
            }

        return RecordingDetail(
            recording = rec,
            description = m.str("description"),
            lineage = m.str("lineage"),
            transferer = m.str("transferer"),
            notes = m.str("notes"),
            tracks = tracks,
        )
    }

    private fun trackNo(s: String): Int = s.substringBefore('/').trim().toIntOrNull() ?: Int.MAX_VALUE

    /** Lengths come as "03:05", "1:02:33" or plain seconds like "185.12". */
    private fun parseLength(s: String): Int {
        if (s.isBlank()) return 0
        if (':' !in s) return s.toDoubleOrNull()?.toInt() ?: 0
        return s.split(":").fold(0) { acc, part -> acc * 60 + (part.trim().toDoubleOrNull()?.toInt() ?: 0) }
    }
}
