package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.lightwallet.client.health.OhttpHealthCenter
import co.electriccoin.lightwallet.client.health.currentOhttpOperation
import co.electriccoin.lightwallet.client.health.runOhttpOperation
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.DESTINATION
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.QUOTE_URL
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.REFUND
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.route
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.swapResponse
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.swapkitAsset
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.swapkitError
import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture.tokens
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteResponseDto
import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * How [SwapkitSwapDataSource] reads the OHTTP gateway's own answers to a quote, which carry no SwapKit error body:
 * its `429` is rate-limited, a key or allowlist refusal is rethrown as it is, and the quote is attributed to an OHTTP
 * health operation that fails only when no provider's quote can be offered.
 */
class SwapkitSwapDataSourceGatewayErrorTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val dataSource =
        SwapkitTestFixture.dataSource(swapkitApiProvider, SwapkitTestFixture.walletSynchronizer())

    private val zec = swapkitAsset(tokenTicker = "zec", assetId = "ZEC.ZEC")
    private val btc = swapkitAsset(tokenTicker = "btc", assetId = "BTC.BTC")

    /** The gateway's abuse fuse answers `429` without a SwapKit body: rate-limited, like `rateLimitExceeded`. */
    @Test
    fun theGatewaysOwn429IsRateLimited() =
        runBlocking<Unit> {
            coEvery { swapkitApiProvider.requestQuote(any()) } throws gatewayError(429)

            assertFailsWith<SwapRateLimitedException> { requestQuote() }
        }

    /** A `/v3/swap` answered by the gateway's `429` is rate-limited too, for the provider it was asked for. */
    @Test
    fun theGateways429OnSwapIsRateLimited() =
        runBlocking<Unit> {
            givenQuote()
            coEvery { swapkitApiProvider.buildSwap(any()) } throws gatewayError(429)

            assertFailsWith<SwapRateLimitedException> { requestQuote() }
        }

    /**
     * A `401`, a `403` or `apiKeyInvalid` is a gateway or key problem: it is rethrown as it is, so the quote screen
     * shows its generic copy, never mapped to an error the user could act on.
     */
    @Test
    fun aGatewayRejectionIsRethrownAsItIs() =
        runBlocking<Unit> {
            listOf(gatewayError(401), gatewayError(403), swapkitError("apiKeyInvalid", status = 401)).forEach { error ->
                coEvery { swapkitApiProvider.requestQuote(any()) } throws error
                val thrown = assertFailsWith<OhttpSwapkitErrorException> { requestQuote() }
                assertEquals(error, thrown)
            }
        }

    /** An error answer whose body did not parse is rethrown as it is: SwapKit is unavailable for this request. */
    @Test
    fun anErrorWithoutASwapkitBodyIsRethrownAsItIs() =
        runBlocking<Unit> {
            val error = gatewayError(502)
            coEvery { swapkitApiProvider.requestQuote(any()) } throws error

            assertEquals(error, assertFailsWith<OhttpSwapkitErrorException> { requestQuote() })
        }

    /**
     * A `200` whose body does not decode, as an HTML page, is rethrown as it is, never mapped to an error the user
     * could act on, so the quote screen shows its generic copy; on `/v3/swap` it fails Maya's quote alone.
     */
    @Test
    fun aSuccessAnswerThatDoesNotDecodeIsRethrownAsItIs() =
        runBlocking<Unit> {
            val undecodable = SerializationException("<html> is not JSON")
            coEvery { swapkitApiProvider.requestQuote(any()) } throws undecodable
            assertEquals(undecodable.message, assertFailsWith<SerializationException> { requestQuote() }.message)

            givenQuote()
            coEvery { swapkitApiProvider.buildSwap(any()) } throws undecodable
            assertEquals(undecodable.message, assertFailsWith<SerializationException> { requestQuote() }.message)
        }

    /** A cancelled quote is cancelled, whether `/v3/quote` or `/v3/swap` was running: never a provider's failure. */
    @Test
    fun aCancellationPropagatesInsteadOfFailingTheProvider() =
        runBlocking<Unit> {
            coEvery { swapkitApiProvider.requestQuote(any()) } throws CancellationException("left the form")
            assertFailsWith<CancellationException> { requestQuote() }

            givenQuote()
            coEvery { swapkitApiProvider.buildSwap(any()) } throws CancellationException("left the form")
            assertFailsWith<CancellationException> { requestQuote() }
        }

    /** A quote is an explicit user request, so its SwapKit calls run inside an OHTTP health operation. */
    @Test
    fun theQuoteRequestIsAttributedToAnOhttpHealthOperation() =
        runBlocking<Unit> {
            var quoteOperationId: String? = null
            var swapOperationId: String? = null
            givenQuote()
            coEvery { swapkitApiProvider.requestQuote(any()) } coAnswers {
                quoteOperationId = currentOhttpOperation()?.id
                SwapkitQuoteResponseDto(routes = listOf(route()))
            }
            coEvery { swapkitApiProvider.buildSwap(any()) } coAnswers {
                swapOperationId = currentOhttpOperation()?.id
                swapResponse()
            }

            requestQuote()

            assertNotNull(quoteOperationId)
            assertEquals(quoteOperationId, swapOperationId)
        }

    /**
     * The quote's health operation fails when no provider's quote can be offered, also when `/v3/quote` answered and
     * only `/v3/swap` failed, and succeeds when one provider's quote can be.
     */
    @Test
    fun theQuoteHealthOperationFailsOnlyWhenNoProviderGotAQuote() =
        runBlocking<Unit> {
            givenQuote()
            assertEquals(false, quoteOperationFailure { requestQuote() })

            coEvery { swapkitApiProvider.buildSwap(any()) } throws gatewayError(504)
            assertEquals(true, quoteOperationFailure { assertFailsWith<OhttpSwapkitErrorException> { requestQuote() } })
        }

    /**
     * Whether the health operation [request] ran judged its result as failed, by the `isFailure` it passed; null when
     * no operation returned a result. The operation's block runs without the health context here.
     */
    private suspend fun quoteOperationFailure(request: suspend () -> Unit): Boolean? {
        var failed: Boolean? = null
        mockkStatic(HEALTH_CONTEXT_FILE)
        try {
            coEvery {
                any<OhttpHealthCenter>().runOhttpOperation<Map<SwapProvider, Result<SwapQuote>>>(any(), any())
            } coAnswers {
                val isFailure = arg<(Map<SwapProvider, Result<SwapQuote>>) -> Boolean>(1)
                val result = arg<suspend () -> Map<SwapProvider, Result<SwapQuote>>>(2).invoke()
                failed = isFailure(result)
                result
            }
            request()
        } finally {
            unmockkStatic(HEALTH_CONTEXT_FILE)
        }
        return failed
    }

    private suspend fun requestQuote() =
        dataSource
            .requestQuotes(
                amount = BigDecimal("0.1"),
                refundAddress = REFUND,
                destinationAddress = DESTINATION,
                pairs = mapOf(SwapProvider.MAYA to SwapkitQuotePair(originAsset = zec, destinationAsset = btc)),
                slippage = BigDecimal("2"),
            ).getValue(SwapProvider.MAYA)
            .getOrThrow()

    private fun givenQuote() {
        coEvery { swapkitApiProvider.requestQuote(any()) } returns SwapkitQuoteResponseDto(routes = listOf(route()))
        coEvery { swapkitApiProvider.buildSwap(any()) } returns swapResponse()
        coEvery { swapkitApiProvider.getSupportedTokens("MAYACHAIN") } returns tokens()
    }

    private fun gatewayError(status: Int): OhttpSwapkitErrorException =
        OhttpSwapkitErrorException(status = status, error = null, url = QUOTE_URL)
}

private const val HEALTH_CONTEXT_FILE = "co.electriccoin.lightwallet.client.health.OhttpHealthContextKt"
