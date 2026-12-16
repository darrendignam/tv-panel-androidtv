package home.tv.panel.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

sealed class FetchException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class HttpStatus(val url: String, val code: Int) : FetchException("HTTP $code from $url")
    class Unreachable(val url: String, cause: IOException) : FetchException("Cannot reach $url: ${cause.message}", cause)
    class BadResponse(val url: String, cause: Exception) : FetchException("Unexpected answer from $url: ${cause.message}", cause)
    class TooLarge(val url: String, val limit: Int) : FetchException("More than $limit bytes from $url")
}

/** A 200 answer's [bytes] and the [location] they came from after any redirects. */
class Body(val bytes: ByteArray, val location: String)

interface Http {
    /** The body of a 200 answer, at most [limit] bytes; anything else is a [FetchException]. */
    suspend fun bytes(url: String, limit: Int = MAX_BYTES): ByteArray

    /** As [bytes], with where the redirects ended; clients that cannot tell report [url]. */
    suspend fun fetch(url: String, limit: Int = MAX_BYTES): Body = Body(bytes(url, limit), url)

    suspend fun text(url: String): String = bytes(url, MAX_TEXT_BYTES).decodeToString()

    companion object {
        const val MAX_BYTES = 24 shl 20
        const val MAX_TEXT_BYTES = 8 shl 20
        /** Generic on purpose: no contact details leave the TV. */
        const val USER_AGENT = "tv-home-panel/0.1 (Android TV)"
    }
}

/** Parses [url]'s text with [parse], turning a parse failure into [FetchException.BadResponse]. */
suspend fun <T> Http.parsed(url: String, parse: (String) -> T): T {
    val body = text(url)
    return try {
        parse(body)
    } catch (failure: Exception) {
        throw FetchException.BadResponse(url, failure)
    }
}

/** Plain HttpURLConnection: 15 s timeouts and two retries for network failures and 5xx. */
class UrlConnectionHttp(
    private val timeoutMs: Int = 15_000,
    private val retries: Int = 2,
    private val retryDelayMs: Long = 1_000,
) : Http {
    override suspend fun bytes(url: String, limit: Int): ByteArray = fetch(url, limit).bytes

    override suspend fun fetch(url: String, limit: Int): Body = withContext(Dispatchers.IO) {
        var attempt = 0
        var body: Body? = null
        while (body == null) {
            try {
                body = fetchOnce(url, limit)
            } catch (failure: FetchException) {
                if (!isTransient(failure) || attempt >= retries) throw failure
                attempt++
                delay(retryDelayMs * attempt)
            }
        }
        body
    }

    private fun isTransient(failure: FetchException): Boolean =
        failure is FetchException.Unreachable || (failure is FetchException.HttpStatus && failure.code >= 500)

    private fun fetchOnce(url: String, limit: Int): Body {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (failure: IOException) {
            throw FetchException.Unreachable(url, failure)
        }
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.setRequestProperty("User-Agent", Http.USER_AGENT)
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw FetchException.HttpStatus(url, code)
            if (connection.contentLengthLong > limit) throw FetchException.TooLarge(url, limit)
            return Body(connection.inputStream.use { readCapped(it, url, limit) }, connection.url.toString())
        } catch (failure: FetchException) {
            throw failure
        } catch (failure: IOException) {
            throw FetchException.Unreachable(url, failure)
        } finally {
            connection.disconnect()
        }
    }

    private fun readCapped(input: InputStream, url: String, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            if (output.size() + count > limit) throw FetchException.TooLarge(url, limit)
            output.write(buffer, 0, count)
        }
    }
}
