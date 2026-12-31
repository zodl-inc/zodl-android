package co.electriccoin.zcash.ui.common.model

import co.electriccoin.zcash.ui.common.model.near.NearSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * The helpers the aggregator, the swap screen and the picker match, route and tell apart [CompositeSwapAsset]s
 * with: [findSameAsset], [subAssetFor], [providerAssetIds], [swapIdentifier], [swapContract] and [sharedMergeKeys],
 * and the composite's own display values.
 */
class CompositeSwapAssetTest {
    private val nearBtc = nearAsset(tokenTicker = "btc", chainTicker = "btc", assetId = "nep141:btc.omft.near")
    private val mayaBtc = mayaAsset(tokenTicker = "btc", chainTicker = "btc", assetId = "BTC.BTC")
    private val nearEth = nearAsset(tokenTicker = "eth", chainTicker = "eth", assetId = "nep141:eth.omft.near")

    @Test
    fun findSameAssetPrefersTheEntryWithTheSameId() {
        val composite = CompositeSwapAsset(listOf(nearBtc, mayaBtc))
        val catalog = listOf(CompositeSwapAsset(listOf(mayaBtc)), composite)

        assertSame(composite, catalog.findSameAsset(CompositeSwapAsset(listOf(nearBtc, mayaBtc))))
    }

    @Test
    fun findSameAssetMatchesACompositeThatGainedAProvider() {
        val gained = CompositeSwapAsset(listOf(nearBtc, mayaBtc))

        assertSame(gained, listOf(CompositeSwapAsset(listOf(nearEth)), gained).findSameAsset(nearBtc))
        assertSame(gained, listOf(gained).findSameAsset(CompositeSwapAsset(listOf(mayaBtc))))
    }

    @Test
    fun findSameAssetMatchesACompositeThatLostAProvider() {
        val lost = CompositeSwapAsset(listOf(mayaBtc))

        assertSame(lost, listOf(lost).findSameAsset(CompositeSwapAsset(listOf(nearBtc, mayaBtc))))
    }

    @Test
    fun findSameAssetFindsNothingWithoutASharedProviderAsset() {
        assertNull(listOf(CompositeSwapAsset(listOf(nearEth))).findSameAsset(CompositeSwapAsset(listOf(nearBtc))))
    }

    @Test
    fun subAssetForRoutesACompositeAndAProviderAsset() {
        val composite = CompositeSwapAsset(listOf(nearBtc, mayaBtc))

        assertEquals(nearBtc, composite.subAssetFor(SwapProvider.NEAR))
        assertEquals(mayaBtc, composite.subAssetFor(SwapProvider.MAYA))
        assertNull(CompositeSwapAsset(listOf(nearBtc)).subAssetFor(SwapProvider.MAYA))
        assertEquals(mayaBtc, mayaBtc.subAssetFor(SwapProvider.MAYA))
        assertNull(mayaBtc.subAssetFor(SwapProvider.NEAR))
    }

    @Test
    fun providerAssetIdsAreTheSubAssetIdsOrTheAssetsOwn() {
        assertEquals(
            setOf("nep141:btc.omft.near", "BTC.BTC"),
            CompositeSwapAsset(listOf(nearBtc, mayaBtc)).providerAssetIds
        )
        assertEquals(setOf("BTC.BTC"), mayaBtc.providerAssetIds)
    }

    @Test
    fun aSwapkitAssetIsIdentifiedByItsUppercaseIdentifierAndNoOtherAssetIs() {
        assertEquals(ARB_USDC.uppercase(), mayaAsset("usdc", "arb", ARB_USDC.lowercase()).swapIdentifier)
        assertNull(nearBtc.swapIdentifier)
        assertNull(CompositeSwapAsset(listOf(mayaBtc)).swapIdentifier)
    }

    @Test
    fun theContractComesFromASwapkitIdentifierOrAnOmniBridgedNearId() {
        val nearUsdc = nearAsset("usdc", "arb", "nep141:arb-0xaf88d065e77c8cc2239327c5edb3a432268e5831.omft.near")
        val mayaUsdc = mayaAsset("usdc", "arb", ARB_USDC)

        assertEquals("0xaf88d065e77c8cc2239327c5edb3a432268e5831", nearUsdc.swapContract)
        assertEquals("0xaf88d065e77c8cc2239327c5edb3a432268e5831", mayaUsdc.swapContract)
        assertEquals(mayaUsdc.swapContract, CompositeSwapAsset(listOf(nearBtc, mayaUsdc)).swapContract)
        assertNull(nearBtc.swapContract)
        assertNull(nearAsset("usdc", "near", "nep141:17208628f84f5d6ad33f0da3bbbeb27ffcb398eac501a31b").swapContract)
        assertNull(mayaBtc.swapContract)
    }

    /** A NEAR id that encodes no contract falls back to the contract address NEAR lists; the encoded one wins. */
    @Test
    fun aNearAssetFallsBackToItsListedContractAddress() {
        val listed = nearAsset("usdc", "arb", "nep141:arb-usdc.near").copy(contractAddress = "0xlisted")
        val encoded =
            nearAsset("usdc", "arb", "nep141:arb-0xaf88d065e77c8cc2239327c5edb3a432268e5831.omft.near")
                .copy(contractAddress = "0xlisted")

        assertEquals("0xlisted", listed.swapContract)
        assertEquals("0xaf88d065e77c8cc2239327c5edb3a432268e5831", encoded.swapContract)
        assertNull(listed.copy(contractAddress = " ").swapContract)
    }

    @Test
    fun sharedMergeKeysAreTheKeysOfSeveralEntries() {
        val catalog =
            listOf(
                CompositeSwapAsset(listOf(mayaAsset("usdc", "arb", ARB_USDC))),
                CompositeSwapAsset(listOf(mayaAsset("usdc", "arb", ARB_BRIDGED_USDC))),
                CompositeSwapAsset(listOf(nearBtc, mayaBtc)),
            )

        assertEquals(setOf("arb:usdc"), catalog.sharedMergeKeys())
    }

    /** A composite shows NEAR's values when NEAR is priced, and a priced sub-asset's when NEAR's is not. */
    @Test
    fun aCompositeShowsTheFirstPricedSubAssetNearFirst() {
        val unpricedNear = nearBtc.copy(usdPrice = null, decimals = 6)

        assertEquals(nearBtc.usdPrice, CompositeSwapAsset(listOf(mayaBtc, nearBtc)).usdPrice)
        val composite = CompositeSwapAsset(listOf(unpricedNear, mayaBtc))
        assertEquals(mayaBtc.usdPrice, composite.usdPrice)
        assertEquals(mayaBtc.decimals, composite.decimals)
        assertEquals(6, CompositeSwapAsset(listOf(unpricedNear, mayaBtc.copy(usdPrice = null))).decimals)
    }

    /**
     * The contract address resolves a scanned payment request to the composite, so it is NEAR's even when Maya's
     * sub-asset, which has none, is the priced one the composite shows.
     */
    @Test
    fun aCompositeKeepsTheContractAddressOfASubAssetThatIsNotPriced() {
        val unpricedNear = nearBtc.copy(usdPrice = null, contractAddress = "0xcontract")

        assertEquals("0xcontract", CompositeSwapAsset(listOf(unpricedNear, mayaBtc)).contractAddress)
        assertEquals("0xcontract", CompositeSwapAsset(listOf(mayaBtc, unpricedNear)).contractAddress)
        assertNull(CompositeSwapAsset(listOf(mayaBtc)).contractAddress)
    }

    private fun nearAsset(tokenTicker: String, chainTicker: String, assetId: String) =
        NearSwapAsset(
            tokenTicker = tokenTicker,
            tokenName = stringRes(tokenTicker.uppercase()),
            tokenIcon = imageRes(0),
            usdPrice = BigDecimal("2"),
            assetId = assetId,
            decimals = 8,
            blockchain = SwapAssetTestFixture.blockchain(chainTicker)
        )

    private fun mayaAsset(tokenTicker: String, chainTicker: String, assetId: String) =
        SwapkitSwapAsset(
            provider = SwapProvider.MAYA,
            tokenTicker = tokenTicker,
            tokenName = stringRes(tokenTicker.uppercase()),
            tokenIcon = imageRes(0),
            blockchain = SwapAssetTestFixture.blockchain(chainTicker),
            usdPrice = BigDecimal("3"),
            assetId = assetId,
            decimals = 10,
        )
}

private const val ARB_USDC = "ARB.USDC-0xaf88d065e77c8cc2239327c5edb3a432268e5831"

private const val ARB_BRIDGED_USDC = "ARB.USDC-0xff970a61a04b1ca14834a43f5de4533ebddb5cc8"
