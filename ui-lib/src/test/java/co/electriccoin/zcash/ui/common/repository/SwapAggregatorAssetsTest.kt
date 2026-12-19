package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.near.NearSwapAsset
import co.electriccoin.zcash.ui.common.model.swapMergeKey
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * How [SwapAggregatorRepositoryImpl.assets] merges the sources' catalogs: which provider assets become one
 * [CompositeSwapAsset], which prices a composite shows, and when a source's error or its unpriced assets are kept.
 * [FakeSwapRepository] stands in for the quote sources, so each source's catalog is driven directly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapAggregatorAssetsTest {
    private val testScope = CoroutineScope(UnconfinedTestDispatcher())

    private val near = FakeSwapRepository(listOf(SwapProvider.NEAR))
    private val maya = FakeSwapRepository(listOf(SwapProvider.MAYA))

    private val aggregator = SwapAggregatorRepositoryImpl(sources = listOf(near, maya), scope = testScope)

    @AfterTest
    fun tearDown() {
        testScope.cancel()
    }

    /** A provider still loading never holds back the other's catalog; the merge is loading while any is. */
    @Test
    fun assetsMergeWhateverIsLoadedAndStayLoadingWhileAnyProviderIs() =
        runTest {
            near.assets.value = SwapAssetsData(data = listOf(nearBtc), zecAsset = SwapAssetTestFixture.zecAsset())
            maya.assets.value = SwapAssetsData(isLoading = true)

            val merged = aggregator.assets.first { it.data != null }

            assertEquals(listOf("btc:btc"), merged.data?.map { it.swapMergeKey })
            assertEquals(true, merged.isLoading)
            assertNull(merged.error)
        }

    /** A failed provider never hides the other's live catalog behind an error. */
    @Test
    fun aFailedProviderKeepsNoErrorWhileAnotherHasLivePrices() =
        runTest {
            near.assets.value = SwapAssetsData(data = listOf(nearBtc), zecAsset = SwapAssetTestFixture.zecAsset())
            maya.assets.value = SwapAssetsData(error = IllegalStateException("maya"))

            val merged = aggregator.assets.first { it.data != null && !it.isLoading }

            assertNull(merged.error)
        }

    /** Nothing usable loaded: the error is kept so the user can retry (MOB-1923). */
    @Test
    fun theErrorIsKeptWhenNoProviderHasLivePrices() =
        runTest {
            val failure = IllegalStateException("near")
            near.assets.value = SwapAssetsData(error = failure)
            maya.assets.value = SwapAssetsData(error = IllegalStateException("maya"))

            val merged = aggregator.assets.first { it.error != null }

            assertEquals(failure, merged.error)
            assertNull(merged.data)
        }

    /** Two assets of one provider under the same chain and ticker stay apart, and Maya's joins neither. */
    @Test
    fun assetsOfOneProviderNeverMergeAndAnAmbiguousGroupStaysApart() =
        runTest {
            val usdcA = nearHypercoreUsdc("hypercore-usdc-a")
            val usdcB = nearHypercoreUsdc("hypercore-usdc-b")
            val mayaUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "hypercore", assetId = "HYPERCORE.USDC")
            near.assets.value = SwapAssetsData(data = listOf(usdcA, usdcB), zecAsset = SwapAssetTestFixture.zecAsset())
            maya.assets.value = SwapAssetsData(data = listOf(mayaUsdc))

            val merged = aggregator.assets.first { it.data?.size == 3 }

            assertEquals(
                listOf(listOf(usdcA), listOf(usdcB), listOf(mayaUsdc)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    /** One asset per provider under the same chain and ticker merges into a single composite. */
    @Test
    fun oneAssetPerProviderMergesAcrossProviders() =
        runTest {
            near.assets.value = SwapAssetsData(data = listOf(nearBtc), zecAsset = SwapAssetTestFixture.zecAsset())
            maya.assets.value = SwapAssetsData(data = listOf(mayaBtc))

            val merged = aggregator.assets.first { it.data?.size == 1 && !it.isLoading }

            assertEquals(listOf(nearBtc, mayaBtc), (merged.data?.single() as CompositeSwapAsset).assets)
        }

    /**
     * Cold start: NEAR hydrated its cache (no prices) and its live load failed, Maya loaded live. As on NEAR alone,
     * NEAR's error is carried so the form shows its retry, and NEAR's cached assets stay listed, so a NEAR-only asset
     * is not dropped; Maya's live assets are merged in next to them.
     */
    @Test
    fun aFailedCachedNearKeepsItsErrorAndAssetsNextToMayasLiveCatalog() =
        runTest {
            val failure = IllegalStateException("near")
            val nearEth = nearAsset(tokenTicker = "eth", chainTicker = "eth", price = null)
            near.assets.value =
                SwapAssetsData(
                    data = listOf(unpriced(nearBtc), nearEth),
                    zecAsset = nearZec(price = null),
                    error = failure
                )
            maya.assets.value = SwapAssetsData(data = listOf(mayaBtc), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data != null && !it.isLoading }

            assertEquals(failure, merged.error)
            assertEquals(
                listOf(listOf(unpriced(nearBtc), mayaBtc), listOf(nearEth)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
            assertEquals(mayaZec.usdPrice, merged.zecAsset?.usdPrice)
        }

    /** NEAR's error is carried even while another source is still loading, as it shows on NEAR alone. */
    @Test
    fun nearsErrorIsCarriedWhileAnotherSourceStillLoads() =
        runTest {
            val failure = IllegalStateException("near")
            near.assets.value = SwapAssetsData(data = listOf(unpriced(nearBtc)), error = failure)
            maya.assets.value = SwapAssetsData(isLoading = true)

            val merged = aggregator.assets.first { it.data != null }

            assertEquals(failure, merged.error)
            assertEquals(listOf(listOf(unpriced(nearBtc))), merged.data?.map { (it as CompositeSwapAsset).assets })
        }

    /** While NEAR still loads from its cache, a composite and the ZEC take their prices from Maya's live assets. */
    @Test
    fun aCompositeTakesItsPriceFromThePricedSubAssetWhileNearIsCached() =
        runTest {
            near.assets.value =
                SwapAssetsData(data = listOf(unpriced(nearBtc)), zecAsset = nearZec(price = null), isLoading = true)
            maya.assets.value = SwapAssetsData(data = listOf(mayaBtc), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data != null }
            val btc = merged.data?.single() as CompositeSwapAsset

            assertEquals(listOf(unpriced(nearBtc), mayaBtc), btc.assets)
            assertEquals(mayaBtc.usdPrice, btc.usdPrice)
            assertEquals(mayaZec.usdPrice, merged.zecAsset?.usdPrice)
        }

    /**
     * Maya hydrated its cache and its live load failed while NEAR loaded live: an asset only Maya listed is not
     * offered (it could never be quoted), and a composite keeps NEAR's sub-asset alone, without an error.
     */
    @Test
    fun aFailedCachedProviderOffersNoUnpricedAssetsNextToALiveOne() =
        runTest {
            val mayaDash = swapkitAsset(tokenTicker = "dash", chainTicker = "dash", assetId = "DASH.DASH", price = null)
            near.assets.value = SwapAssetsData(data = listOf(nearBtc), zecAsset = nearZec())
            maya.assets.value =
                SwapAssetsData(
                    data = listOf(unpriced(mayaBtc), mayaDash),
                    zecAsset = unpriced(mayaZec),
                    error = IllegalStateException("maya")
                )

            val merged = aggregator.assets.first { it.data != null && !it.isLoading }

            assertNull(merged.error)
            assertEquals(listOf(listOf(nearBtc)), merged.data?.map { (it as CompositeSwapAsset).assets })
        }

    /** Without any live catalog the cached metadata is kept next to the error, so the user can retry. */
    @Test
    fun cachedAssetsAreKeptWithTheErrorWhenNoProviderIsLive() =
        runTest {
            val failure = IllegalStateException("near")
            near.assets.value =
                SwapAssetsData(data = listOf(unpriced(nearBtc)), zecAsset = nearZec(price = null), error = failure)
            maya.assets.value =
                SwapAssetsData(
                    data = listOf(unpriced(mayaBtc)),
                    zecAsset = unpriced(mayaZec),
                    error = IllegalStateException("maya")
                )

            val merged = aggregator.assets.first { it.data != null && !it.isLoading }

            assertEquals(failure, merged.error)
            assertEquals(
                listOf(listOf(unpriced(nearBtc), unpriced(mayaBtc))),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    /** Two SwapKit providers' assets merge by their identifier, so two contracts sharing a ticker never merge. */
    @Test
    fun swapkitAssetsMergeByIdentifierNotByTicker() =
        runTest {
            val mayaUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_USDC)
            val secondUsdc = swapkitAsset(SwapProvider.NEAR, "usdc", "arb", ARB_USDC.lowercase())
            val secondBridgedUsdc = swapkitAsset(SwapProvider.NEAR, "usdc", "arb", ARB_BRIDGED_USDC)
            near.assets.value = SwapAssetsData(data = listOf(secondUsdc, secondBridgedUsdc), zecAsset = nearZec())
            maya.assets.value = SwapAssetsData(data = listOf(mayaUsdc), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data?.size == 2 && !it.isLoading }

            assertEquals(
                listOf(listOf(secondUsdc, mayaUsdc), listOf(secondBridgedUsdc)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    /**
     * A NEAR asset whose Omni-bridged id encodes its contract joins the SwapKit asset of that contract even next to
     * another contract sharing the ticker, which stays apart.
     */
    @Test
    fun aNearAssetExposingItsContractJoinsTheSwapkitAssetOfThatContract() =
        runTest {
            val nearUsdc = nearAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = NEAR_ARB_USDC)
            val mayaUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_USDC)
            val mayaBridgedUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_BRIDGED_USDC)
            near.assets.value = SwapAssetsData(data = listOf(nearUsdc), zecAsset = nearZec())
            maya.assets.value = SwapAssetsData(data = listOf(mayaBridgedUsdc, mayaUsdc), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data?.size == 2 && !it.isLoading }

            assertEquals(
                listOf(listOf(nearUsdc, mayaUsdc), listOf(mayaBridgedUsdc)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    /** A NEAR asset exposing another contract than the SwapKit asset's never merges with it. */
    @Test
    fun aNearAssetOfAnotherContractStaysApart() =
        runTest {
            val nearUsdc = nearAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = NEAR_ARB_USDC)
            val mayaBridgedUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_BRIDGED_USDC)
            near.assets.value = SwapAssetsData(data = listOf(nearUsdc), zecAsset = nearZec())
            maya.assets.value = SwapAssetsData(data = listOf(mayaBridgedUsdc), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data?.size == 2 && !it.isLoading }

            assertEquals(
                listOf(listOf<SwapAsset>(nearUsdc), listOf(mayaBridgedUsdc)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    /**
     * A NEAR asset whose id encodes no contract is matched by the contract address NEAR lists for it, as iOS does: it
     * stays apart from a SwapKit asset of another contract and joins the one of its own.
     */
    @Test
    fun aNearAssetIsMatchedByItsListedContractAddressWhenItsIdEncodesNone() =
        runTest {
            val nearUsdc =
                nearAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = "nep141:arb-usdc.near")
                    .copy(contractAddress = ARB_USDC.substringAfter('-').lowercase())
            val mayaBridgedUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_BRIDGED_USDC)
            near.assets.value = SwapAssetsData(data = listOf(nearUsdc), zecAsset = nearZec())
            maya.assets.value = SwapAssetsData(data = listOf(mayaBridgedUsdc), zecAsset = mayaZec)

            val apart = aggregator.assets.first { it.data?.size == 2 && !it.isLoading }

            assertEquals(
                listOf(listOf<SwapAsset>(nearUsdc), listOf(mayaBridgedUsdc)),
                apart.data?.map { (it as CompositeSwapAsset).assets }
            )

            val mayaUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_USDC)
            maya.assets.value = SwapAssetsData(data = listOf(mayaUsdc), zecAsset = mayaZec)

            val joined = aggregator.assets.first { it.data?.size == 1 && !it.isLoading }

            assertEquals(listOf(listOf(nearUsdc, mayaUsdc)), joined.data?.map { (it as CompositeSwapAsset).assets })
        }

    /** A NEAR asset without a contract in its id cannot pick between two SwapKit contracts, so all stay apart. */
    @Test
    fun aNearAssetWithoutAContractStaysApartFromSeveralSwapkitContracts() =
        runTest {
            val nearUsdc = nearAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = "nep141:arb-usdc.near")
            val mayaUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_USDC)
            val mayaBridgedUsdc = swapkitAsset(tokenTicker = "usdc", chainTicker = "arb", assetId = ARB_BRIDGED_USDC)
            near.assets.value = SwapAssetsData(data = listOf(nearUsdc), zecAsset = nearZec())
            maya.assets.value = SwapAssetsData(data = listOf(mayaUsdc, mayaBridgedUsdc), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data?.size == 3 && !it.isLoading }

            assertEquals(
                listOf(listOf<SwapAsset>(nearUsdc), listOf(mayaUsdc), listOf(mayaBridgedUsdc)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    /**
     * The SwapKit source lists Maya's and Flashnet's assets side by side: the same identifier from both joins NEAR's
     * asset in one composite of three, and an asset only Flashnet lists stays on its own.
     */
    @Test
    fun mayaAndFlashnetAssetsMergeWithNearsIntoOneComposite() =
        runTest {
            val flashnetBtc = mayaBtc.copy(provider = SwapProvider.FLASHNET)
            val flashnetSol = swapkitAsset(SwapProvider.FLASHNET, tokenTicker = "sol", chainTicker = "sol", "SOL.SOL")
            near.assets.value = SwapAssetsData(data = listOf(nearBtc), zecAsset = nearZec())
            maya.assets.value = SwapAssetsData(data = listOf(mayaBtc, flashnetBtc, flashnetSol), zecAsset = mayaZec)

            val merged = aggregator.assets.first { it.data?.size == 2 && !it.isLoading }

            assertEquals(
                listOf(listOf(nearBtc, mayaBtc, flashnetBtc), listOf(flashnetSol)),
                merged.data?.map { (it as CompositeSwapAsset).assets }
            )
        }

    private val nearBtc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")

    private val mayaBtc =
        SwapkitSwapAsset(
            provider = SwapProvider.MAYA,
            tokenTicker = "btc",
            tokenName = stringRes("BTC"),
            tokenIcon = imageRes(0),
            blockchain = SwapAssetTestFixture.blockchain("btc"),
            usdPrice = BigDecimal("100000"),
            assetId = "BTC.BTC",
            decimals = 8,
        )

    private fun nearHypercoreUsdc(assetId: String) =
        NearSwapAsset(
            tokenTicker = "usdc",
            tokenName = stringRes("USDC"),
            tokenIcon = imageRes(0),
            usdPrice = BigDecimal.ONE,
            assetId = assetId,
            decimals = 6,
            blockchain = SwapAssetTestFixture.blockchain("hypercore")
        )

    private val mayaZec = swapkitAsset(tokenTicker = "zec", chainTicker = "zec", assetId = "ZEC.ZEC", price = THIRTY)

    private fun nearZec(price: BigDecimal? = THIRTY) =
        nearAsset(tokenTicker = "zec", chainTicker = "zec", assetId = "zec-zec", price = price)

    private fun nearAsset(
        tokenTicker: String,
        chainTicker: String,
        assetId: String = "$tokenTicker-$chainTicker",
        price: BigDecimal? = BigDecimal.ONE
    ) = NearSwapAsset(
        tokenTicker = tokenTicker,
        tokenName = stringRes(tokenTicker.uppercase()),
        tokenIcon = imageRes(0),
        usdPrice = price,
        assetId = assetId,
        decimals = 6,
        blockchain = SwapAssetTestFixture.blockchain(chainTicker)
    )

    private fun swapkitAsset(
        provider: SwapProvider = SwapProvider.MAYA,
        tokenTicker: String,
        chainTicker: String,
        assetId: String,
        price: BigDecimal? = BigDecimal.ONE
    ) = SwapkitSwapAsset(
        provider = provider,
        tokenTicker = tokenTicker,
        tokenName = stringRes(tokenTicker.uppercase()),
        tokenIcon = imageRes(0),
        blockchain = SwapAssetTestFixture.blockchain(chainTicker),
        usdPrice = price,
        assetId = assetId,
        decimals = 6,
    )

    private fun unpriced(asset: SwapAsset): SwapAsset =
        when (asset) {
            is NearSwapAsset -> asset.copy(usdPrice = null)
            is SwapkitSwapAsset -> asset.copy(usdPrice = null)
            else -> error("Unexpected asset $asset")
        }
}

private val THIRTY = BigDecimal("30")

private const val ARB_USDC = "ARB.USDC-0XAF88D065E77C8CC2239327C5EDB3A432268E5831"

private const val ARB_BRIDGED_USDC = "ARB.USDC-0XFF970A61A04B1CA14834A43F5DE4533EBDDB5CC8"

private const val NEAR_ARB_USDC = "nep141:arb-0xaf88d065e77c8cc2239327c5edb3a432268e5831.omft.near"
