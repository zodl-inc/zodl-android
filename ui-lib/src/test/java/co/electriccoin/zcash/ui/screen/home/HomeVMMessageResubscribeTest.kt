package co.electriccoin.zcash.ui.screen.home

import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.provider.ShieldFundsInfoProvider
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.usecase.GetHomeMessageUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.screen.home.shieldfunds.ShieldFundsMessageState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Home stops collecting while another screen covers it. Coming back must not drop a banner that is
 * still current while the shield funds preference is being read again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeVMMessageResubscribeTest {
    private val message = MutableStateFlow<HomeMessageData?>(HomeMessageData.ShieldFunds(Zatoshi(100_000L)))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aStableMessageNeverDropsOutOnResubscribe() =
        runTest {
            val vm = vm()
            leaveHomeAfterTheMessageIsShown(vm)

            val emissions = mutableListOf<HomeState?>()
            collect(vm, emissions)
            advanceUntilIdle()

            assertTrue(emissions.isNotEmpty())
            emissions.forEach { assertIs<ShieldFundsMessageState>(it?.message) }
        }

    @Test
    fun aMessageRemovedWhileAwayIsStillRemoved() =
        runTest {
            val vm = vm()
            leaveHomeAfterTheMessageIsShown(vm)

            message.value = null
            collect(vm)
            advanceUntilIdle()

            assertNull(vm.state.value?.message)
        }

    private fun TestScope.leaveHomeAfterTheMessageIsShown(vm: HomeVM) {
        val job = collect(vm)
        advanceUntilIdle()
        assertIs<ShieldFundsMessageState>(vm.state.value?.message)

        job.cancel()
        advanceTimeBy(ANDROID_STATE_FLOW_TIMEOUT + 1.seconds)
    }

    private fun TestScope.collect(
        vm: HomeVM,
        emissions: MutableList<HomeState?> = mutableListOf()
    ): Job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { emissions += it } }

    private fun vm() =
        HomeVM(
            getHomeMessage =
                mockk<GetHomeMessageUseCase> {
                    every { observe() } returns message
                },
            shieldFundsInfoProvider =
                mockk<ShieldFundsInfoProvider> {
                    // Like the encrypted preference, the value is not available at once.
                    every { observe() } returns
                        flow {
                            delay(50.milliseconds)
                            emit(true)
                        }
                },
            isRestoreSuccessDialogVisible = mockk(relaxed = true),
            navigationRouter = mockk(relaxed = true),
            shieldFundsFromMessage = mockk(relaxed = true),
            navigateToError = mockk(relaxed = true),
            navigateToReceive = mockk(relaxed = true),
            navigateToSend = mockk(relaxed = true),
            navigateToNearPay = mockk(relaxed = true),
            navigateToSwap = mockk(relaxed = true),
            navigateToVoting = mockk(relaxed = true),
            votingHomeHooks = mockk(relaxed = true),
            migrationHomeMessageSource = mockk(relaxed = true),
            tpqMigrationEntry = mockk(relaxed = true),
            homeMessageMapper = HomeMessageMapper(),
            walletSnapshotDataSource =
                mockk<WalletSnapshotDataSource> {
                    every { observe() } returns MutableStateFlow(null)
                },
            getSelectedWalletAccount =
                mockk<GetSelectedWalletAccountUseCase> {
                    every { observe() } returns MutableStateFlow(null)
                },
        )
}
