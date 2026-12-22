package co.electriccoin.zcash.ui.screen.migration.setup

import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationGateInfoUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationPrivacyOrReviewDestinationUseCase
import co.electriccoin.zcash.ui.common.usecase.GetOrchardBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Sapling entry offers only the single immediate transfer and re-checks the guard on open and on continue. */
@OptIn(ExperimentalCoroutinesApi::class)
class MigrationSetupVMSaplingTest {
    private val key = "account-key"
    private val saplingAvailable = Zatoshi(250_000_000L)
    private val account =
        mockk<ZodlAccount>(relaxed = true) {
            every { saplingBalance } returns
                mockk<WalletBalance>(relaxed = true) {
                    every { available } returns saplingAvailable
                }
        }
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val getOrchardBalance = mockk<GetOrchardBalanceUseCase>(relaxed = true)
    private val getGateInfo = mockk<GetMigrationGateInfoUseCase>(relaxed = true)
    private val destination =
        mockk<GetMigrationPrivacyOrReviewDestinationUseCase> {
            coEvery { this@mockk(MigrationMode.IMMEDIATE, key) } returns
                MigrationPrivacyArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key)
        }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm(guard: SaplingMigrationGuard) =
        MigrationSetupVM(
            getSelectedWalletAccount =
                mockk<GetSelectedWalletAccountUseCase> {
                    coEvery { this@mockk() } returns account
                    every { observe() } returns MutableStateFlow(account)
                },
            getOrchardBalance = getOrchardBalance,
            exchangeRateRepository =
                mockk<ExchangeRateRepository>(relaxed = true) {
                    every { state } returns MutableStateFlow(ExchangeRateState.OptIn)
                },
            navigationRouter = router,
            errorStateMapper =
                ErrorMapperUseCase(sendEmail = mockk(relaxed = true), viewOnlyContent = mockk(relaxed = true)),
            getMigrationPrivacyOrReviewDestination = destination,
            getMigrationGateInfo = getGateInfo,
            migrationUpgradeNotice = mockk(relaxed = true),
            saplingGuard = guard,
            saplingAccountKeyId = key,
        )

    private fun eligibleGuard() =
        mockk<SaplingMigrationGuard> {
            coEvery { requireEligible(key) } returns account
        }

    @Test
    fun showsTheSaplingBalanceWithOnlyTheImmediateOptionSelectable() =
        runTest {
            val vm = vm(eligibleGuard())
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            val content = assertNotNull(vm.state.value.content)
            assertEquals(stringRes(saplingAvailable), content.orchardBalance)
            assertTrue(content.isSapling)
            assertEquals(MigrationMode.IMMEDIATE, content.mode)
            assertEquals(
                MigrationSetupGate.ScheduledPaused(stringRes(R.string.migrationSetup_saplingAutomaticUnavailable)),
                content.gate,
            )
            coVerify(exactly = 0) { getOrchardBalance() }
            coVerify(exactly = 0) { getGateInfo() }
        }

    @Test
    fun theScheduledOptionCannotBePicked() =
        runTest {
            val vm = vm(eligibleGuard())
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            vm.state.value.content!!
                .onModeChange(MigrationMode.AUTOMATIC)

            assertEquals(
                MigrationMode.IMMEDIATE,
                vm.state.value.content
                    ?.mode
            )
        }

    @Test
    fun continueReChecksTheGuardAndCarriesTheAccountKeyForward() =
        runTest {
            val guard = eligibleGuard()
            val vm = vm(guard)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            vm.state.value.content!!
                .onConfirm()

            coVerify(exactly = 2) { guard.requireEligible(key) }
            coVerify(exactly = 1) { destination(MigrationMode.IMMEDIATE, key) }
            verify(exactly = 1) {
                router.forward(MigrationPrivacyArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key))
            }
        }

    @Test
    fun aStaleEntryLeavesTheScreenOnOpen() =
        runTest {
            val guard =
                mockk<SaplingMigrationGuard> {
                    coEvery { requireEligible(key) } throws IllegalStateException("not eligible")
                }
            val vm = vm(guard)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            assertNull(vm.state.value.content)
            verify(exactly = 1) { router.back() }
        }

    @Test
    fun anEntryThatWentStaleLeavesOnContinueInsteadOfReachingTheReview() =
        runTest {
            var calls = 0
            val guard =
                mockk<SaplingMigrationGuard> {
                    coEvery { requireEligible(key) } answers {
                        calls++
                        if (calls == 1) account else error("run already active")
                    }
                }
            val vm = vm(guard)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            vm.state.value.content!!
                .onConfirm()

            verify(exactly = 1) { router.back() }
            verify(exactly = 0) { router.forward(*anyVararg()) }
            coVerify(exactly = 0) { destination(any(), any()) }
        }
}
