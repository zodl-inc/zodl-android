package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.TEST_MIN_MOVABLE
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.minMovableFrom
import co.electriccoin.zcash.ui.common.minMovableOf
import co.electriccoin.zcash.ui.common.minMovableRefusing
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.recordCustomCommands
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.spendablePoolsOf
import co.electriccoin.zcash.ui.common.testPools
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.help.TPQMigrationHelpArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TPQMigrationUseCasesTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private var screenOnTop: KClass<*> = TPQMigrationSelectFundsArgs::class
    private val commands = router.recordCustomCommands { screenOnTop }
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val proposals = mockk<ZashiProposalRepository>(relaxed = true)
    private val selection = TPQMigrationSelectionRepositoryImpl()
    private val sdkAccount = mockk<Account>()
    private val proposal = mockk<Proposal>()
    private val fakeSynchronizer = mockk<Synchronizer>()

    private fun zodl() = mockk<ZodlAccount> { every { sdkAccount } returns this@TPQMigrationUseCasesTest.sdkAccount }

    private fun create(
        account: WalletAccount = zodl(),
        pools: BalancePools = testPools(),
        getTPQMinMovable: GetTPQMinMovableUseCase = minMovableOf()
    ) = CreateTPQMigrationProposalUseCase(
        synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns fakeSynchronizer },
        spendablePools = spendablePoolsOf(pools),
        selectionRepository = selection,
        zashiProposalRepository = proposals,
        accountDataSource = mockk<AccountDataSource> { coEvery { getSelectedAccount() } returns account },
        navigationRouter = router,
        navigateToError = navigateToError,
        getTPQMinMovable = getTPQMinMovable
    )

    @Test
    fun adoptsTheProposalTheSynchronizerBuiltAndOpensTheSharedReview() =
        runBlocking<Unit> {
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } returns proposal

            create()()

            coVerify(exactly = 1) {
                fakeSynchronizer.proposeTPQMigration(
                    sdkAccount,
                    mapOf(TransactionPool.TRANSPARENT to TPQDraw.All)
                )
            }
            verify(exactly = 1) { proposals.setTPQMigrationProposal(proposal) }
            assertEquals(listOf(forwardTo(ReviewTransactionArgs)), commands)
        }

    /** The back gesture pops Select Funds without telling its view model, so the proposal can still arrive. */
    @Test
    fun aProposalBuiltAfterSelectFundsWasLeftIsNeitherAdoptedNorReviewed() =
        runBlocking<Unit> {
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } returns proposal
            screenOnTop = TPQMigrationHelpArgs::class

            create()()

            coVerify(exactly = 1) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
            verify(exactly = 0) { proposals.setTPQMigrationProposal(any()) }
            assertTrue(commands.isEmpty())
            verify(exactly = 0) { router.forward(*anyVararg()) }
        }

    @Test
    fun aRefusalOpensTheErrorOnlyWhileSelectFundsIsOnTop() =
        runBlocking<Unit> {
            val navigate = slot<NavigationRouter.(Any) -> Unit>()
            every { navigateToError(any(), capture(navigate)) } answers { navigate.captured(router, ErrorDialog) }
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } throws IllegalStateException("boom")

            create()()
            assertEquals(listOf(forwardTo(ErrorDialog)), commands)

            screenOnTop = TPQMigrationHelpArgs::class
            create()()
            verify(exactly = 2) { navigateToError(any(), any()) }
            assertEquals(1, commands.size)
        }

    @Test
    fun showsTheGenericErrorWhenTheSynchronizerRefuses() =
        runBlocking<Unit> {
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } throws IllegalStateException("boom")

            create()()

            verify(exactly = 0) { proposals.setTPQMigrationProposal(any()) }
            assertTrue(commands.isEmpty())
            verify(exactly = 1) { navigateToError(ofType<ErrorArgs.General>(), any()) }
        }

    @Test
    fun aMoveTheSdkCannotBuildBeforeSyncingShowsTheSyncRequiredError() =
        runBlocking<Unit> {
            val syncRequired = TransactionEncoderException.ProposalSyncRequiredException(RuntimeException("unknown"))
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } throws syncRequired

            create()()

            assertTrue(commands.isEmpty())
            verify(exactly = 1) {
                navigateToError(match<ErrorArgs.General> { it.exception === syncRequired }, any())
            }
        }

    @Test
    fun aLiveTotalBelowTheMovableThresholdProposesNothing() =
        runBlocking<Unit> {
            val dust = testPools(transparent = TEST_MIN_MOVABLE.value - 1, orchard = 0L, sapling = 0L, ironwood = 0L)

            create(pools = dust)()

            coVerify(exactly = 0) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
            verify(exactly = 0) { proposals.setTPQMigrationProposal(any()) }
            verify(exactly = 0) { router.forward(*anyVararg()) }
            assertTrue(commands.isEmpty())
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun aDustTransparentBalanceIsNotSweptIntoAShieldedMove() =
        runBlocking<Unit> {
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } returns proposal
            selection.onShieldedToggled()
            val dustTransparent =
                testPools(transparent = TEST_MIN_MOVABLE.value - 1, orchard = 100_000_000L, sapling = 0L)

            create(pools = dustTransparent)()

            coVerify(exactly = 1) {
                fakeSynchronizer.proposeTPQMigration(sdkAccount, mapOf(TransactionPool.ORCHARD to TPQDraw.All))
            }
        }

    /**
     * Defensive only: no entry point is shown for these accounts, so the user cannot reach the use case from the UI.
     */
    @Test
    fun accountsWithoutASpendingKeyGetTheUnsupportedError() =
        runBlocking<Unit> {
            create(account = mockk<ViewOnlyAccount>())()
            create(account = mockk<KeystoneAccount>())()
            create(account = mockk<LedgerAccount>())()

            listOf(
                AccountOperationUnsupportedException.Kind.VIEW_ONLY,
                AccountOperationUnsupportedException.Kind.KEYSTONE,
                AccountOperationUnsupportedException.Kind.LEDGER,
            ).forEach { kind ->
                verify(exactly = 1) {
                    navigateToError(
                        match<ErrorArgs.General> {
                            (it.exception as? AccountOperationUnsupportedException)?.kind == kind
                        },
                        any()
                    )
                }
            }
            verify(exactly = 0) { proposals.setTPQMigrationProposal(any()) }
            coVerify(exactly = 0) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
        }

    @Test
    fun aTotalBelowTheMinimumOfItsSourcesProposesNothing() =
        runBlocking<Unit> {
            val pools = testPools()
            val getTPQMinMovable =
                minMovableFrom(flowOf(TEST_MIN_MOVABLE)) { flowOf(Zatoshi(checkNotNull(pools.transparent).value + 1)) }

            create(pools = pools, getTPQMinMovable = getTPQMinMovable)()

            verify(exactly = 1) { getTPQMinMovable.observe(mapOf(TransactionPool.TRANSPARENT to TPQDraw.All), any()) }
            coVerify(exactly = 0) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun aSelectionTheSdkRefusesAsTooLargeProposesNothingWithoutTheGenericError() =
        runBlocking<Unit> {
            create(getTPQMinMovable = minMovableRefusing(TEST_MIN_MOVABLE) { true })()

            coVerify(exactly = 0) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
            verify(exactly = 0) { proposals.setTPQMigrationProposal(any()) }
            verify(exactly = 0) { router.forward(*anyVararg()) }
            assertTrue(commands.isEmpty())
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun aTooLargeRefusalAtTheProposalShowsNoGenericError() =
        runBlocking<Unit> {
            coEvery { fakeSynchronizer.proposeTPQMigration(any(), any()) } throws
                TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))

            create()()

            coVerify(exactly = 1) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
            verify(exactly = 0) { proposals.setTPQMigrationProposal(any()) }
            verify(exactly = 0) { router.forward(*anyVararg()) }
            assertTrue(commands.isEmpty())
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun aMoveTheSdkCannotPriceProposesNothing() =
        runBlocking<Unit> {
            create(getTPQMinMovable = minMovableFrom(flowOf(TEST_MIN_MOVABLE)) { flowOf(null) })()

            coVerify(exactly = 0) { fakeSynchronizer.proposeTPQMigration(any(), any()) }
            verify(exactly = 0) { router.forward(*anyVararg()) }
            assertTrue(commands.isEmpty())
        }

    private fun forwardTo(route: Any): NavigationCommand = NavigationCommand.Forward(listOf(route))
}
