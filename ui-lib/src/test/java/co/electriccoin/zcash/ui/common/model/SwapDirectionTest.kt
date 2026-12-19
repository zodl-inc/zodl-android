package co.electriccoin.zcash.ui.common.model

import co.electriccoin.zcash.ui.common.datasource.SwapkitTestFixture
import co.electriccoin.zcash.ui.common.model.SwapDirection.SWAP_FROM_ZEC
import co.electriccoin.zcash.ui.common.model.SwapDirection.SWAP_INTO_ZEC
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every provider sells ZEC, but only NEAR buys it: a swap from ZEC accepts any asset, a swap into ZEC only one NEAR
 * serves, alone or as a sub-asset of a composite.
 */
class SwapDirectionTest {
    private val nearBtc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val mayaBtc = SwapkitTestFixture.swapkitAsset(tokenTicker = "btc", assetId = "BTC.BTC")
    private val mayaCacao =
        SwapkitTestFixture.swapkitAsset(tokenTicker = "cacao", assetId = "MAYA.CACAO", chainTicker = "maya")
    private val flashnetBtc =
        SwapkitTestFixture.swapkitAsset(tokenTicker = "btc", assetId = "BTC.BTC", provider = SwapProvider.FLASHNET)

    @Test
    fun aSwapFromZecAcceptsANearOnlyAsset() {
        assertTrue(SWAP_FROM_ZEC.canSwap(nearBtc))
        assertTrue(SWAP_FROM_ZEC.canSwap(CompositeSwapAsset(listOf(nearBtc))))
    }

    @Test
    fun aSwapFromZecAcceptsAMayaOnlyAsset() {
        assertTrue(SWAP_FROM_ZEC.canSwap(mayaCacao))
        assertTrue(SWAP_FROM_ZEC.canSwap(CompositeSwapAsset(listOf(mayaCacao))))
    }

    @Test
    fun aSwapFromZecAcceptsACompositeAsset() {
        assertTrue(SWAP_FROM_ZEC.canSwap(CompositeSwapAsset(listOf(nearBtc, mayaBtc))))
    }

    @Test
    fun aSwapIntoZecAcceptsANearOnlyAsset() {
        assertTrue(SWAP_INTO_ZEC.canSwap(nearBtc))
        assertTrue(SWAP_INTO_ZEC.canSwap(CompositeSwapAsset(listOf(nearBtc))))
    }

    @Test
    fun aSwapIntoZecAcceptsACompositeWithANearSubAsset() {
        assertTrue(SWAP_INTO_ZEC.canSwap(CompositeSwapAsset(listOf(nearBtc, mayaBtc))))
        assertTrue(SWAP_INTO_ZEC.canSwap(CompositeSwapAsset(listOf(mayaBtc, nearBtc))))
    }

    @Test
    fun aSwapIntoZecRejectsAMayaOnlyAsset() {
        assertFalse(SWAP_INTO_ZEC.canSwap(mayaCacao))
        assertFalse(SWAP_INTO_ZEC.canSwap(CompositeSwapAsset(listOf(mayaCacao))))
    }

    @Test
    fun aSwapIntoZecRejectsAnAssetOnlySellZecProvidersServe() {
        assertFalse(SWAP_INTO_ZEC.canSwap(flashnetBtc))
        assertFalse(SWAP_INTO_ZEC.canSwap(CompositeSwapAsset(listOf(mayaBtc, flashnetBtc))))
    }

    @Test
    fun eachDirectionMapsToItsSwapMode() {
        assertEquals(SwapMode.EXACT_INPUT, SWAP_FROM_ZEC.toSwapMode())
        assertEquals(SwapMode.FLEX_INPUT, SWAP_INTO_ZEC.toSwapMode())
    }
}
