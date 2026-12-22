package co.electriccoin.zcash.ui.screen.migration.review

import androidx.navigation.NavBackStackEntry
import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.MutableLce
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.usecase.ObservePendingMigrationUseCase
import co.electriccoin.zcash.ui.common.usecase.PendingMigrationException
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibility
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibleException
import co.electriccoin.zcash.ui.common.usecase.SubmitProposalUseCase
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class PendingImmediateMigrationReviewVMTest {
    private val accountUuid = AccountUuid.new(ByteArray(16) { 1 })
    private val keyId = accountUuid.toStorageKeyId()

    private val account =
        mockk<ZodlAccount>(relaxed = true) {
            every { sdkAccount.accountUuid } returns this@PendingImmediateMigrationReviewVMTest.accountUuid
            every { isSpendable } returns true
            every { saplingBalance } returns
                WalletBalance(available = Zatoshi(1_000_000L), changePending = Zatoshi(0L), valuePending = Zatoshi(0L))
        }

    private val router = FakeNavigationRouter()
    private val guard =
        mockk<SaplingMigrationGuard>(relaxed = true) {
            coEvery { requireEligible(keyId) } returns account
        }
    private val pending = mockk<ObservePendingMigrationUseCase>(relaxed = true)
    private val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
    private val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
    private val sdk = mockk<OrchardMigrationSdk>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun orchardEntryWhilePendingOffersOnlyGoBack() =
        runTest {
            coEvery { pending.requireNone(accountUuid) } throws PendingMigrationException()

            assertStillConfirming(vm(sapling = false))

            coVerify(exactly = 0) { sdk.proposeImmediateMigration() }
        }

    @Test
    fun saplingEntryWhilePendingOffersOnlyGoBackWhateverTheGuardRefusedFor() =
        runTest {
            refuseSapling(SaplingMigrationIneligibility.BELOW_MINIMUM)
            coEvery { pending.requireNone(accountUuid) } throws PendingMigrationException()

            assertStillConfirming(vm(sapling = true))

            coVerify(exactly = 0) { sdk.proposeImmediateMigration(any(), any()) }
        }

    @Test
    fun orchardPendingAtConfirmSubmitsNothing() =
        runTest {
            val proposal = saplingProposal()
            coEvery { sdk.proposeImmediateMigration() } returns proposal
            val vm = vm(sapling = false)
            val content = assertNotNull(collectContent(vm))
            coEvery { pending.requireNone(accountUuid) } throws PendingMigrationException()

            content.onConfirm()
            advanceUntilIdle()

            assertStillConfirming(vm)
            assertNull(lceError(vm, "confirmLce"))
        }

    @Test
    fun saplingPendingAtConfirmSubmitsNothing() =
        runTest {
            coEvery { sdk.proposeImmediateMigration(TransactionPool.SAPLING, TransactionPool.IRONWOOD) } returns
                saplingProposal()
            val vm = vm(sapling = true)
            val content = assertNotNull(collectContent(vm))
            refuseSapling(SaplingMigrationIneligibility.MIGRATION_PENDING)
            coEvery { pending.requireNone(accountUuid) } throws PendingMigrationException()

            content.onConfirm()
            advanceUntilIdle()

            assertStillConfirming(vm)
            assertNull(lceError(vm, "confirmLce"))
        }

    @Test
    fun saplingRefusalWithUnknownPendingStateStaysAnOrdinaryError() =
        runTest {
            refuseSapling(SaplingMigrationIneligibility.MIGRATION_PENDING)
            coEvery { pending.requireNone(accountUuid) } throws IllegalStateException("unknown")
            val vm = vm(sapling = true)

            assertNull(collectContent(vm))

            assertNotNull(lceError(vm, "proposeLce"))
        }

    @Test
    fun orchardUnknownPendingStateStaysAnOrdinaryError() =
        runTest {
            coEvery { pending.requireNone(accountUuid) } throws IllegalStateException("unknown")
            val vm = vm(sapling = false)

            assertNull(collectContent(vm))

            assertNotNull(lceError(vm, "proposeLce"))
        }

    private fun refuseSapling(reason: SaplingMigrationIneligibility) {
        coEvery { guard.requireEligible(keyId) } throws SaplingMigrationIneligibleException(reason)
    }

    private fun TestScope.assertStillConfirming(vm: MigrationReviewVM) {
        val content = assertNotNull(collectContent(vm))
        val stillConfirming = assertNotNull(content.stillConfirming)
        assertIs<BackNavigation.BackHandler>(content.back)
        content.onConfirm()
        advanceUntilIdle()
        stillConfirming.onGoBack()
        assertEquals(1, router.backCount)
        assertEquals(0, router.backToRootCount)
        verify(exactly = 0) { guard.stepAside(any(), any()) }
        verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
        coVerify(exactly = 0) { submitProposal() }
    }

    private fun TestScope.collectContent(vm: MigrationReviewVM): MigrationReviewState? {
        val job = launch { vm.state.collect {} }
        advanceUntilIdle()
        return vm.state.value.content
            .also { job.cancel() }
    }

    private fun lceError(vm: MigrationReviewVM, field: String) =
        (
            MigrationReviewVM::class.java
                .getDeclaredField(field)
                .apply { isAccessible = true }
                .get(vm) as MutableLce<*>
        ).state.value.error

    private fun vm(sapling: Boolean) =
        MigrationReviewVM(
            args =
                MigrationReviewArgs(
                    mode = MigrationMode.IMMEDIATE,
                    saplingAccountKeyId = keyId.takeIf { sapling },
                ),
            getOrchardMigrationSdk = mockk { coEvery { this@mockk(keyId) } returns sdk },
            pendingMigrationScheduleRepository = mockk(relaxed = true),
            restartMigrationScheduleRepository = mockk(relaxed = true),
            finalizeMigrationSchedule = mockk(relaxed = true),
            navigationRouter = router,
            exchangeRateRepository =
                mockk<ExchangeRateRepository>(relaxed = true) {
                    every { state } returns MutableStateFlow(ExchangeRateState.OptedOut)
                },
            getSelectedWalletAccount =
                mockk {
                    coEvery { this@mockk() } returns account
                    every { observe() } returns flowOf(account)
                },
            getOrchardBalance = mockk { coEvery { this@mockk() } returns Zatoshi(1_000_000L) },
            errorStateMapper = mockk(relaxed = true),
            zashiSpendingKeyDataSource = mockk(relaxed = true),
            biometricRepository = mockk(relaxed = true),
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = mockk(relaxed = true),
            submitProposal = submitProposal,
            synchronizerProvider = mockk(relaxed = true),
            saplingGuard = guard,
            observePendingMigration = pending,
            isImmediateMigrationTorRequired = mockk { coEvery { this@mockk(keyId) } returns false },
        )

    private class FakeNavigationRouter : NavigationRouter {
        var backCount = 0
        var backToRootCount = 0

        override fun forward(vararg routes: Any) = Unit

        override fun replace(vararg routes: Any) = Unit

        override fun replaceAll(vararg routes: Any) = Unit

        override fun replaceFrom(route: KClass<*>, vararg routes: Any) = Unit

        override fun back() {
            backCount++
        }

        override fun backTo(route: KClass<*>) = Unit

        override fun backToAndForward(route: KClass<*>, vararg routes: Any) = Unit

        override fun custom(block: (NavBackStackEntry?) -> NavigationCommand?) = Unit

        override fun backToRoot() {
            backToRootCount++
        }

        override fun observePipeline(): Flow<BaseNavigationCommand> = emptyFlow()

        override fun onBackStackChanged(routes: List<String?>) = Unit

        override fun observeRoutesLeftBackStack(): Flow<Set<String>> = emptyFlow()
    }
}
