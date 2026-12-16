package io.github.efrul.ozersheli.updates

import java.io.Closeable
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** One GET request. [headers] are all the updater sends (docs/platform/updates.md §4). */
data class HttpRequest(val url: String, val headers: Map<String, String>)

/** A response. [body] is null when there is none (304, errors); closing the response releases the connection. */
class HttpResponse(val code: Int, headers: Map<String, String>, val body: InputStream?) : Closeable {
    private val headers = headers.mapKeys { it.key.lowercase() }

    fun header(name: String): String? = headers[name.lowercase()]

    override fun close() {
        body?.close()
    }
}

/**
 * The app's only network access (AGENTS.md rule 7, ADR-0007): the update checker's GET requests. Blocking: call it
 * on [kotlinx.coroutines.Dispatchers.IO]. Tests replace it with a fake.
 */
fun interface HttpClient {
    @Throws(IOException::class)
    fun get(request: HttpRequest): HttpResponse
}

/** What every update request carries: `User-Agent: OzerSheli/<version>`, and `If-None-Match` when there is an ETag. */
object UpdateRequests {
    fun userAgent(versionName: String): String = "OzerSheli/${versionName.ifBlank { "0" }}"

    fun headers(userAgent: String, etag: String? = null): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        if (!etag.isNullOrEmpty()) put("If-None-Match", etag)
    }
}

/**
 * [HttpClient] over `HttpURLConnection`, so the app needs no HTTP library. No cookies, no cache, and only the headers
 * of the request (the platform adds `Host`, `Connection` and `Accept-Encoding`). Redirects are followed within
 * HTTPS, as GitHub's release downloads need; `HttpURLConnection` never follows a redirect from HTTPS to HTTP.
 */
class UrlConnectionHttpClient(
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000,
) : HttpClient {
    override fun get(request: HttpRequest): HttpResponse {
        // Defense in depth: the checker only builds allowed URLs (https, never api.github.com).
        if (!UpdateSources.isAllowed(request.url)) throw IOException("not an allowed update URL: ${request.url}")
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            val code = connection.responseCode
            val headers = connection.headerFields.orEmpty().entries
                .mapNotNull { (name, values) -> name?.let { it to values.lastOrNull().orEmpty() } }
                .toMap()
            val body = if (code in 200..299) connection.inputStream else null
            if (body == null) connection.disconnect()
            return HttpResponse(code, headers, body?.let { DisconnectOnClose(it, connection) })
        } catch (e: IOException) {
            connection.disconnect()
            throw e
        }
    }

    private class DisconnectOnClose(stream: InputStream, private val connection: HttpURLConnection) :
        FilterInputStream(stream) {
        override fun close() {
            try {
                super.close()
            } finally {
                connection.disconnect()
            }
        }
    }
}
