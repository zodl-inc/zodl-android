package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerNavigator
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.BiometricRepository
import co.electriccoin.zcash.ui.common.repository.BiometricRequest
import co.electriccoin.zcash.ui.common.repository.BiometricsCancelledException
import co.electriccoin.zcash.ui.common.repository.BiometricsFailureException
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.signkeystonetransaction.SignKeystoneTransactionArgs
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressArgs
import io.mockk.MockKMatcherScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [SubmitProposalUseCase] checks a swap deposit against the selected quote and its deadline, is gated by a
 * biometric prompt, checks the deadline again and then branches on account type:
 * - a failed/cancelled biometric does nothing;
 * - Keystone accounts navigate to the PCZT signing flow (no clear, no submit here);
 * - Zashi accounts clear swap state, submit the proposal off-thread, then navigate to progress.
 *
 * Swap proposals additionally record the destination asset in history, and a Zashi submit of a swap
 * proposal runs [PreprocessSwapTransactionUseCase] before sending and
 * [PostprocessSwapTransactionUseCase] after it. The off-thread submit always clears the send prefill
 * (even when it throws).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SubmitProposalUseCaseTest {
    @Test
    fun biometricsFailureDoesNothing() =
        runTest {
            val fx = useCase()
            coEvery { fx.biometricRepository.requestBiometrics(any()) } throws BiometricsFailureException()
            fx.givenZashi(mockk<TransactionProposal>())

            fx.useCase()

            coVerify(exactly = 0) { fx.zashiProposalRepository.submit(any()) }
            verify(exactly = 0) { fx.swapRepository.clear() }
            verify(exactly = 0) { fx.navigationRouter.replace(*anyVararg()) }
        }

    @Test
    fun biometricsCancellationDoesNothing() =
        runTest {
            val fx = useCase()
            coEvery { fx.biometricRepository.requestBiometrics(any()) } throws BiometricsCancelledException()
            fx.givenZashi(mockk<TransactionProposal>())

            fx.useCase()

            coVerify(exactly = 0) { fx.zashiProposalRepository.submit(any()) }
            verify(exactly = 0) { fx.navigationRouter.replace(*anyVararg()) }
        }

    @Test
    fun keystoneSwapProposalAddsHistoryAndNavigatesToSignKeystone() =
        runTest {
            val fx = useCase()
            fx.givenKeystone(swapProposal(tokenTicker = "eth", chainTicker = "eth"))

            fx.useCase()

            verify(exactly = 1) { fx.metadataRepository.addSwapAssetToHistory("eth", "eth") }
            verify(exactly = 1) { fx.navigationRouter.replace(SignKeystoneTransactionArgs) }
            // Keystone defers submission to the PCZT flow — nothing is cleared, submitted, processed,
            // or prefill-cleared on this path.
            verify(exactly = 0) { fx.swapRepository.clear() }
            coVerify(exactly = 0) { fx.zashiProposalRepository.submit(any()) }
            coVerify(exactly = 0) { fx.keystoneProposalRepository.submit(any()) }
            coVerify(exactly = 0) { fx.preprocessSwapTransaction(any(), any()) }
            coVerify(exactly = 0) { fx.postprocessSwapTransaction(any(), any()) }
            verify(exactly = 0) { fx.prefillSend.clear() }
        }

    /**
     * A tap on Confirm right after another provider was picked, before its proposal was rebuilt, carries the
     * proposal of the previous quote: it is ignored, so nothing is signed, submitted or recorded.
     */
    @Test
    fun aSwapProposalThatDoesNotPayTheSelectedQuoteIsIgnored() =
        runTest {
            val fx = useCase()
            val proposal = swapProposal(tokenTicker = "eth", chainTicker = "eth")
            fx.givenZashi(proposal)
            coEvery { fx.expiredSwapQuoteGuard.paysSelectedQuote(proposal) } returns false

            fx.useCase()

            coVerify(exactly = 0) { fx.zashiProposalRepository.submit(any()) }
            coVerify(exactly = 0) { fx.expiredSwapQuoteGuard(any()) }
            coVerify(exactly = 0) { fx.biometricRepository.requestBiometrics(any()) }
            verify(exactly = 0) { fx.metadataRepository.addSwapAssetToHistory(any(), any()) }
            verify(exactly = 0) { fx.swapRepository.clear() }
            verify(exactly = 0) { fx.navigationRouter.replace(*anyVararg()) }
        }

    /** A deposit whose quote already expired is stopped before the user is asked to authenticate it. */
    @Test
    fun anExpiredSwapIsStoppedBeforeTheBiometricPrompt() =
        runTest {
            val fx = useCase()
            val proposal = swapProposal(tokenTicker = "eth", chainTicker = "eth")
            fx.givenZashi(proposal)
            coEvery { fx.expiredSwapQuoteGuard(proposal) } returns true

            fx.useCase()

            coVerify(exactly = 0) { fx.biometricRepository.requestBiometrics(any()) }
            coVerify(exactly = 0) { fx.zashiProposalRepository.submit(any()) }
            verify(exactly = 0) { fx.swapRepository.clear() }
        }

    /** The user can sit on the biometric prompt past the quote deadline, so the guard runs again after it. */
    @Test
    fun aSwapExpiringDuringTheBiometricPromptIsStoppedAfterIt() =
        runTest {
            val fx = useCase()
            val proposal = swapProposal(tokenTicker = "eth", chainTicker = "eth")
            fx.givenZashi(proposal)
            coEvery { fx.expiredSwapQuoteGuard(proposal) } returnsMany listOf(false, true)

            fx.useCase()

            coVerifyOrder {
                fx.expiredSwapQuoteGuard(proposal)
                fx.biometricRepository.requestBiometrics(any())
                fx.expiredSwapQuoteGuard(proposal)
            }
            coVerify(exactly = 0) { fx.zashiProposalRepository.submit(any()) }
            verify(exactly = 0) { fx.metadataRepository.addSwapAssetToHistory(any(), any()) }
            verify(exactly = 0) { fx.swapRepository.clear() }
        }

    @Test
    fun keystoneNonSwapProposalNavigatesWithoutTouchingHistory() =
        runTest {
            val fx = useCase()
            fx.givenKeystone(mockk<TransactionProposal>())

            fx.useCase()

            verify(exactly = 0) { fx.metadataRepository.addSwapAssetToHistory(any(), any()) }
            verify(exactly = 1) { fx.navigationRouter.replace(SignKeystoneTransactionArgs) }
            coVerify(exactly = 0) { fx.keystoneProposalRepository.submit(any()) }
        }

    @Test
    fun ledgerProposalOpensTheSignSheetWithoutSubmittingOrClearingSwapState() =
        runTest {
            val fx = useCase()
            fx.givenLedger(mockk<TransactionProposal>())

            fx.useCase()

            verify(exactly = 1) { fx.ledgerNavigator.forwardToSign() }
            verify(exactly = 0) { fx.swapRepository.clear() }
            verify(exactly = 0) { fx.prefillSend.clear() }
            verify(exactly = 0) { fx.navigationRouter.replace(*anyVararg()) }
        }

    @Test
    fun zashiSwapProposalAddsHistoryClearsSubmitsProcessesAndNavigates() =
        runTest {
            val fx = useCase()
            val proposal = swapProposal(tokenTicker = "eth", chainTicker = "eth")
            val submitResult = mockk<SubmitResult>(relaxed = true)
            fx.givenZashi(proposal, submitResult)

            fx.useCase()

            verify(exactly = 1) { fx.metadataRepository.addSwapAssetToHistory("eth", "eth") }
            verify(exactly = 1) { fx.swapRepository.clear() }
            coVerify(exactly = 1) { fx.zashiProposalRepository.submit(any()) }
            coVerify(exactly = 1) { fx.postprocessSwapTransaction(proposal, submitResult) }
            verify(exactly = 1) { fx.navigationRouter.replace(TransactionProgressArgs) }
            verify(exactly = 1) { fx.prefillSend.clear() }
            // Swap state is cleared before submitting, and navigation happens after submit is kicked off.
            coVerifyOrder {
                fx.swapRepository.clear()
                fx.zashiProposalRepository.submit(any())
                fx.navigationRouter.replace(TransactionProgressArgs)
            }
        }

    @Test
    fun zashiNonSwapProposalSubmitsWithoutProcessingSwap() =
        runTest {
            val fx = useCase()
            fx.givenZashi(mockk<TransactionProposal>())

            fx.useCase()

            verify(exactly = 0) { fx.metadataRepository.addSwapAssetToHistory(any(), any()) }
            verify(exactly = 1) { fx.swapRepository.clear() }
            coVerify(exactly = 1) { fx.zashiProposalRepository.submit(any()) }
            coVerify(exactly = 0) { fx.preprocessSwapTransaction(any(), any()) }
            coVerify(exactly = 0) { fx.postprocessSwapTransaction(any(), any()) }
            verify(exactly = 1) { fx.navigationRouter.replace(TransactionProgressArgs) }
            verify(exactly = 1) { fx.prefillSend.clear() }
        }

    @Test
    fun aTPQMigrationAsksTheBiometricPromptToMoveFunds() =
        runTest {
            val fx = useCase()
            fx.givenZashi(TPQMigrationTransactionProposal(mockk()))

            fx.useCase()

            coVerify(exactly = 1) {
                fx.biometricRepository.requestBiometrics(promptFor(R.string.authentication_use_case_move_funds))
            }
        }

    @Test
    fun aSendAsksTheBiometricPromptToSendFunds() =
        runTest {
            val fx = useCase()
            fx.givenZashi(mockk<TransactionProposal>())

            fx.useCase()

            coVerify(exactly = 1) {
                fx.biometricRepository.requestBiometrics(promptFor(R.string.authentication_use_case_send_funds))
            }
        }

    private fun MockKMatcherScope.promptFor(useCase: Int) =
        match<BiometricRequest> {
            it.message == stringRes(R.string.authentication_system_ui_subtitle, stringRes(useCase))
        }

    @Test
    fun zashiSubmitFailureStillClearsPrefillAndStillNavigates() =
        runTest {
            val fx = useCase()
            coEvery { fx.accountDataSource.getSelectedAccount() } returns spendable<ZodlAccount>()
            coEvery { fx.zashiProposalRepository.getTransactionProposal() } returns
                swapProposal(tokenTicker = "eth", chainTicker = "eth")
            coEvery { fx.zashiProposalRepository.submit(any()) } throws RuntimeException("boom")

            fx.useCase()

            // The submit failure is swallowed: no swap processing, but the prefill is still cleared
            // (finally) and navigation to progress happens regardless of the async outcome.
            coVerify(exactly = 0) { fx.preprocessSwapTransaction(any(), any()) }
            coVerify(exactly = 0) { fx.postprocessSwapTransaction(any(), any()) }
            verify(exactly = 1) { fx.prefillSend.clear() }
            verify(exactly = 1) { fx.navigationRouter.replace(TransactionProgressArgs) }
        }

    /** The swap is saved while its deposit is still being sent, and the provider hears of it only afterwards. */
    @Test
    fun aSwapIsSavedBeforeItsDepositIsSentAndReportedAfterwards() =
        runTest {
            val fx = useCase()
            val proposal = swapProposal(tokenTicker = "eth", chainTicker = "eth")
            val result = SubmitResult.Success(listOf("tx1", "tx2"))
            val sending = CompletableDeferred<Unit>()
            val steps = mutableListOf<String>()
            fx.givenZashi(proposal)
            coEvery { fx.preprocessSwapTransaction(any(), any()) } coAnswers { steps += "preprocess" }
            coEvery { fx.postprocessSwapTransaction(any(), any()) } coAnswers { steps += "postprocess" }
            coEvery { fx.zashiProposalRepository.submit(any()) } coAnswers {
                firstArg<suspend (List<String>) -> Unit>().invoke(result.txIds)
                steps += "send"
                sending.await()
                result
            }

            fx.useCase()

            assertEquals(listOf("preprocess", "send"), steps)
            coVerify(exactly = 1) { fx.preprocessSwapTransaction(proposal, result.txIds) }

            sending.complete(Unit)

            assertEquals(listOf("preprocess", "send", "postprocess"), steps)
            coVerify(exactly = 1) { fx.postprocessSwapTransaction(proposal, result) }
        }

    /** The hook runs for every send; only a swap is saved in it. */
    @Test
    fun aProposalThatIsNotASwapIsNotSavedAsOne() =
        runTest {
            val fx = useCase()
            val result = SubmitResult.Success(listOf("tx1"))
            fx.givenZashi(mockk<TransactionProposal>())
            coEvery { fx.zashiProposalRepository.submit(any()) } coAnswers {
                firstArg<suspend (List<String>) -> Unit>().invoke(result.txIds)
                result
            }

            fx.useCase()

            coVerify(exactly = 1) { fx.zashiProposalRepository.submit(any()) }
            coVerify(exactly = 0) { fx.preprocessSwapTransaction(any(), any()) }
            coVerify(exactly = 0) { fx.postprocessSwapTransaction(any(), any()) }
        }

    private fun swapProposal(
        tokenTicker: String,
        chainTicker: String
    ): SwapTransactionProposal =
        mockk {
            every { quote } returns
                mockk {
                    every { destinationAsset } returns
                        SwapAssetTestFixture.asset(tokenTicker = tokenTicker, chainTicker = chainTicker)
                }
        }

    private fun Fixtures.givenKeystone(proposal: TransactionProposal) {
        coEvery { accountDataSource.getSelectedAccount() } returns spendable<KeystoneAccount>()
        coEvery { keystoneProposalRepository.getTransactionProposal() } returns proposal
    }

    private fun Fixtures.givenLedger(proposal: TransactionProposal) {
        coEvery { accountDataSource.getSelectedAccount() } returns spendable<LedgerAccount>()
        coEvery { ledgerProposalPipeline.getTransactionProposal() } returns proposal
    }

    private fun Fixtures.givenZashi(
        proposal: TransactionProposal,
        submitResult: SubmitResult = mockk(relaxed = true)
    ) {
        coEvery { accountDataSource.getSelectedAccount() } returns spendable<ZodlAccount>()
        coEvery { zashiProposalRepository.getTransactionProposal() } returns proposal
        coEvery { zashiProposalRepository.submit(any()) } returns submitResult
    }

    /** Builds the use case with the off-thread submit scope pinned to the test scheduler. */
    private fun TestScope.useCase(): Fixtures {
        val fx = Fixtures()
        // The use case launches submission on its own scope; run it eagerly on the test scheduler.
        fx.useCase.scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        return fx
    }

    private class Fixtures {
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)
        val accountDataSource = mockk<AccountDataSource>(relaxed = true)
        val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
        val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
        val ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true)
        val ledgerNavigator = mockk<LedgerNavigator>(relaxed = true)
        val biometricRepository = mockk<BiometricRepository>(relaxed = true)
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val metadataRepository = mockk<MetadataRepository>(relaxed = true)
        val preprocessSwapTransaction = mockk<PreprocessSwapTransactionUseCase>(relaxed = true)
        val postprocessSwapTransaction = mockk<PostprocessSwapTransactionUseCase>(relaxed = true)
        val prefillSend = mockk<PrefillSendUseCase>(relaxed = true)
        val expiredSwapQuoteGuard =
            mockk<ExpiredSwapQuoteGuardUseCase>(relaxed = true) {
                coEvery { paysSelectedQuote(any()) } returns true
            }
        val useCase =
            SubmitProposalUseCase(
                navigationRouter = navigationRouter,
                accountDataSource = accountDataSource,
                zashiProposalRepository = zashiProposalRepository,
                keystoneProposalRepository = keystoneProposalRepository,
                ledgerProposalPipeline = ledgerProposalPipeline,
                ledgerNavigator = ledgerNavigator,
                biometricRepository = biometricRepository,
                swapRepository = swapRepository,
                metadataRepository = metadataRepository,
                preprocessSwapTransaction = preprocessSwapTransaction,
                postprocessSwapTransaction = postprocessSwapTransaction,
                prefillSend = prefillSend,
                navigateToError = mockk(relaxed = true),
                expiredSwapQuoteGuard = expiredSwapQuoteGuard
            )
    }

    private inline fun <reified T : WalletAccount> spendable(): T = mockk<T> { every { isSpendable } returns true }
}
