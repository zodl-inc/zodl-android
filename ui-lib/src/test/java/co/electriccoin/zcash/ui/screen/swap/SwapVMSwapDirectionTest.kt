package co.electriccoin.zcash.ui.screen.swap

import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapDirection
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.EnhancedABContact
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Maya quotes only swaps from ZEC, so the swap form never selects an asset only Maya serves for a swap into ZEC: not
 * when the direction switches, not as the preselected asset, not through a contact's chain and not from the picker,
 * which offers NEAR's assets alone for a swap into ZEC. A composite asset NEAR also serves is kept throughout.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapVMSwapDirectionTest {
    private val nearBtc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val mayaBtc = SwapkitTestFixture.swapkitAsset(tokenTicker = "btc", assetId = "BTC.BTC")
    private val compositeBtc = CompositeSwapAsset(listOf(nearBtc, mayaBtc))
    private val mayaCacao =
        SwapkitTestFixture.swapkitAsset(tokenTicker = "cacao", assetId = "MAYA.CACAO", chainTicker = "maya")
    private val nearEth = SwapAssetTestFixture.asset(tokenTicker = "eth", chainTicker = "eth")
    private val mayaEth = SwapkitTestFixture.swapkitAsset(tokenTicker = "eth", assetId = "ETH.ETH")
    private val mayaOnlyEthToken =
        SwapkitTestFixture.swapkitAsset(tokenTicker = "usdt", assetId = "ETH.USDT-0XDAC1", chainTicker = "eth")

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun switchingToASwapIntoZecKeepsANearOnlyAsset() =
        runTest {
            val harness = swapVmHarness(preselect = nearBtc, assets = catalog(nearBtc, mayaCacao))
            harness.collectState(this)

            harness.onChangeButtonClick()
            assertEquals(SwapDirection.SWAP_FROM_ZEC, harness.capturedState.swapDirection)
            harness.onChangeButtonClick()

            assertEquals(SwapDirection.SWAP_INTO_ZEC, harness.capturedState.swapDirection)
            assertEquals(nearBtc, harness.capturedState.swapAsset)
        }

    @Test
    fun switchingToASwapIntoZecKeepsACompositeNearAlsoServes() =
        runTest {
            val harness = swapVmHarness(preselect = compositeBtc, assets = catalog(compositeBtc, mayaCacao))
            harness.collectState(this)
            assertEquals(compositeBtc, harness.capturedState.swapAsset)

            harness.onChangeButtonClick()
            assertEquals(compositeBtc, harness.capturedState.swapAsset)
            harness.onChangeButtonClick()

            assertEquals(SwapDirection.SWAP_INTO_ZEC, harness.capturedState.swapDirection)
            assertEquals(compositeBtc, harness.capturedState.swapAsset)
        }

    /** iOS `switchingToIntoZecDropsSwapkitOnlySelection`: the dropped asset is gone, not parked for the way back. */
    @Test
    fun aMayaOnlyAssetDroppedBySwitchingToASwapIntoZecIsNotRestoredOnSwitchingBack() =
        runTest {
            val harness =
                swapVmHarness(preselect = null, assetResult = mayaCacao, assets = catalog(nearBtc, mayaCacao))
            harness.collectState(this)
            harness.onChangeButtonClick()
            harness.onSwapAssetPickerClick()
            assertEquals(mayaCacao, harness.capturedState.swapAsset)

            harness.onChangeButtonClick()
            assertEquals(SwapDirection.SWAP_INTO_ZEC, harness.capturedState.swapDirection)
            assertNull(harness.capturedState.swapAsset)

            harness.onChangeButtonClick()

            assertEquals(SwapDirection.SWAP_FROM_ZEC, harness.capturedState.swapDirection)
            assertNull(harness.capturedState.swapAsset)
        }

    @Test
    fun aMayaOnlyPreselectedAssetIsNotUsedForASwapIntoZec() =
        runTest {
            val harness = swapVmHarness(preselect = mayaCacao, assets = catalog(nearBtc, mayaCacao))
            harness.collectState(this)

            assertEquals(SwapDirection.SWAP_INTO_ZEC, harness.capturedState.swapDirection)
            assertNull(harness.capturedState.swapAsset)
        }

    @Test
    fun aPreselectedCompositeNearAlsoServesIsUsedForASwapIntoZec() =
        runTest {
            val harness = swapVmHarness(preselect = nearBtc, assets = catalog(compositeBtc, mayaCacao))
            harness.collectState(this)

            assertEquals(SwapDirection.SWAP_INTO_ZEC, harness.capturedState.swapDirection)
            assertEquals(compositeBtc, harness.capturedState.swapAsset)
        }

    /** The preselection resolves only after the user switched to a swap from ZEC, which takes a Maya-only asset. */
    @Test
    fun aMayaOnlyPreselectedAssetIsUsedForASwapFromZec() =
        runTest {
            val preselect = CompletableDeferred<SwapAsset>()
            val harness = swapVmHarness(preselectResult = preselect, assets = catalog(nearBtc, mayaCacao))
            harness.collectState(this)
            harness.onChangeButtonClick()
            assertNull(harness.capturedState.swapAsset)

            preselect.complete(mayaCacao)
            runCurrent()

            assertEquals(SwapDirection.SWAP_FROM_ZEC, harness.capturedState.swapDirection)
            assertEquals(mayaCacao, harness.capturedState.swapAsset)
        }

    @Test
    fun aLateMayaOnlyPreselectionIsNotUsedForASwapIntoZec() =
        runTest {
            val preselect = CompletableDeferred<SwapAsset>()
            val harness = swapVmHarness(preselectResult = preselect, assets = catalog(nearBtc, mayaCacao))
            harness.collectState(this)

            preselect.complete(mayaCacao)
            runCurrent()

            assertEquals(SwapDirection.SWAP_INTO_ZEC, harness.capturedState.swapDirection)
            assertNull(harness.capturedState.swapAsset)
        }

    @Test
    fun aContactOnAChainOnlyMayaServesLeavesNoAssetSelected() =
        runTest {
            val harness =
                swapVmHarness(
                    preselect = nearBtc,
                    assets = catalog(nearBtc, mayaCacao),
                    recipient = contactOnChain("maya")
                )
            harness.collectState(this)

            harness.onAddressBookClick()

            assertNull(harness.capturedState.swapAsset)
        }

    @Test
    fun aContactOnAChainWithOneNearAssetSelectsItDespiteMayaOnlyAssetsThere() =
        runTest {
            val harness =
                swapVmHarness(
                    preselect = nearBtc,
                    assets = catalog(nearBtc, nearEth, mayaOnlyEthToken),
                    recipient = contactOnChain("eth")
                )
            harness.collectState(this)

            harness.onAddressBookClick()

            assertEquals(nearEth, harness.capturedState.swapAsset)
        }

    @Test
    fun aContactOnAChainWithOneCompositeAssetSelectsItDespiteMayaOnlyAssetsThere() =
        runTest {
            val compositeEth = CompositeSwapAsset(listOf(nearEth, mayaEth))
            val harness =
                swapVmHarness(
                    preselect = nearBtc,
                    assets = catalog(nearBtc, compositeEth, mayaOnlyEthToken),
                    recipient = contactOnChain("eth")
                )
            harness.collectState(this)

            harness.onAddressBookClick()

            assertEquals(compositeEth, harness.capturedState.swapAsset)
        }

    /** The NEAR picker returns NEAR's own asset; the form selects the aggregated composite that stands for it. */
    @Test
    fun aNearPickForASwapIntoZecSelectsTheAggregatedComposite() =
        runTest {
            val harness =
                swapVmHarness(preselect = null, assetResult = nearBtc, assets = catalog(compositeBtc, mayaCacao))
            harness.collectState(this)

            harness.onSwapAssetPickerClick()

            coVerify { harness.navigateToSwapAssetPicker(onlyChainTicker = null, provider = SwapProvider.NEAR) }
            assertEquals(compositeBtc, harness.capturedState.swapAsset)
        }

    @Test
    fun aSwapFromZecOpensThePickerOverEveryProvider() =
        runTest {
            val harness =
                swapVmHarness(preselect = null, assetResult = mayaCacao, assets = catalog(nearBtc, mayaCacao))
            harness.collectState(this)
            harness.onChangeButtonClick()

            harness.onSwapAssetPickerClick()

            coVerify(exactly = 1) { harness.navigateToSwapAssetPicker(onlyChainTicker = null, provider = null) }
            coVerify(exactly = 0) { harness.navigateToSwapAssetPicker(any(), SwapProvider.NEAR) }
            assertEquals(mayaCacao, harness.capturedState.swapAsset)
        }

    private fun catalog(vararg assets: SwapAsset) = SwapAssetTestFixture.assetsData(data = assets.toList())

    private fun contactOnChain(chainTicker: String): EnhancedABContact =
        mockk(relaxed = true) { every { blockchain } returns SwapAssetTestFixture.blockchain(chainTicker) }
}
