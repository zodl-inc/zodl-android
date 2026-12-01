package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.lightwallet.client.OhttpHttpClient
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitErrorDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitPriceDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitPriceRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitPriceTokenRefDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokensResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

interface SwapkitApiProvider {
    @Throws(OhttpSwapkitErrorException::class)
    suspend fun getSupportedTokens(providerNamespace: String): SwapkitTokensResponseDto

    @Throws(OhttpSwapkitErrorException::class)
    suspend fun getPrices(identifiers: List<String>): List<SwapkitPriceDto>

    @Throws(OhttpSwapkitErrorException::class)
    suspend fun requestQuote(request: SwapkitQuoteRequestDto): SwapkitQuoteResponseDto

    @Throws(OhttpSwapkitErrorException::class)
    suspend fun buildSwap(request: SwapkitSwapRequestDto): SwapkitSwapResponseDto

    @Throws(OhttpSwapkitErrorException::class)
    suspend fun track(request: SwapkitTrackRequestDto): SwapkitTrackResponseDto
}

/**
 * A non-2xx answer to a SwapKit call through the OHTTP gateway: its [status], the SwapKit [error] body when it
 * parsed and named an error or a message, else null (the gateway's own answers, such as its rate-limit `429` or its
 * allowlist `403`, carry no SwapKit body), and the [url] without its query. Analogous to [OhttpNearErrorException].
 */
class OhttpSwapkitErrorException(
    val status: Int,
    val error: SwapkitErrorDto?,
    val url: String
) : RuntimeException("HTTP $status from $url: ${error?.error ?: error?.message ?: "no SwapKit error body"}")

/**
 * The SwapKit API, always through the OHTTP gateway alias `swapkit.zodl.com` (over Tor when Tor is on), on an
 * isolated OHTTP client per call as NEAR does. The gateway injects the API key: the app holds none and sends none.
 * The gateway forwards exactly the five calls made here and rejects anything else, extra query strings included.
 */
class KtorSwapkitApiProvider(
    private val httpClientProvider: HttpClientProvider
) : SwapkitApiProvider {
    override suspend fun getSupportedTokens(providerNamespace: String): SwapkitTokensResponseDto =
        execute(url = "$BASE_URL/tokens?provider=${providerNamespace.urlEncoded()}", method = METHOD_GET)

    override suspend fun getPrices(identifiers: List<String>): List<SwapkitPriceDto> =
        execute(
            url = "$BASE_URL/price",
            method = METHOD_POST,
            bodyJson =
                OHTTP_JSON.encodeToString(
                    SwapkitPriceRequestDto.serializer(),
                    SwapkitPriceRequestDto(
                        tokens = identifiers.map { SwapkitPriceTokenRefDto(identifier = it) },
                        metadata = false
                    )
                )
        )

    override suspend fun requestQuote(request: SwapkitQuoteRequestDto): SwapkitQuoteResponseDto =
        execute(
            url = "$BASE_URL/v3/quote",
            method = METHOD_POST,
            bodyJson = OHTTP_JSON.encodeToString(SwapkitQuoteRequestDto.serializer(), request)
        )

    override suspend fun buildSwap(request: SwapkitSwapRequestDto): SwapkitSwapResponseDto =
        execute(
            url = "$BASE_URL/v3/swap",
            method = METHOD_POST,
            bodyJson = OHTTP_JSON.encodeToString(SwapkitSwapRequestDto.serializer(), request)
        )

    override suspend fun track(request: SwapkitTrackRequestDto): SwapkitTrackResponseDto =
        execute(
            url = "$BASE_URL/track",
            method = METHOD_POST,
            bodyJson = OHTTP_JSON.encodeToString(SwapkitTrackRequestDto.serializer(), request)
        )

    /**
     * Sends one SwapKit call through OHTTP, a POST with [bodyJson] as `application/json`. A URL the OHTTP client
     * cannot route fails before anything is sent. A non-2xx answer throws [OhttpSwapkitErrorException], its body
     * decoded leniently; a 2xx body that does not decode throws the decoding failure. The query is kept out of logs
     * and errors.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend inline fun <reified T> execute(
        url: String,
        method: String,
        bodyJson: String? = null
    ): T =
        withContext(Dispatchers.IO) {
            val loggableUrl = url.substringBefore('?')
            val response =
                httpClientProvider.withIsolatedOhttp { ohttpClient ->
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
            if (response.status !in HTTP_SUCCESS) {
                throw OhttpSwapkitErrorException(
                    status = response.status,
                    error = decodeSwapkitError(response.body),
                    url = loggableUrl
                )
            }
            try {
                OHTTP_JSON.decodeFromString<T>(response.body.decodeToString())
            } catch (e: IllegalArgumentException) {
                Twig.warn(e) { "OHTTP $method $loggableUrl decode failed" }
                throw e
            }
        }
}

/** The SwapKit error of an error [body], or null when it is empty, does not parse, or names neither field. */
private fun decodeSwapkitError(body: ByteArray): SwapkitErrorDto? =
    try {
        OHTTP_JSON
            .decodeFromString<SwapkitErrorDto>(body.decodeToString())
            .takeIf { it.error != null || it.message != null }
    } catch (_: IllegalArgumentException) {
        null
    }

private fun String.urlEncoded(): String = URLEncoder.encode(this, Charsets.UTF_8.name())

/** The OHTTP gateway alias of the SwapKit API; the gateway forwards it to `api.swapkit.dev` with the key. */
private const val BASE_URL = "https://swapkit.zodl.com"

private const val METHOD_GET = "GET"

private const val METHOD_POST = "POST"

private val JSON_CONTENT_HEADERS = listOf("Content-Type" to "application/json")
