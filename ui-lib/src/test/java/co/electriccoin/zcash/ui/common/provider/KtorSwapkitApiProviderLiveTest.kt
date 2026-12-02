package co.electriccoin.zcash.ui.common.provider

import cash.z.ecc.android.sdk.model.Memo
import co.electriccoin.zcash.ui.common.datasource.parseSwapkitSwapMemo
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * LIVE integration test against the real SwapKit API for Maya (`MAYACHAIN_STREAMING`) and Flashnet
 * (`FLASHNET`), through the OHTTP gateway alias `swapkit.zodl.com`, which injects the API key. Skipped unless
 * `ZCASH_RUN_LIVE_SWAP_API_TESTS=true` (see [assumeLiveApiTestsEnabled]); never runs in CI, and needs an OHTTP
 * client the JVM harness cannot build (see [realHttpClientProvider]). Quotes vary with pool depth, so assertions
 * only check the response shape. `/v3/swap` is always called with `disableBuildTx`, so nothing is ever signed or
 * broadcast (see `docs/SwapKit API (Maya DEX).md`).
 */
class KtorSwapkitApiProviderLiveTest {
    private val provider = KtorSwapkitApiProvider(realHttpClientProvider())

    @Test
    fun getSupportedTokensReturnsZec() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val response = provider.getSupportedTokens("MAYACHAIN")

            assertTrue(response.tokens.isNotEmpty(), "token list must not be empty")
            assertTrue(response.tokens.any { it.identifier == "ZEC.ZEC" }, "ZEC.ZEC must be supported")
        }

    @Test
    fun getPricesReturnsPositiveZecPrice() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val prices = provider.getPrices(listOf("ZEC.ZEC", "BTC.BTC"))

            val zec = prices.first { it.identifier == "ZEC.ZEC" }
            assertTrue((zec.priceUsd ?: BigDecimal.ZERO).signum() > 0, "ZEC price must be positive")
        }

    @Test
    fun requestQuoteZecToBtcReturnsMayaRoute() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val response = provider.requestQuote(zecToBtcQuoteRequest())

            assertTrue(response.routes.isNotEmpty(), "expected a Maya route; root error=${response.error}")
            assertTrue(
                response.routes
                    .first()
                    .expectedBuyAmount
                    ?.signum() == 1,
                "expectedBuyAmount must be positive"
            )
        }

    /**
     * Quotes first because the route binds the source/destination addresses (`/v3/swap` rejects a route with
     * placeholder addresses as `invalidRoute`), then builds the swap right after with `disableBuildTx`, so no
     * transaction is built and no funds move. A unified source address makes the deposit a shielded send to
     * the provider's unified address carrying the swap memo, whose refund is the source address.
     */
    @Test
    fun buildSwapFromUnifiedAddressReturnsShieldedMemoDeposit() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val routeId =
                provider
                    .requestQuote(
                        SwapkitQuoteRequestDto(
                            sellAsset = "ZEC.ZEC",
                            buyAsset = "BTC.BTC",
                            sellAmount = "0.1",
                            slippage = 2.0,
                            providers = listOf("MAYACHAIN_STREAMING"),
                            sourceAddress = UA_ADDRESS,
                            destinationAddress = BTC_ADDRESS
                        )
                    ).routes
                    .first()
                    .routeId

            val swap =
                provider.buildSwap(
                    SwapkitSwapRequestDto(
                        routeId = routeId,
                        sourceAddress = UA_ADDRESS,
                        destinationAddress = BTC_ADDRESS
                    )
                )

            assertEquals("transferWithMemo", swap.txHint)
            assertTrue(swap.shieldedMemo?.unifiedAddress?.startsWith("u1") == true, "a deposit UA must be returned")
            assertTrue(!swap.swapId.isNullOrBlank(), "a swap id must be returned")
            assertTrue(swap.expiration != null, "an expiration must be returned")
            val memo = assertNotNull(swap.memo, "the swap memo must be returned")
            assertTrue(Memo.isWithinMaxLength(memo), "the memo must fit a shielded output")
            val parsed = assertNotNull(parseSwapkitSwapMemo(memo), "the memo must be a swap instruction: $memo")
            assertEquals(BTC_ADDRESS, parsed.destination)
            assertEquals(UA_ADDRESS, parsed.refund)
        }

    /**
     * The two-output deposit of a small ZEC to USDC swap from a unified source: `/v3/swap` names the transparent
     * vault the value is paid to (`inboundAddress`), the unified address the zero-valued memo note is paid to and
     * the memo, and builds no transaction for a unified source.
     */
    @Test
    fun buildSwapFromUnifiedAddressNamesTheVaultAndTheMemoNoteAddress() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val routeId =
                provider
                    .requestQuote(
                        SwapkitQuoteRequestDto(
                            sellAsset = "ZEC.ZEC",
                            buyAsset = ETH_USDC,
                            sellAmount = "0.002",
                            slippage = 2.0,
                            providers = listOf("MAYACHAIN_STREAMING"),
                            sourceAddress = UA_ADDRESS,
                            destinationAddress = ETH_ADDRESS
                        )
                    ).routes
                    .first()
                    .routeId

            val swap =
                provider.buildSwap(
                    SwapkitSwapRequestDto(
                        routeId = routeId,
                        sourceAddress = UA_ADDRESS,
                        destinationAddress = ETH_ADDRESS
                    )
                )

            val inbound = assertNotNull(swap.inboundAddress, "the vault the value is paid to must be returned")
            assertTrue(inbound.startsWith("t1") || inbound.startsWith("t3"), "the vault must be transparent")
            assertTrue(swap.shieldedMemo?.unifiedAddress?.startsWith("u1") == true, "a memo note UA must be returned")
            assertTrue(Memo.isWithinMaxLength(assertNotNull(swap.memo)), "the memo must fit a shielded output")
            assertTrue((swap.sellAmount ?: BigDecimal.ZERO).signum() > 0, "a sell amount must be returned")
        }

    /** Flashnet lists ZEC under its own `/tokens` namespace. */
    @Test
    fun getFlashnetSupportedTokensReturnsZec() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val response = provider.getSupportedTokens("FLASHNET")

            assertTrue(response.tokens.isNotEmpty(), "token list must not be empty")
            assertTrue(response.tokens.any { it.identifier == "ZEC.ZEC" }, "ZEC.ZEC must be supported")
        }

    /**
     * One `/v3/quote` naming Maya's and Flashnet's quote providers answers with routes that each name exactly one
     * of them. Flashnet may answer with no route at all, so only Maya's route is required.
     */
    @Test
    fun requestQuoteWithMayaAndFlashnetReturnsARoutePerProvider() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val providers = listOf("MAYACHAIN_STREAMING", "FLASHNET")
            val response = provider.requestQuote(zecToBtcQuoteRequest().copy(providers = providers))

            assertTrue(
                response.routes.any { it.providers == listOf("MAYACHAIN_STREAMING") },
                "expected a Maya route; root error=${response.error}"
            )
            assertTrue(
                response.routes.all { route ->
                    route.providers.count { it in providers } == 1
                },
                "every route must name exactly one of the requested providers"
            )
        }

    /** `/track` is keyed by the deposit transaction hash; an unknown hash is reported as such. */
    @Test
    fun trackAnUnknownDepositHashIsRejected() =
        runBlocking {
            assumeLiveApiTestsEnabled()

            val error =
                assertFailsWith<OhttpSwapkitErrorException> {
                    provider.track(SwapkitTrackRequestDto(hash = "0".repeat(64), chainId = "zcash"))
                }
            assertEquals("txNotFound", error.error?.error)
        }

    /**
     * `/track` resolves a mined Maya deposit by the id in display byte order, the form the SDK's `txIdString()`
     * produces and the app sends: the id is what `txIdString()` gives for a real mined Maya deposit, read from the
     * `ZCASH_LIVE_MAYA_DEPOSIT_TX_ID` env var so no real deposit is committed, and the test is skipped without it. A
     * `txNotFound` answer here means the app sends the id in a form SwapKit does not index.
     */
    @Test
    fun trackAMinedMayaDepositByItsDisplayOrderId() =
        runBlocking<Unit> {
            assumeLiveApiTestsEnabled()
            val depositTxId = System.getenv("ZCASH_LIVE_MAYA_DEPOSIT_TX_ID").orEmpty()
            assumeTrue(depositTxId.isNotBlank())

            try {
                provider.track(SwapkitTrackRequestDto(hash = depositTxId, chainId = "zcash"))
            } catch (e: OhttpSwapkitErrorException) {
                throw AssertionError("the mined deposit must be indexed, got ${e.error?.error}", e)
            }
        }

    private fun zecToBtcQuoteRequest() =
        SwapkitQuoteRequestDto(
            sellAsset = "ZEC.ZEC",
            buyAsset = "BTC.BTC",
            sellAmount = "0.1",
            slippage = 2.0,
            providers = listOf("MAYACHAIN_STREAMING")
        )
}

private const val ETH_USDC = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48"
