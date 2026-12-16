package net.thirteenpoints.tapertv.data

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * archive.org answers kept on the TV: the most recent few in memory, the rest as files in the app's
 * cache folder, which Android may empty when storage runs low (nothing in it is precious). A file's
 * modified time is when archive.org sent it, which is how [Archive] tells fresh from stale.
 */
internal object Cache {
    class Hit(val body: String, val at: Long)

    // About 4-8 MB of text in memory; the cache folder holds up to 24 MB before the oldest go.
    private const val MEMORY_CHARS = 4_000_000L
    private const val DISK_BYTES = 24L * 1024 * 1024

    private val memory = LinkedHashMap<String, Hit>(16, 0.75f, true)
    private var memoryChars = 0L

    @Volatile
    private var dir: File? = null
    private val diskLock = Any()
    private var diskBytes = -1L

    fun init(context: Context) {
        if (dir == null) dir = File(context.applicationContext.cacheDir, "archive").apply { mkdirs() }
    }

    fun memory(url: String): Hit? = synchronized(memory) { memory[url] }

    /** Blocking: call from Dispatchers.IO. */
    fun disk(url: String): Hit? {
        val folder = dir ?: return null
        val file = File(folder, sha1(url))
        if (!file.isFile) return null
        val hit = try {
            Hit(file.readText(), file.lastModified())
        } catch (e: Exception) {
            return null
        }
        keepInMemory(url, hit)
        return hit
    }

    /** Blocking: call from Dispatchers.IO. */
    fun put(url: String, body: String, at: Long) {
        keepInMemory(url, Hit(body, at))
        val folder = dir ?: return
        val target = File(folder, sha1(url))
        try {
            // Write a temporary file, then swap it in, so a reader never sees half an answer.
            val tmp = File.createTempFile(target.name, ".tmp", folder)
            tmp.writeText(body)
            if (tmp.renameTo(target)) {
                target.setLastModified(at)
                trimDisk(folder, target.length())
            } else {
                tmp.delete()
            }
        } catch (e: Exception) {
            // A full or missing cache folder only means this answer isn't kept on disk.
        }
    }

    private fun keepInMemory(url: String, hit: Hit) {
        synchronized(memory) {
            memory.remove(url)?.let { memoryChars -= it.body.length }
            memory[url] = hit
            memoryChars += hit.body.length
            val iter = memory.entries.iterator()
            while (memoryChars > MEMORY_CHARS && iter.hasNext()) {
                val e = iter.next()
                if (e.key == url) continue
                memoryChars -= e.value.body.length
                iter.remove()
            }
        }
    }

    /** Past the budget, the oldest answers go until the folder is back to three quarters of it. */
    private fun trimDisk(folder: File, added: Long) {
        synchronized(diskLock) {
            diskBytes = if (diskBytes < 0) folder.listFiles()?.sumOf { it.length() } ?: 0L else diskBytes + added
            if (diskBytes <= DISK_BYTES) return
            val files = folder.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= DISK_BYTES * 3 / 4) break
                val size = f.length()
                if (f.delete()) total -= size
            }
            diskBytes = total
        }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
