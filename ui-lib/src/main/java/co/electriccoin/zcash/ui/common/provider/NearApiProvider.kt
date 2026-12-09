package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.ui.common.model.near.ErrorDto
import co.electriccoin.zcash.ui.common.model.near.NearTokenDto
import co.electriccoin.zcash.ui.common.model.near.QuoteRequest
import co.electriccoin.zcash.ui.common.model.near.QuoteResponseDto
import co.electriccoin.zcash.ui.common.model.near.SubmitDepositTransactionRequest
import co.electriccoin.zcash.ui.common.model.near.SwapStatusResponseDto
import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

typealias GetNearSupportedTokensResponse = List<NearTokenDto>

interface NearApiProvider {
    @Throws(ResponseException::class, ResponseWithNearErrorException::class)
    suspend fun getSupportedTokens(): GetNearSupportedTokensResponse

    @Throws(ResponseException::class, ResponseWithNearErrorException::class)
    suspend fun requestQuote(request: QuoteRequest): QuoteResponseDto

    @Throws(ResponseException::class, ResponseWithNearErrorException::class)
    suspend fun submitDepositTransaction(request: SubmitDepositTransactionRequest)

    @Throws(ResponseException::class, ResponseWithNearErrorException::class)
    suspend fun checkSwapStatus(depositAddress: String): SwapStatusResponseDto
}

class ResponseWithNearErrorException(
    val error: ErrorDto,
    override val cause: ResponseException
) : ResponseException(
        response = cause.response,
        cachedResponseText = "Code: ${cause.response.status}, message: ${error.message}"
    )

/** The NEAR quote error message the quote screen replaces with its own generic copy. */
const val NEAR_GENERIC_QUOTE_ERROR = "failed to get quote"

/**
 * Thrown when the OHTTP path receives a non-2xx response with a parsable NEAR error body.
 * Callers can catch this to inspect [error.message] for specific NEAR error conditions
 * (e.g. "Amount is too low for bridge"). Analogous to [ResponseWithNearErrorException] but
 * does not depend on Ktor HttpResponse types (OHTTP responses are just status + bytes).
 */
class OhttpNearErrorException(
    val error: ErrorDto,
    val status: Int,
    val url: String
) : RuntimeException("HTTP $status from $url: ${error.message}")

class KtorNearApiProvider(
    private val httpClientProvider: HttpClientProvider
) : NearApiProvider {
    // Privacy: always via the OHTTP gateway (over Tor when Tor is on); the gateway injects the API
    // secret, the app never sends it (stripped with a warning in OhttpHttpClient.execute).

    override suspend fun getSupportedTokens(): GetNearSupportedTokensResponse =
        execute(
            ohttpUrl = "https://near.zodl.com/v0/tokens",
            ohttpMethod = "GET"
        )

    override suspend fun requestQuote(request: QuoteRequest): QuoteResponseDto =
        execute(
            ohttpUrl = "https://near.zodl.com/v0/quote",
            ohttpMethod = "POST",
            ohttpBodyJson = Json.encodeToString(QuoteRequest.serializer(), request)
        )

    override suspend fun submitDepositTransaction(request: SubmitDepositTransactionRequest) {
        execute<Unit>(
            ohttpUrl = "https://near.zodl.com/v0/deposit/submit",
            ohttpMethod = "POST",
            ohttpBodyJson = Json.encodeToString(SubmitDepositTransactionRequest.serializer(), request)
        )
    }

    override suspend fun checkSwapStatus(depositAddress: String): SwapStatusResponseDto =
        execute(
            ohttpUrl = "https://near.zodl.com/v0/status?depositAddress=${depositAddress.urlEncoded()}",
            ohttpMethod = "GET"
        )

    /**
     * Executes a NEAR API request through OHTTP. The gateway injects the Authorization token
     * server-side; the app no longer sends it (it's stripped if present). With Tor ON, the relay
     * leg goes over Tor; with Tor OFF, the relay sees the app's clearnet IP.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend inline fun <reified T> execute(
        ohttpUrl: String,
        ohttpMethod: String = "GET",
        ohttpBodyJson: String? = null
    ): T =
        withContext(Dispatchers.IO) {
            // Query parameters (the deposit address) are kept out of logs and error messages.
            val loggableUrl = ohttpUrl.substringBefore('?')
            // Each call on a Tor circuit of its own: the requests carry wallet addresses.
            val response = httpClientProvider.executeIsolatedOhttp(ohttpUrl, ohttpMethod, ohttpBodyJson)
            if (response.status !in HTTP_SUCCESS) {
                val bodyString = response.body.decodeToString()
                val nearError =
                    try {
                        OHTTP_JSON.decodeFromString<ErrorDto>(bodyString)
                    } catch (ignore: Exception) {
                        null
                    }
                if (nearError != null) {
                    throw OhttpNearErrorException(
                        error = nearError,
                        status = response.status,
                        url = ohttpUrl
                    )
                } else {
                    error("OHTTP $ohttpMethod $loggableUrl returned HTTP ${response.status}: $bodyString")
                }
            }
            if (T::class == Unit::class) {
                @Suppress("UNCHECKED_CAST")
                return@withContext Unit as T
            }
            response.decodeOhttpBody(ohttpMethod, loggableUrl)
        }
}
