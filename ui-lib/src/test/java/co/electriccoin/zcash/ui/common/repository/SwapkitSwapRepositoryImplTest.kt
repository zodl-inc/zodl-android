package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.GiftCardAddressNotAllowedException
import co.electriccoin.zcash.ui.common.datasource.SwapPairUnsupportedException
import co.electriccoin.zcash.ui.common.datasource.SwapRouteNotFoundException
import co.electriccoin.zcash.ui.common.datasource.SwapkitQuotePair
import co.electriccoin.zcash.ui.common.datasource.SwapkitSwapDataSource
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * [SwapkitSwapRepositoryImpl] quotes every SwapKit-routed provider with one request and holds one result per
 * provider that answered. [SwapProvider.NEAR] stands in here for a second routed provider, so the results of two
 * providers can be told apart; the repository's scope is an eager test dispatcher.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapkitSwapRepositoryImplTest {
    private val testScope = CoroutineScope(UnconfinedTestDispatcher())

    private val mayaZec = swapkitAsset(SwapProvider.MAYA, tokenTicker = "zec", chainTicker = "zec", assetId = "ZEC.ZEC")
    private val mayaBtc = swapkitAsset(SwapProvider.MAYA, tokenTicker = "btc", chainTicker = "btc", assetId = "BTC.BTC")
    private val secondZec = swapkitAsset(SECOND, tokenTicker = "zec", chainTicker = "zec", assetId = "ZEC.ZEC")
    private val secondBtc = swapkitAsset(SECOND, tokenTicker = "btc", chainTicker = "btc", assetId = "BTC.BTC")
    private val btc = CompositeSwapAsset(listOf(mayaBtc, secondBtc))

    private val dataSource =
        mockk<SwapkitSwapDataSource> {
            every { providers } returns listOf(SwapProvider.MAYA, SECOND)
            coEvery { getSupportedTokens(SwapProvider.MAYA) } returns listOf(mayaZec, mayaBtc)
            coEvery { getSupportedTokens(SECOND) } returns listOf(secondZec, secondBtc)
        }

    private val repository =
        SwapkitSwapRepositoryImpl(
            swapDataSource = dataSource,
            swapAssetCacheProviders =
                mapOf(SwapProvider.MAYA to mockk(relaxed = true), SECOND to mockk(relaxed = true)),
            scope = testScope
        )

    @AfterTest
    fun tearDown() {
        testScope.cancel()
    }

    /**
     * One request quotes both providers with one ZEC address, each with its own pair of catalog assets, and settles
     * to a quote per provider; the best "You get" is selected until another provider is chosen.
     */
    @Test
    fun oneRequestYieldsAQuotePerProviderThatAnswered() =
        runTest {
            repository.requestRefreshAssetsOnce()
            val mayaQuote = quote(SwapProvider.MAYA, amountOut = "5")
            val secondQuote = quote(SECOND, amountOut = "7")
            givenQuotes(SwapProvider.MAYA to Result.success(mayaQuote), SECOND to Result.success(secondQuote))
            var resolved = 0

            repository.requestExactInputQuote(
                amount = BigDecimal.ONE,
                address = DESTINATION,
                refundAddress = {
                    resolved++
                    REFUND
                },
                destinationAsset = btc,
                slippage = BigDecimal("2")
            )

            assertEquals(1, resolved)
            assertEquals(
                listOf(SwapQuoteData.Success(mayaQuote), SwapQuoteData.Success(secondQuote)),
                repository.quotes.first()
            )
            assertEquals(SwapQuoteData.Success(secondQuote), repository.quote.first())
            coVerify(exactly = 1) {
                dataSource.requestQuotes(
                    amount = BigDecimal.ONE,
                    refundAddress = REFUND,
                    destinationAddress = DESTINATION,
                    pairs =
                        mapOf(
                            SwapProvider.MAYA to SwapkitQuotePair(mayaZec, mayaBtc),
                            SECOND to SwapkitQuotePair(secondZec, secondBtc)
                        ),
                    slippage = BigDecimal("2")
                )
            }

            repository.selectProvider(SwapProvider.MAYA)

            assertEquals(SwapQuoteData.Success(mayaQuote), repository.quote.first())
        }

    /** A provider that returned no route has no result; the other's quote is offered alone. */
    @Test
    fun aProviderWithoutARouteHasNoResult() =
        runTest {
            repository.requestRefreshAssetsOnce()
            val mayaQuote = quote(SwapProvider.MAYA, amountOut = "5")
            givenQuotes(SwapProvider.MAYA to Result.success(mayaQuote))

            request(btc)

            assertEquals(listOf(SwapQuoteData.Success(mayaQuote)), repository.quotes.first())
        }

    /** Only providers whose catalog lists the asset are asked. */
    @Test
    fun onlyTheProvidersListingTheAssetAreAsked() =
        runTest {
            repository.requestRefreshAssetsOnce()
            givenQuotes(SwapProvider.MAYA to Result.success(quote(SwapProvider.MAYA, amountOut = "5")))

            request(mayaBtc)

            coVerify(exactly = 1) {
                dataSource.requestQuotes(
                    amount = any(),
                    refundAddress = any(),
                    destinationAddress = any(),
                    pairs = mapOf(SwapProvider.MAYA to SwapkitQuotePair(mayaZec, mayaBtc)),
                    slippage = any()
                )
            }
        }

    /** A request no provider answered settles as that request's error. */
    @Test
    fun noRouteForAnyProviderSettlesAsAnError() =
        runTest {
            repository.requestRefreshAssetsOnce()
            coEvery { dataSource.requestQuotes(any(), any(), any(), any(), any()) } throws SwapRouteNotFoundException()

            request(btc)

            val settled = assertIs<SwapQuoteData.Error>(repository.quote.first())
            assertIs<SwapRouteNotFoundException>(settled.exception)
        }

    /**
     * A quote that does not match the request is that provider's rejection, reported against it; the other
     * provider's quote is still offered.
     */
    @Test
    fun aMismatchIsReportedForItsProviderAlone() =
        runTest {
            repository.requestRefreshAssetsOnce()
            val mayaQuote = quote(SwapProvider.MAYA, amountOut = "5")
            givenQuotes(
                SwapProvider.MAYA to Result.success(mayaQuote),
                SECOND to Result.success(quote(SECOND, amountOut = "9", refundAddress = "u1attacker"))
            )

            request(btc)

            val rejection =
                repository.quotes
                    .first()
                    .orEmpty()
                    .filterIsInstance<SwapQuoteData.Error>()
                    .single()
            val mismatch = assertIs<SwapQuoteMismatchException.Reported>(rejection.exception)
            assertEquals(SECOND.value, mismatch.provider)
            assertEquals(SwapQuoteData.Success(mayaQuote), repository.quote.first())
        }

    /** A gift card link rejected by the data source settles the request as that error. */
    @Test
    fun aGiftCardLinkSettlesAsItsError() =
        runTest {
            repository.requestRefreshAssetsOnce()
            coEvery {
                dataSource.requestQuotes(any(), any(), any(), any(), any())
            } throws GiftCardAddressNotAllowedException()

            request(btc)

            val settled = assertIs<SwapQuoteData.Error>(repository.quote.first())
            assertIs<GiftCardAddressNotAllowedException>(settled.exception)
        }

    /**
     * A request replaced while its job is already past its last suspension point never writes its result over the
     * newer request, which stays loading.
     */
    @Test
    fun aReplacedRequestNeverWritesItsResult() =
        runTest {
            repository.requestRefreshAssetsOnce()
            var calls = 0
            coEvery { dataSource.requestQuotes(any(), any(), any(), any(), any()) } coAnswers {
                if (calls++ == 0) {
                    request(btc)
                    mapOf(SwapProvider.MAYA to Result.success(quote(SwapProvider.MAYA, amountOut = "5")))
                } else {
                    awaitCancellation()
                }
            }

            request(btc)

            assertEquals(2, calls)
            assertEquals(listOf<SwapQuoteData>(SwapQuoteData.Loading), repository.quotes.first())
        }

    /** SwapKit-routed providers only sell ZEC with an exact input. */
    @Test
    fun exactOutputAndSwapsIntoZecAreUnsupported() =
        runTest {
            repository.requestExactOutputQuote(BigDecimal.ONE, DESTINATION, { REFUND }, btc, BigDecimal("2"))
            assertIs<SwapPairUnsupportedException>(assertIs<SwapQuoteData.Error>(repository.quote.first()).exception)

            repository.requestFlexInputIntoZec(BigDecimal.ONE, "bc1qrefund", { REFUND }, btc, BigDecimal("2"))
            val settled = assertIs<SwapQuoteData.Error>(repository.quote.first())
            assertIs<SwapPairUnsupportedException>(settled.exception)
            assertEquals(SwapMode.FLEX_INPUT, settled.mode)
        }

    /** Each provider's catalog is listed side by side; ZEC is one asset per provider. */
    @Test
    fun theCatalogsOfEveryProviderAreListedSideBySide() =
        runTest {
            repository.requestRefreshAssetsOnce()

            val assets = repository.assets.first { !it.isLoading && it.data != null }

            assertEquals(listOf<SwapAsset>(mayaBtc, secondBtc), assets.data)
            assertEquals(CompositeSwapAsset(listOf(mayaZec, secondZec)), assets.zecAsset)
        }

    /** A swap's status is checked against the catalog of the provider its metadata names. */
    @Test
    fun theStatusIsCheckedWithTheCatalogOfTheSwapsProvider() =
        runTest {
            repository.requestRefreshAssetsOnce()
            val swap =
                mockk<TransactionSwapMetadata> {
                    every { provider } returns SECOND.value
                    every { origin } returns SwapAssetTestFixture.zecSimpleAsset()
                    every { destination } returns SwapAssetTestFixture.simpleAsset()
                }
            val status =
                mockk<SwapQuoteStatus> {
                    every { originAsset } returns secondZec
                    every { destinationAsset } returns secondBtc
                }
            coEvery { dataSource.checkSwapStatus(swap, listOf(secondBtc, secondZec)) } returns status

            assertEquals(status, repository.checkSwapStatus(swap))
        }

    private fun request(destinationAsset: SwapAsset) =
        repository.requestExactInputQuote(BigDecimal.ONE, DESTINATION, { REFUND }, destinationAsset, BigDecimal("2"))

    private fun givenQuotes(vararg results: Pair<SwapProvider, Result<SwapQuote>>) {
        coEvery { dataSource.requestQuotes(any(), any(), any(), any(), any()) } returns results.toMap()
    }

    private fun quote(
        provider: SwapProvider,
        amountOut: String,
        refundAddress: String = REFUND,
    ): SwapQuote =
        FakeSwapQuote(
            originAsset = if (provider == SwapProvider.MAYA) mayaZec else secondZec,
            destinationAsset = if (provider == SwapProvider.MAYA) mayaBtc else secondBtc,
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal.ONE,
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal(amountOut),
            depositAddress = "u1deposit",
            destinationAddress = DESTINATION,
            refundAddress = refundAddress,
            provider = provider
        )

    private fun swapkitAsset(
        provider: SwapProvider,
        tokenTicker: String,
        chainTicker: String,
        assetId: String
    ) = SwapkitSwapAsset(
        provider = provider,
        tokenTicker = tokenTicker,
        tokenName = stringRes(tokenTicker.uppercase()),
        tokenIcon = imageRes(0),
        blockchain = SwapAssetTestFixture.blockchain(chainTicker),
        usdPrice = BigDecimal("30"),
        assetId = assetId,
        decimals = 8,
    )

    private companion object {
        /** The stand-in for a second SwapKit-routed provider. */
        val SECOND = SwapProvider.NEAR
        const val REFUND = "u1refund"
        const val DESTINATION = "bc1qdestination"
    }
}
