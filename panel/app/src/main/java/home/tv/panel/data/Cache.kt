package home.tv.panel.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** A body as last fetched: [fresh] is false when the source failed and this is the older copy. */
class Fetched(val bytes: ByteArray, val fetched: Instant, val fresh: Boolean) {
    fun text(): String = bytes.decodeToString()
}

/**
 * Each URL's last good answer on disk. A source is fetched again only once its copy is older than the source's
 * own pace, and a failed fetch falls back to the old copy, so one site's outage leaves its part of the panel a
 * little stale instead of empty. Files nobody asked for in [keep] are dropped by [prune].
 */
class Cache(private val dir: File, private val http: Http, private val clock: Clock, private val keep: Duration = KEEP) {
    suspend fun get(url: String, maxAge: Duration, limit: Int = Http.MAX_BYTES): Fetched {
        val file = File(dir, key(url))
        val now = clock.instant()
        val stored = file.takeIf { it.isFile }?.let { Instant.ofEpochMilli(it.lastModified()) }
        if (stored != null && Duration.between(stored, now) < maxAge) return Fetched(file.readBytes(), stored, true)
        return try {
            val bytes = http.bytes(url, limit)
            write(file, bytes, now)
            Fetched(bytes, now, true)
        } catch (failure: FetchException) {
            if (stored == null) throw failure
            Fetched(file.readBytes(), stored, false)
        }
    }

    fun prune() {
        val oldest = clock.instant().minus(keep).toEpochMilli()
        dir.listFiles()?.filter { it.lastModified() < oldest }?.forEach { it.delete() }
    }

    private fun write(file: File, bytes: ByteArray, time: Instant) {
        dir.mkdirs()
        val temporary = File(dir, "${file.name}.tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) throw IOException("could not replace ${file.name} in $dir")
        file.setLastModified(time.toEpochMilli())
    }

    private fun key(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        val KEEP: Duration = Duration.ofDays(2)
    }
}
