package net.thirteenpoints.tapertv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import net.thirteenpoints.tapertv.data.Archive
import net.thirteenpoints.tapertv.data.RecordingDetail
import java.util.concurrent.atomic.AtomicInteger

/** One archive.org load a screen makes. The key is what lets a prefetch and the screen share it. */
class Spec<T>(val key: String, val block: suspend () -> T)

/** Every load the screens make, named in one place, so a prefetch asks for exactly what the screen will. */
object Specs {
    private fun key(vararg parts: Any?): String = parts.joinToString("\u001F")

    fun topArtists() = Spec(key("artists")) { Archive.topArtists() }
    fun artistSearch(text: String) = Spec(key("artist-search", text)) { Archive.searchArtists(text) }
    fun years(artistId: String) = Spec(key("years", artistId)) { Archive.artistYears(artistId) }
    fun shows(artistId: String, year: Int) = Spec(key("shows", artistId, year)) { Archive.showsForYear(artistId, year) }
    fun detail(id: String) = Spec(key("detail", id)) { Archive.detail(id) }
    fun taper(name: String) = Spec(key("taper", name)) { Archive.byTaper(name) }
    fun taperSearch(text: String) = Spec(key("taper-search", text)) { Archive.findTapers(text) }
    fun search(text: String) = Spec(key("search", text)) { Archive.searchAll(text) }
    fun onThisDay() = Spec(key("on-this-day", Archive.today())) { Archive.onThisDay() }
    fun topOfYear(year: Int) = Spec(key("year-top", year)) { Archive.topShowsOfYear(year) }
}

/**
 * Results of archive.org loads, kept while the app runs, so Back and second visits draw on the first
 * frame. Everyone asking for the same key at the same time (a prefetch, then the screen) shares one
 * load, and a load keeps going if the screen that asked is closed, so its answer isn't wasted.
 */
object Loads {
    // How long a kept result counts as current before a visit checks the cache behind it again.
    private const val CURRENT_MS = 5 * 60_000L
    // Rough cap on what's kept: about one unit per band, show, recording or track held.
    private const val MAX_WEIGHT = 20_000
    // Prefetches allowed at once, so scrolling can't flood archive.org.
    private const val MAX_WARMING = 2

    class Got(val value: Any?, val stale: Boolean)

    /** Where a kept result stands: none kept, current, built from a stale copy, or due a look at the cache. */
    enum class Freshness { None, Current, Stale, Due }

    private class Kept(val value: Any?, val at: Long, val stale: Boolean, val weight: Int)

    private val lock = Any()
    private val kept = LinkedHashMap<String, Kept>(32, 0.75f, true)
    private var weight = 0
    private val quickJobs = HashMap<String, Deferred<Got>>()
    private val freshJobs = HashMap<String, Deferred<Any?>>()
    private val warming = AtomicInteger(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Suppress("UNCHECKED_CAST")
    fun <T> peek(key: String): T? = synchronized(lock) { kept[key]?.value as T? }

    fun freshness(key: String): Freshness {
        synchronized(lock) {
            val k = kept[key] ?: return Freshness.None
            return when {
                k.stale -> Freshness.Stale
                System.currentTimeMillis() - k.at < CURRENT_MS -> Freshness.Current
                else -> Freshness.Due
            }
        }
    }

    /** The quick answer: cached copies of any age will do. The flag says a fresher one may exist. */
    suspend fun quick(key: String, block: suspend () -> Any?): Got =
        share(quickJobs, key) {
            val (value, stale) = Archive.quickPass(block)
            Got(keep(key, value, stale), stale)
        }.await()

    /** The fresh answer: archive.org is asked again for anything past its fresh-for time. Null if that fails. */
    suspend fun fresh(key: String, block: suspend () -> Any?): Any? =
        share(freshJobs, key) {
            try {
                keep(key, Archive.freshPass(block), stale = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }.await()

    /** Starts loading [spec] in the background, so opening it a moment later is instant. */
    fun warm(spec: Spec<*>) {
        val key = spec.key
        synchronized(lock) {
            if (kept.containsKey(key) || quickJobs.containsKey(key)) return
        }
        if (warming.incrementAndGet() > MAX_WARMING) {
            warming.decrementAndGet()
            return
        }
        scope.launch {
            try {
                quick(key) { spec.block() }
            } catch (e: Exception) {
                // A prefetch that fails only means the screen loads it the usual way.
            } finally {
                warming.decrementAndGet()
            }
        }
    }

    private fun <R> share(jobs: HashMap<String, Deferred<R>>, key: String, work: suspend () -> R): Deferred<R> {
        synchronized(lock) {
            jobs[key]?.let { return it }
            val job = scope.async(start = CoroutineStart.LAZY) { work() }
            jobs[key] = job
            job.invokeOnCompletion { synchronized(lock) { if (jobs[key] === job) jobs.remove(key) } }
            job.start()
            return job
        }
    }

    /** Keeps [value] for [key]. If it equals what was kept, the kept object stays, so a screen sees no change. */
    private fun keep(key: String, value: Any?, stale: Boolean): Any? {
        val old = synchronized(lock) { kept[key]?.value }
        val v = if (old != null && old == value) old else value
        val w = weigh(v)
        synchronized(lock) {
            kept.remove(key)?.let { weight -= it.weight }
            kept[key] = Kept(v, System.currentTimeMillis(), stale, w)
            weight += w
            val iter = kept.entries.iterator()
            while (weight > MAX_WEIGHT && iter.hasNext()) {
                val e = iter.next()
                if (e.key == key) continue
                weight -= e.value.weight
                iter.remove()
            }
        }
        return v
    }

    private fun weigh(v: Any?): Int = when (v) {
        is Collection<*> -> 1 + v.size
        is Pair<*, *> -> weigh(v.first) + weigh(v.second)
        is RecordingDetail -> 1 + v.tracks.size
        else -> 1
    }
}

/** The loaded value, or null while loading or after an error. */
val <T> Load<T>?.okValue: T?
    get() = if (this is Load.Ok) value else null

/**
 * Loads [spec] off the main thread and hands back loading / error / result. A result loaded before
 * (by this screen, a prefetch, or an earlier visit) shows on the first frame. If the copy shown was past
 * its fresh-for time, the newer one replaces it as soon as archive.org answers.
 */
@Composable
fun <T> rememberLoad(spec: Spec<T>): Load<T> {
    val key = spec.key
    var state by remember(key) {
        mutableStateOf<Load<T>>(Loads.peek<T>(key)?.let { Load.Ok(it) } ?: Load.Loading)
    }
    val block by rememberUpdatedState(spec.block)
    LaunchedEffect(key) {
        val freshness = Loads.freshness(key)
        if (state is Load.Ok && freshness == Loads.Freshness.Current) return@LaunchedEffect
        try {
            // Already showing a copy known to be stale (a prefetch found it): go straight for a fresh one.
            var stale = state is Load.Ok && freshness == Loads.Freshness.Stale
            if (!stale) {
                val first = Loads.quick(key) { block() }
                @Suppress("UNCHECKED_CAST")
                state = Load.Ok(first.value as T)
                stale = first.stale
            }
            if (stale) {
                val newer = Loads.fresh(key) { block() } ?: return@LaunchedEffect
                @Suppress("UNCHECKED_CAST")
                state = Load.Ok(newer as T)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state !is Load.Ok) state = Load.Err(e.message ?: "Couldn't reach archive.org")
        }
    }
    return state
}
