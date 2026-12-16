package home.tv.panel.data

import java.io.File
import java.io.IOException

fun fixtureBytes(name: String): ByteArray =
    requireNotNull(object {}.javaClass.classLoader?.getResource(name)) { "missing test fixture $name" }.readBytes()

fun fixture(name: String): String = fixtureBytes(name).decodeToString()

/** The app's own asset, as the APK ships it: unit tests run in the module folder. */
fun asset(path: String): String = File("src/main/assets/$path").readText()

/** The app's own resource file, such as "layout/panel_news.xml". */
fun res(path: String): String = File("src/main/res/$path").readText()

/** Answers by URL prefix, longest first; anything else is offline. Records every request. */
class FakeHttp(private val answers: Map<String, ByteArray>) : Http {
    val requested = mutableListOf<String>()
    var failing: (String) -> FetchException? = { null }

    override suspend fun bytes(url: String, limit: Int): ByteArray {
        synchronized(requested) { requested += url }
        failing(url)?.let { throw it }
        val match = answers.entries.sortedByDescending { it.key.length }.firstOrNull { url.startsWith(it.key) }
            ?: throw FetchException.Unreachable(url, IOException("offline in test"))
        if (match.value.size > limit) throw FetchException.TooLarge(url, limit)
        return match.value
    }

    companion object {
        fun texts(answers: Map<String, String>) = FakeHttp(answers.mapValues { it.value.toByteArray() })
    }
}
