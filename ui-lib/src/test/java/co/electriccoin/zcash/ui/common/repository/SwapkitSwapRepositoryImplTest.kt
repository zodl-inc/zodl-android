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
import kotlin.test.assertNull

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
     * to a quote per provider; the best "You get" is selected.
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

    /**
     * ZEC is the asset a SwapKit provider sells, never one it offers to buy: it is left out of the catalog's assets,
     * while its price is kept as the catalog's ZEC asset, and a status lookup still gets it.
     */
    @Test
    fun zecIsNotOfferedToBuyButItsPriceIsKept() =
        runTest {
            val pricedZec = mayaZec.copy(usdPrice = BigDecimal("41"))
            val mayaOnly =
                mockk<SwapkitSwapDataSource> {
                    every { providers } returns listOf(SwapProvider.MAYA)
                    coEvery { getSupportedTokens(SwapProvider.MAYA) } returns listOf(pricedZec, mayaBtc)
                }
            val swapkit =
                SwapkitSwapRepositoryImpl(
                    swapDataSource = mayaOnly,
                    swapAssetCacheProviders = mapOf(SwapProvider.MAYA to mockk(relaxed = true)),
                    scope = testScope
                )

            swapkit.requestRefreshAssetsOnce()
            val assets = swapkit.assets.first { !it.isLoading && it.data != null }

            assertEquals(listOf<SwapAsset>(mayaBtc), assets.data)
            assertEquals(pricedZec, assets.zecAsset)
            assertEquals(BigDecimal("41"), assets.zecAsset?.usdPrice)

            val swap = mayaSwap()
            val status =
                mockk<SwapQuoteStatus> {
                    every { originAsset } returns pricedZec
                    every { destinationAsset } returns mayaBtc
                }
            coEvery { mayaOnly.checkSwapStatus(swap, listOf(mayaBtc, pricedZec)) } returns status

            assertEquals(status, swapkit.checkSwapStatus(swap))
        }

    /**
     * A Maya swap's detail resolves its assets from Maya's own catalog, even once the aggregated list has merged
     * Maya's BTC into NEAR's BTC row: the lookup is handed Maya's assets, never the merged row.
     */
    @Test
    fun aMayaStatusResolvesItsAssetsFromMayasCatalogWhenTheyAreMergedIntoNearRows() =
        runTest {
            val nearBtc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
            val near =
                FakeSwapRepository(listOf(SwapProvider.NEAR)).apply {
                    assets.value =
                        SwapAssetsData(data = listOf(nearBtc), zecAsset = SwapAssetTestFixture.zecAsset())
                }
            val mayaOnly =
                mockk<SwapkitSwapDataSource> {
                    every { providers } returns listOf(SwapProvider.MAYA)
                    coEvery { getSupportedTokens(SwapProvider.MAYA) } returns listOf(mayaZec, mayaBtc)
                }
            val maya =
                SwapkitSwapRepositoryImpl(
                    swapDataSource = mayaOnly,
                    swapAssetCacheProviders = mapOf(SwapProvider.MAYA to mockk(relaxed = true)),
                    scope = testScope
                )
            val aggregator = SwapAggregatorRepositoryImpl(sources = listOf(near, maya), scope = testScope)
            aggregator.requestRefreshAssetsOnce()

            val merged =
                aggregator.assets
                    .first { !it.isLoading && it.data.orEmpty().any { asset -> asset.containsSubAsset(mayaBtc) } }
                    .data
                    .orEmpty()
                    .single { it.containsSubAsset(mayaBtc) }
            assertIs<CompositeSwapAsset>(merged)
            assertEquals(setOf(nearBtc, mayaBtc), merged.assets.toSet())

            val swap = mayaSwap()
            val status =
                mockk<SwapQuoteStatus> {
                    every { originAsset } returns mayaZec
                    every { destinationAsset } returns mayaBtc
                }
            coEvery { mayaOnly.checkSwapStatus(swap, listOf(mayaBtc, mayaZec)) } returns status

            assertEquals(status, aggregator.checkSwapStatus(swap))
            coVerify(exactly = 1) { mayaOnly.checkSwapStatus(swap, listOf(mayaBtc, mayaZec)) }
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

    /** A catalog that cannot be loaded never fails a status lookup: the status is checked without its assets. */
    @Test
    fun aCatalogThatCannotLoadStillChecksTheStatus() =
        runTest {
            coEvery { dataSource.getSupportedTokens(SECOND) } throws IllegalStateException("catalog")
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
            coEvery { dataSource.checkSwapStatus(swap, emptyList()) } returns status

            assertEquals(status, repository.checkSwapStatus(swap))
        }

    /** Flashnet's catalog failing never hides Maya's live catalog behind an error. */
    @Test
    fun aFailedFlashnetCatalogNeverHidesMayas() =
        runTest {
            val swapkit = mayaAndFlashnetRepository()
            coEvery { mayaAndFlashnetSource.getSupportedTokens(SwapProvider.FLASHNET) } throws
                IllegalStateException("flashnet")

            swapkit.requestRefreshAssetsOnce()
            val assets = swapkit.assets.first { !it.isLoading && it.data != null }

            assertNull(assets.error)
            assertEquals(listOf<SwapAsset>(mayaBtc), assets.data)
            assertEquals(mayaZec, assets.zecAsset)
        }

    /** Maya and Flashnet listing the same asset are asked together, each with its own catalog's pair. */
    @Test
    fun mayaAndFlashnetAreAskedTogether() =
        runTest {
            val swapkit = mayaAndFlashnetRepository()
            swapkit.requestRefreshAssetsOnce()
            val mayaQuote = quote(SwapProvider.MAYA, amountOut = "5")
            coEvery { mayaAndFlashnetSource.requestQuotes(any(), any(), any(), any(), any()) } returns
                mapOf(SwapProvider.MAYA to Result.success(mayaQuote))

            swapkit.requestExactInputQuote(
                BigDecimal.ONE,
                DESTINATION,
                { REFUND },
                CompositeSwapAsset(listOf(mayaBtc, flashnetBtc)),
                BigDecimal("2")
            )

            assertEquals(listOf(SwapQuoteData.Success(mayaQuote)), swapkit.quotes.first())
            coVerify(exactly = 1) {
                mayaAndFlashnetSource.requestQuotes(
                    amount = any(),
                    refundAddress = any(),
                    destinationAddress = any(),
                    pairs =
                        mapOf(
                            SwapProvider.MAYA to SwapkitQuotePair(mayaZec, mayaBtc),
                            SwapProvider.FLASHNET to SwapkitQuotePair(flashnetZec, flashnetBtc)
                        ),
                    slippage = any()
                )
            }
        }

    /** A Flashnet swap's status is checked against Flashnet's catalog. */
    @Test
    fun aFlashnetSwapStatusIsCheckedWithFlashnetsCatalog() =
        runTest {
            val swapkit = mayaAndFlashnetRepository()
            swapkit.requestRefreshAssetsOnce()
            val swap =
                mockk<TransactionSwapMetadata> {
                    every { provider } returns SwapProvider.FLASHNET.value
                    every { origin } returns SwapAssetTestFixture.zecSimpleAsset()
                    every { destination } returns SwapAssetTestFixture.simpleAsset()
                }
            val status =
                mockk<SwapQuoteStatus> {
                    every { originAsset } returns flashnetZec
                    every { destinationAsset } returns flashnetBtc
                }
            coEvery { mayaAndFlashnetSource.checkSwapStatus(swap, listOf(flashnetBtc, flashnetZec)) } returns status

            assertEquals(status, swapkit.checkSwapStatus(swap))
        }

    private val flashnetZec =
        swapkitAsset(SwapProvider.FLASHNET, tokenTicker = "zec", chainTicker = "zec", assetId = "ZEC.ZEC")
    private val flashnetBtc =
        swapkitAsset(SwapProvider.FLASHNET, tokenTicker = "btc", chainTicker = "btc", assetId = "BTC.BTC")

    private val mayaAndFlashnetSource =
        mockk<SwapkitSwapDataSource> {
            every { providers } returns listOf(SwapProvider.MAYA, SwapProvider.FLASHNET)
            coEvery { getSupportedTokens(SwapProvider.MAYA) } returns listOf(mayaZec, mayaBtc)
            coEvery { getSupportedTokens(SwapProvider.FLASHNET) } returns listOf(flashnetZec, flashnetBtc)
        }

    private fun mayaSwap(): TransactionSwapMetadata =
        mockk {
            every { provider } returns SwapProvider.MAYA.value
            every { origin } returns SwapAssetTestFixture.zecSimpleAsset()
            every { destination } returns SwapAssetTestFixture.simpleAsset()
        }

    private fun SwapAsset.containsSubAsset(asset: SwapAsset): Boolean =
        this == asset || (this as? CompositeSwapAsset)?.assets?.contains(asset) == true

    private fun mayaAndFlashnetRepository() =
        SwapkitSwapRepositoryImpl(
            swapDataSource = mayaAndFlashnetSource,
            swapAssetCacheProviders =
                mapOf(SwapProvider.MAYA to mockk(relaxed = true), SwapProvider.FLASHNET to mockk(relaxed = true)),
            scope = testScope
        )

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
}

/** The stand-in for a second SwapKit-routed provider. */
private val SECOND = SwapProvider.NEAR

private const val REFUND = "u1refund"

private const val DESTINATION = "bc1qdestination"
