package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.ZcashNetwork
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.tpqmigration.TPQ_MIGRATION_ENABLED
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals

class GetIsTPQAvailableUseCaseTest {
    private val activation = BlockHeight.new(3_600_000L)

    @Test
    fun nu8IsNotReachedWhileTheActivationHeightIsNotScheduled() {
        assertEquals(false, isNu8Reached(activationHeight = null, tip = BlockHeight.new(9_999_999L)))
    }

    @Test
    fun nu8IsNotReachedWhileTheChainTipIsUnknown() {
        assertEquals(false, isNu8Reached(activationHeight = activation, tip = null))
    }

    @Test
    fun nu8IsReachedFromTheActivationHeightOn() {
        assertEquals(false, isNu8Reached(activation, BlockHeight.new(3_599_999L)))
        assertEquals(true, isNu8Reached(activation, activation))
        assertEquals(true, isNu8Reached(activation, BlockHeight.new(3_600_001L)))
    }

    @Test
    fun aMainnetSynchronizerHasTPQOnceNu8IsReached() =
        runTest {
            assumeTrue(TPQ_MIGRATION_ENABLED)
            assertEquals(true, useCaseOn(mainnet(), tip = MAINNET_NU8).observe().first())
        }

    @Test
    fun aMainnetSynchronizerHasNoTPQBeforeNu8() =
        runTest {
            assumeTrue(TPQ_MIGRATION_ENABLED)
            val beforeNu8 = BlockHeight.new(MAINNET_NU8.value - 1)

            assertEquals(false, useCaseOn(mainnet(), tip = beforeNu8).observe().first())
        }

    @Test
    fun aTestnetSynchronizerWithoutAChainTipHasNoTPQ() =
        runTest {
            assumeTrue(TPQ_MIGRATION_ENABLED)
            assertEquals(false, useCaseOn(ZcashNetwork.Testnet).observe().first())
        }

    @Test
    fun theWalletsScannedHeightKeepsTPQAvailableWhileTheServerIsUnreachable() =
        runTest {
            assumeTrue(TPQ_MIGRATION_ENABLED)
            assertEquals(true, useCaseOn(mainnet(), tip = null, scanned = MAINNET_NU8).observe().first())
        }

    @Test
    fun theHigherOfTheScannedHeightAndTheNetworkTipDecides() =
        runTest {
            assumeTrue(TPQ_MIGRATION_ENABLED)
            val beforeNu8 = BlockHeight.new(MAINNET_NU8.value - 1)

            assertEquals(true, useCaseOn(mainnet(), tip = MAINNET_NU8, scanned = beforeNu8).observe().first())
            assertEquals(false, useCaseOn(mainnet(), tip = beforeNu8, scanned = beforeNu8).observe().first())
        }

    @Test
    fun noSynchronizerMeansNoTPQ() =
        runTest {
            assertEquals(false, useCaseOn(null).observe().first())
        }

    /** A mainnet whose NU8 height is known, as the native library that supplies it is not loaded in unit tests. */
    private fun mainnet(): ZcashNetwork =
        mockk {
            every { nu8ActivationHeight } returns MAINNET_NU8
            every { isMainnet() } returns true
        }

    /**
     * A use case whose synchronizer runs on [network] with the server's [tip] and the wallet's [scanned] height; null
     * means no synchronizer exists yet.
     */
    private fun useCaseOn(
        network: ZcashNetwork?,
        tip: BlockHeight? = null,
        scanned: BlockHeight? = null,
    ): GetIsTPQAvailableUseCase {
        val synchronizer =
            network?.let {
                mockk<Synchronizer> {
                    every { this@mockk.network } returns it
                    every { networkHeight } returns MutableStateFlow(tip)
                    every { fullyScannedHeight } returns MutableStateFlow(scanned)
                }
            }
        val provider =
            mockk<SynchronizerProvider> { every { this@mockk.synchronizer } returns MutableStateFlow(synchronizer) }
        return GetIsTPQAvailableUseCase(provider)
    }

    private companion object {
        val MAINNET_NU8: BlockHeight = BlockHeight.new(3_685_000L)
    }
}
