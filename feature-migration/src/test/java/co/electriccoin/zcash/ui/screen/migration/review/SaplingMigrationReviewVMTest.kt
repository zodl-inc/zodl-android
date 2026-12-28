package co.electriccoin.zcash.ui.screen.migration.review

import androidx.navigation.NavBackStackEntry
import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.MutableLce
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.usecase.GetOrchardBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetOrchardMigrationSdkUseCase
import co.electriccoin.zcash.ui.common.usecase.IsImmediateMigrationTorRequiredUseCase
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibility
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibleException
import co.electriccoin.zcash.ui.common.usecase.SubmitProposalUseCase
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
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
class SaplingMigrationReviewVMTest {
    private val keyId = "sapling-account"

    private val initialSaplingBalance =
        WalletBalance(
            available = Zatoshi(1_000_000L),
            changePending = Zatoshi(0L),
            valuePending = Zatoshi(40_000L),
        )

    private val account =
        mockk<ZodlAccount>(relaxed = true) {
            every { saplingBalance } returns initialSaplingBalance
        }

    private val router = FakeNavigationRouter()
    private val guard =
        mockk<SaplingMigrationGuard>(relaxed = true) {
            coEvery { requireMovable(keyId) } returns account
        }
    private val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
    private val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
    private val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
    private val getOrchardBalance = mockk<GetOrchardBalanceUseCase>(relaxed = true)
    private val globalTor = mockk<IsTorEnabledStorageProvider> { coEvery { getStored() } returns null }
    private val migrationTor =
        mockk<IsMigrationTorEnabledStorageProvider> { coEvery { this@mockk.get(keyId) } returns false }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadChecksTheAccountThenShowsOneSaplingToIronwoodProposalWithFeeAndRemaining() =
        runTest {
            val proposal = saplingProposal()
            val sdk = sdkProposing(proposal)
            val vm = vm(sdk)

            val content = collectContent(vm)

            coVerifyOrder {
                guard.requireMovable(keyId)
                sdk.proposeImmediateMigration(source = TransactionPool.SAPLING, destination = TransactionPool.IRONWOOD)
            }
            coVerify(exactly = 1) { sdk.proposeImmediateMigration(any(), any()) }
            coVerify(exactly = 0) { sdk.proposeImmediateMigration() }
            coVerify(exactly = 0) { getOrchardBalance() }
            assertNotNull(content)
            assertEquals(MigrationMode.IMMEDIATE, content.mode)
            assertEquals(stringResOf(Zatoshi(990_000L)), content.totalAmount)
            assertEquals(stringResOf(Zatoshi(10_000L)), content.fee)
            val ready = assertIs<MigrationSaplingReviewState.Ready>(content.sapling)
            // The 40k still pending stays in Sapling and is shown.
            assertEquals(stringResOf(Zatoshi(40_000L)), ready.remaining)
        }

    @Test
    fun nothingRemainingHidesTheRemainingRow() =
        runTest {
            every { account.saplingBalance } returns
                WalletBalance(available = Zatoshi(1_000_000L), changePending = Zatoshi(0L), valuePending = Zatoshi(0L))
            val vm = vm(sdkProposing(saplingProposal()))

            val ready = assertIs<MigrationSaplingReviewState.Ready>(collectContent(vm)?.sapling)

            assertNull(ready.remaining)
        }

    @Test
    fun confirmRechecksTheAccountAndAdoptsTheProposalIntoTheSoftwareSendPipeline() =
        runTest {
            val proposal = saplingProposal()
            val vm = vm(sdkProposing(proposal))
            val content = assertNotNull(collectContent(vm))

            content.onConfirm()
            advanceUntilIdle()

            coVerify(exactly = 2) { guard.requireMovable(keyId) }
            coVerifyOrder {
                guard.requireMovable(keyId)
                zashiProposalRepository.setMigrationSweepProposal(proposal, Zatoshi(990_000L))
                submitProposal()
            }
            verify(exactly = 0) { keystoneProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { keystoneProposalRepository.createPCZTFromProposal() }
            assertEquals(emptyList(), router.forwardedRoutes)
        }

    /** The review asks for an offer or a leftover; the check for an offer alone would refuse the latter. */
    @Test
    fun aLeftoverIsProposedAndConfirmed() =
        runTest {
            every { account.saplingBalance } returns saplingBalance(available = 500_000L, valuePending = 0L)
            coEvery { guard.requireEligible(keyId) } throws
                SaplingMigrationIneligibleException(SaplingMigrationIneligibility.BELOW_MINIMUM)
            val sdk = sdkProposing(saplingProposal(drawn = 500_000L, payment = 490_000L))
            val content = assertNotNull(collectContent(vm(sdk)))

            content.onConfirm()
            advanceUntilIdle()

            coVerify(exactly = 2) { guard.requireMovable(keyId) }
            coVerify(exactly = 1) { submitProposal() }
            coVerify(exactly = 0) { sdk.lockRemainingBalance(any()) }
            coVerify(exactly = 0) { sdk.unlockRemainingBalance(any()) }
        }

    @Test
    fun doubleTappedConfirmSubmitsOnce() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal()))
            val content = assertNotNull(collectContent(vm))

            content.onConfirm()
            content.onConfirm()
            advanceUntilIdle()

            coVerify(exactly = 1) { submitProposal() }
        }

    @Test
    fun confirmIsRefusedWhenTheAccountIsNoLongerEligible() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal()))
            val content = assertNotNull(collectContent(vm))
            coEvery { guard.requireMovable(keyId) } throws IllegalStateException("not eligible")

            content.onConfirm()
            advanceUntilIdle()

            assertNotNull(lceError(vm, "confirmLce"))
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun ineligibleAccountOnLoadIsAnErrorAndProposesNothing() =
        runTest {
            coEvery { guard.requireMovable(keyId) } throws IllegalStateException("not eligible")
            val sdk = sdkProposing(saplingProposal())
            val vm = vm(sdk)

            collectContent(vm)

            assertNotNull(lceError(vm, "proposeLce"))
            coVerify(exactly = 0) { sdk.proposeImmediateMigration(any(), any()) }
        }

    @Test
    fun proposalTooLargeShowsTooManyNotesWhoseGoBackStepsAsideAndExitsHome() =
        runTest {
            val sdk =
                mockk<OrchardMigrationSdk>(relaxed = true) {
                    coEvery { proposeImmediateMigration(any(), any()) } throws
                        TransactionEncoderException.ProposalTooLargeException(RuntimeException("too many notes"))
                }
            val vm = vm(sdk)

            val content = assertNotNull(collectContent(vm))
            val tooMany = assertIs<MigrationSaplingReviewState.TooManyNotes>(content.sapling)
            tooMany.onGoBack()

            verify(exactly = 1) { guard.stepAside(keyId, 1_000_000L) }
            assertEquals(1, router.backToRootCount)
            coVerify(exactly = 1) { sdk.proposeImmediateMigration(any(), any()) }
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun backOnTooManyNotesStepsAsideAndExitsHomeLikeGoBack() =
        runTest {
            val sdk =
                mockk<OrchardMigrationSdk>(relaxed = true) {
                    coEvery { proposeImmediateMigration(any(), any()) } throws
                        TransactionEncoderException.ProposalTooLargeException(RuntimeException("too many notes"))
                }

            val content = assertNotNull(collectContent(vm(sdk)))
            assertIs<BackNavigation.BackHandler>(content.back).onBack()

            verify(exactly = 1) { guard.stepAside(keyId, 1_000_000L) }
            assertEquals(1, router.backToRootCount)
            assertEquals(emptyList(), router.forwardedRoutes)
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun reEnteringWithAResidueThatIsTooLargeOffersOnlyGoBackAndSendsNothing() =
        runTest {
            val sdk = sdkProposing(saplingProposal())
            assertNotNull(collectContent(vm(sdk)))
            every { account.saplingBalance } returns saplingBalance(available = 3_000_000L, valuePending = 0L)
            coEvery { sdk.proposeImmediateMigration(any(), any()) } throws
                TransactionEncoderException.ProposalTooLargeException(RuntimeException("too many notes"))

            val content = assertNotNull(collectContent(vm(sdk)))
            content.onConfirm()
            advanceUntilIdle()

            val tooMany = assertIs<MigrationSaplingReviewState.TooManyNotes>(content.sapling)
            assertNull(content.fee)
            assertEquals(emptyList(), content.transfers)
            assertIs<BackNavigation.BackHandler>(content.back)
            tooMany.onGoBack()
            verify(exactly = 1) { guard.stepAside(keyId, 3_000_000L) }
            assertEquals(1, router.backToRootCount)
            assertEquals(emptyList(), router.forwardedRoutes)
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun otherProposalFailureIsAnOrdinaryErrorNotTooManyNotes() =
        runTest {
            val sdk =
                mockk<OrchardMigrationSdk>(relaxed = true) {
                    coEvery { proposeImmediateMigration(any(), any()) } throws RuntimeException("boom")
                }
            val vm = vm(sdk)

            collectContent(vm)

            assertNotNull(lceError(vm, "proposeLce"))
            verify(exactly = 0) { guard.stepAside(any(), any()) }
        }

    @Test
    fun invalidProposalIsAnErrorAndNeverOffersConfirm() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal(otherPool = TransactionPool.ORCHARD)))

            collectContent(vm)

            assertNotNull(lceError(vm, "proposeLce"))
        }

    @Test
    fun proposeUsesTheReviewedAccountsSdkNotTheSelectedOne() =
        runTest {
            val sdk = sdkProposing(saplingProposal())
            val useCase = sdkUseCase(sdk)
            val vm = vm(sdk, useCase)

            assertNotNull(collectContent(vm))

            coVerify(exactly = 1) { useCase(keyId) }
            coVerify(exactly = 0) { useCase() }
        }

    @Test
    fun missingAccountOnLoadFailsClosedAndProposesNothing() =
        runTest {
            val vm = vm(sdk = null)

            val content = collectContent(vm)

            assertNull(content)
            assertNotNull(lceError(vm, "proposeLce"))
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun confirmIsRefusedWhenTheSpendableBalanceIncreasedSinceReview() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal()))
            val content = assertNotNull(collectContent(vm))
            every { account.saplingBalance } returns
                saplingBalance(available = 2_000_000L, valuePending = 40_000L)

            content.onConfirm()
            advanceUntilIdle()

            assertNotNull(lceError(vm, "confirmLce"))
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun confirmIsRefusedWhenTheSpendableBalanceDecreasedSinceReview() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal()))
            val content = assertNotNull(collectContent(vm))
            every { account.saplingBalance } returns
                saplingBalance(available = 500_000L, valuePending = 40_000L)

            content.onConfirm()
            advanceUntilIdle()

            assertNotNull(lceError(vm, "confirmLce"))
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun confirmIsRefusedWhenTheRemainingSaplingValueChangedSinceReview() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal()))
            val content = assertNotNull(collectContent(vm))
            every { account.saplingBalance } returns
                saplingBalance(available = 1_000_000L, valuePending = 90_000L)

            content.onConfirm()
            advanceUntilIdle()

            assertNotNull(lceError(vm, "confirmLce"))
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun confirmIsRefusedWhenTheSaplingBalanceIsNoLongerLoaded() =
        runTest {
            val vm = vm(sdkProposing(saplingProposal()))
            val content = assertNotNull(collectContent(vm))
            every { account.saplingBalance } returns null

            content.onConfirm()
            advanceUntilIdle()

            assertNotNull(lceError(vm, "confirmLce"))
            verify(exactly = 0) { zashiProposalRepository.setMigrationSweepProposal(any(), any()) }
            coVerify(exactly = 0) { submitProposal() }
        }

    @Test
    fun accountMigrationTorChoiceRequiresTor() = assertTorRequirement(global = null, migration = true, required = true)

    @Test
    fun globalTorRequiresTorEvenWhenTheMigrationChoiceIsOff() =
        assertTorRequirement(global = true, migration = false, required = true)

    @Test
    fun bothTorChoicesOffKeepTheOrdinaryRouting() =
        assertTorRequirement(global = false, migration = false, required = false)

    @Test
    fun unreadableTorChoiceProposesNothing() =
        runTest {
            coEvery { migrationTor.get(keyId) } throws IllegalStateException("storage")
            val sdk = sdkProposing(saplingProposal())
            val vm = vm(sdk)

            collectContent(vm)

            assertNotNull(lceError(vm, "proposeLce"))
            coVerify(exactly = 0) { sdk.proposeImmediateMigration(any(), any()) }
            coVerify(exactly = 0) { sdk.proposeImmediateMigration(any(), any(), any()) }
        }

    private fun assertTorRequirement(
        global: Boolean?,
        migration: Boolean,
        required: Boolean
    ) = runTest {
        coEvery { globalTor.getStored() } returns global
        coEvery { migrationTor.get(keyId) } returns migration
        val proposal = saplingProposal()
        val sdk = sdkProposing(proposal)
        coEvery {
            sdk.proposeImmediateMigration(TransactionPool.SAPLING, TransactionPool.IRONWOOD, true)
        } returns proposal

        assertNotNull(collectContent(vm(sdk)))

        coVerify(exactly = if (required) 1 else 0) {
            sdk.proposeImmediateMigration(TransactionPool.SAPLING, TransactionPool.IRONWOOD, true)
        }
        coVerify(exactly = if (required) 0 else 1) {
            sdk.proposeImmediateMigration(TransactionPool.SAPLING, TransactionPool.IRONWOOD)
        }
    }

    private fun TestScope.collectContent(vm: MigrationReviewVM): MigrationReviewState? {
        val job = launch { vm.state.collect {} }
        advanceUntilIdle()
        return vm.state.value.content
            .also { job.cancel() }
    }

    private fun saplingBalance(available: Long, valuePending: Long) =
        WalletBalance(
            available = Zatoshi(available),
            changePending = Zatoshi(0L),
            valuePending = Zatoshi(valuePending),
        )

    private fun sdkProposing(proposal: Proposal) =
        mockk<OrchardMigrationSdk>(relaxed = true) {
            coEvery {
                proposeImmediateMigration(source = TransactionPool.SAPLING, destination = TransactionPool.IRONWOOD)
            } returns proposal
        }

    private fun lceError(vm: MigrationReviewVM, field: String) =
        (
            MigrationReviewVM::class.java
                .getDeclaredField(field)
                .apply { isAccessible = true }
                .get(vm) as MutableLce<*>
        ).state.value.error

    private fun stringResOf(zatoshi: Zatoshi) =
        co.electriccoin.zcash.ui.design.util
            .stringRes(zatoshi)

    private fun sdkUseCase(sdk: OrchardMigrationSdk?) =
        mockk<GetOrchardMigrationSdkUseCase> {
            coEvery { this@mockk(keyId) } returns sdk
        }

    private fun vm(
        sdk: OrchardMigrationSdk?,
        getOrchardMigrationSdk: GetOrchardMigrationSdkUseCase = sdkUseCase(sdk),
    ) =
        MigrationReviewVM(
            args = MigrationReviewArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = keyId),
            getOrchardMigrationSdk = getOrchardMigrationSdk,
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
            getOrchardBalance = getOrchardBalance,
            errorStateMapper = mockk(relaxed = true),
            zashiSpendingKeyDataSource = mockk(relaxed = true),
            biometricRepository = mockk(relaxed = true),
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = keystoneProposalRepository,
            submitProposal = submitProposal,
            synchronizerProvider = mockk(relaxed = true),
            saplingGuard = guard,
            observePendingMigration = mockk(relaxed = true),
            isImmediateMigrationTorRequired = IsImmediateMigrationTorRequiredUseCase(globalTor, migrationTor),
        )

    private class FakeNavigationRouter : NavigationRouter {
        val forwardedRoutes = mutableListOf<Any>()
        var backToRootCount = 0

        override fun forward(vararg routes: Any) {
            forwardedRoutes.addAll(routes)
        }

        override fun replace(vararg routes: Any) = Unit

        override fun replaceAll(vararg routes: Any) = Unit

        override fun replaceFrom(route: KClass<*>, vararg routes: Any) = Unit

        override fun back() = Unit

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
