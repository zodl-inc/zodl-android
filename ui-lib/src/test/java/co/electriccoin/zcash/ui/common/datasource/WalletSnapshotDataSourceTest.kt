package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.seconds

/**
 * MOB-2338: a new status that overtakes the new chain tip freshness must not form a snapshot with the old one. The
 * freshness here has already turned stale, while its collector has only ever received the old value.
 */
class WalletSnapshotDataSourceTest {
    @Test
    fun `a status that arrives before the freshness flow still gets the current freshness`() =
        runBlocking {
            val overtakenFreshness =
                mockk<StateFlow<Boolean>> {
                    every { value } returns false
                    coEvery { collect(any()) } coAnswers {
                        firstArg<FlowCollector<Boolean>>().emit(true)
                        awaitCancellation()
                    }
                }
            val current =
                mockk<Synchronizer> {
                    every { status } returns MutableStateFlow(Synchronizer.Status.SYNCING)
                    every { isChainTipFresh } returns overtakenFreshness
                    every { progress } returns MutableStateFlow(PercentDecimal.ZERO_PERCENT)
                    every { areFundsSpendable } returns MutableStateFlow(true)
                }
            val dataSource =
                WalletSnapshotDataSourceImpl(
                    synchronizerProvider =
                        mockk {
                            every { synchronizer } returns MutableStateFlow(current)
                            every { error } returns MutableStateFlow(null)
                        },
                    walletRestoringStateProvider =
                        mockk { every { observe() } returns MutableStateFlow(WalletRestoringState.SYNCING) },
                    persistableWalletProvider =
                        mockk { every { persistableWallet } returns MutableStateFlow(mockk()) },
                )

            val snapshot = withTimeout(30.seconds) { dataSource.observe().filterNotNull().first() }

            assertFalse(snapshot.isChainTipFresh)
        }
}
