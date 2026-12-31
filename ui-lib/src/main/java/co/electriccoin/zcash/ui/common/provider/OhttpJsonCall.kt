package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.OhttpHttpClient
import co.electriccoin.zcash.spackle.Twig
import io.ktor.serialization.kotlinx.json.DefaultJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.URLEncoder

private const val HTTP_SUCCESS_MIN = 200
private const val HTTP_SUCCESS_MAX = 299

/** HTTP status range the OHTTP proxy path treats as success. */
internal val HTTP_SUCCESS = HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX

/**
 * Same lenient defaults as Ktor's `ContentNegotiation { json() }`. The NEAR DTOs decode numbers
 * through [co.electriccoin.zcash.ui.common.serialization.BigDecimalSerializer] (`decodeString()`),
 * which only works with `isLenient = true`; a strict `Json {}` fails on `"price":2.37`. SwapKit also encodes its
 * request bodies with it, as Ktor's `json()` did.
 */
internal val OHTTP_JSON = Json(from = DefaultJson) { ignoreUnknownKeys = true }

private val JSON_CONTENT_HEADERS = listOf("Content-Type" to "application/json")

internal fun String.urlEncoded(): String = URLEncoder.encode(this, Charsets.UTF_8.name())

/**
 * Sends one third-party API call through the OHTTP gateway on an isolated OHTTP client (a Tor circuit of its own
 * when Tor is on), as a POST of [bodyJson] as `application/json` when it is given, else without headers or body.
 * A URL the client cannot route fails before anything is sent. The query of [url] is kept out of logs and errors.
 */
@Suppress("TooGenericExceptionCaught")
internal suspend fun HttpClientProvider.executeIsolatedOhttp(
    url: String,
    method: String,
    bodyJson: String? = null
): OhttpHttpClient.Response =
    withContext(Dispatchers.IO) {
        val loggableUrl = url.substringBefore('?')
        val response =
            withIsolatedOhttp { ohttpClient ->
                if (!ohttpClient.canHandle(url)) {
                    error("No OHTTP proxy mapping for $loggableUrl")
                }
                try {
                    ohttpClient.execute(
                        OhttpHttpClient.Request(
                            url = url,
                            method = method,
                            headers = if (bodyJson != null) JSON_CONTENT_HEADERS else emptyList(),
                            body = bodyJson?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Twig.warn(e) { "OHTTP $method $loggableUrl failed" }
                    throw e
                }
            }
        Twig.debug { "OHTTP $method $loggableUrl -> HTTP ${response.status} (${response.body.size} bytes)" }
        response
    }

/** The body of this response decoded leniently as [T]; a body that does not decode is logged and rethrown. */
internal inline fun <reified T> OhttpHttpClient.Response.decodeOhttpBody(method: String, loggableUrl: String): T =
    try {
        OHTTP_JSON.decodeFromString<T>(body.decodeToString())
    } catch (e: IllegalArgumentException) {
        Twig.warn(e) { "OHTTP $method $loggableUrl decode failed" }
        throw e
    }
