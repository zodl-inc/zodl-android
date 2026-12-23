package co.electriccoin.zcash.ui.screen.home.shieldfunds

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.ShieldFundsInfoProvider
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.usecase.GetIsWalletSyncingUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.ShieldFundsUseCase
import co.electriccoin.zcash.ui.screen.home.HomeMessageMapper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The SDK refuses to shield while the wallet is behind the chain tip (MOB-3042), so the Home shield banner and the
 * sheet it opens keep Shield disabled while the wallet syncs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShieldWaitsForSyncTest {
    private val snapshot = MutableStateFlow<WalletSnapshot?>(snapshot(Synchronizer.Status.SYNCED))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theBannerButtonFollowsTheMessage() {
        val mapper = HomeMessageMapper()
        val synced = mapper.createState(HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = true), true, {}, {})
        val syncing = mapper.createState(HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = false), true, {}, {})

        assertTrue(synced.isButtonEnabled)
        assertFalse(syncing.isButtonEnabled)
    }

    @Test
    fun theInfoSheetShieldWaitsForTheSync() =
        runTest {
            val vm =
                ShieldFundsInfoVM(
                    getSelectedWalletAccount =
                        mockk<GetSelectedWalletAccountUseCase> {
                            every { observe() } returns MutableStateFlow(mockk<WalletAccount>(relaxed = true))
                        },
                    shieldFundsInfoProvider =
                        mockk<ShieldFundsInfoProvider> { every { observe() } returns flowOf(true) },
                    navigationRouter = mockk<NavigationRouter>(relaxed = true),
                    shieldFunds = mockk<ShieldFundsUseCase>(relaxed = true),
                    getIsWalletSyncing =
                        GetIsWalletSyncingUseCase(
                            mockk<WalletSnapshotDataSource> { every { observe() } returns snapshot }
                        ),
                )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

            assertTrue(checkNotNull(vm.state.value).primaryButton.isEnabled)

            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            assertFalse(checkNotNull(vm.state.value).primaryButton.isEnabled)

            snapshot.value = snapshot(Synchronizer.Status.SYNCED)
            assertTrue(checkNotNull(vm.state.value).primaryButton.isEnabled)
        }

    private fun snapshot(status: Synchronizer.Status): WalletSnapshot =
        mockk { every { this@mockk.status } returns status }

    private companion object {
        val AMOUNT = Zatoshi(500_000)
    }
}
