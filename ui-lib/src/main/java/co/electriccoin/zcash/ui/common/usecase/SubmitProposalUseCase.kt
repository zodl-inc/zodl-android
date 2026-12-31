package co.electriccoin.zcash.ui.common.usecase

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerNavigator
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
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
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.signkeystonetransaction.SignKeystoneTransactionArgs
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressArgs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SubmitProposalUseCase(
    private val navigationRouter: NavigationRouter,
    private val accountDataSource: AccountDataSource,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val ledgerNavigator: LedgerNavigator,
    private val biometricRepository: BiometricRepository,
    private val swapRepository: SwapRepository,
    private val metadataRepository: MetadataRepository,
    private val preprocessSwapTransaction: PreprocessSwapTransactionUseCase,
    private val postprocessSwapTransaction: PostprocessSwapTransactionUseCase,
    private val prefillSend: PrefillSendUseCase,
    private val navigateToError: NavigateToErrorUseCase,
    private val expiredSwapQuoteGuard: ExpiredSwapQuoteGuardUseCase,
) {
    @set:RestrictTo(RestrictTo.Scope.TESTS)
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * Submit Zashi proposal and navigate to Transaction Progress screen, navigate to Keystone PCZT flow, or open
     * the Ledger sign sheet over the confirmation screen. An account that cannot spend gets the
     * unsupported-operation error instead, before any proposal is read. A swap deposit that does not pay the quote
     * on screen, such as one tapped right after another provider was picked and before its proposal was rebuilt, is
     * ignored; one whose quote has expired is stopped by [ExpiredSwapQuoteGuardUseCase] instead. Both are checked
     * before the biometric prompt, so the user is never asked to authenticate a deposit that cannot go out, and the
     * guard runs again once the prompt is passed, because the user can sit on it past the quote deadline.
     */
    suspend operator fun invoke() {
        try {
            val (account, proposal) = guardedProposal() ?: return
            if (proposal is SwapTransactionProposal) {
                val selectedSwapAsset = proposal.quote.destinationAsset
                metadataRepository.addSwapAssetToHistory(
                    tokenTicker = selectedSwapAsset.tokenTicker,
                    chainTicker = selectedSwapAsset.chainTicker
                )
            }
            when (account) {
                is KeystoneAccount -> {
                    navigationRouter.replace(SignKeystoneTransactionArgs)
                }

                is LedgerAccount -> {
                    ledgerNavigator.forwardToSign()
                }

                is ViewOnlyAccount -> {
                    throw AccountOperationUnsupportedException.viewOnly()
                }

                is ZodlAccount -> {
                    swapRepository.clear()
                    submitZashiProposal(proposal)
                    navigationRouter.replace(TransactionProgressArgs)
                }
            }
        } catch (_: BiometricsFailureException) {
            // do nothing
        } catch (_: BiometricsCancelledException) {
            // do nothing
        }
    }

    /**
     * The selected account and its proposal once every guard let it through, in this order: an account that cannot
     * spend gets the unsupported-operation error before any proposal is read; a proposal [isStopped] is refused
     * before the biometric prompt; the prompt is passed ([isAuthorized]). Null when any of them stopped it.
     */
    private suspend fun guardedProposal(): Pair<WalletAccount, TransactionProposal>? {
        val account = accountDataSource.getSelectedAccount()
        if (!account.isSpendable) {
            navigateToError(ErrorArgs.General(AccountOperationUnsupportedException.viewOnly()))
            return null
        }
        val proposal = proposalOf(account)
        return if (isStopped(proposal) || !isAuthorized(proposal)) null else account to proposal
    }

    private suspend fun proposalOf(account: WalletAccount): TransactionProposal =
        when (account) {
            is KeystoneAccount -> keystoneProposalRepository.getTransactionProposal()
            is LedgerAccount -> ledgerProposalPipeline.getTransactionProposal()
            is ViewOnlyAccount -> throw AccountOperationUnsupportedException.viewOnly()
            is ZodlAccount -> zashiProposalRepository.getTransactionProposal()
        }

    /**
     * Asks for the biometric prompt (a PQ migration asks to move funds, anything else to send them), then checks
     * [proposal] against [ExpiredSwapQuoteGuardUseCase] again, because the user can sit on the prompt past the quote
     * deadline. A cancelled or failed prompt throws.
     */
    private suspend fun isAuthorized(proposal: TransactionProposal): Boolean {
        biometricRepository.requestBiometrics(
            request =
                BiometricRequest(
                    message =
                        stringRes(
                            R.string.authentication_system_ui_subtitle,
                            stringRes(
                                if (proposal is TPQMigrationTransactionProposal) {
                                    R.string.authentication_use_case_move_funds
                                } else {
                                    R.string.authentication_use_case_send_funds
                                }
                            )
                        )
                )
        )
        return !expiredSwapQuoteGuard(proposal)
    }

    /**
     * Whether [proposal] must not go out: a swap deposit that no longer pays the selected quote is ignored, and one
     * whose quote has expired is stopped by [ExpiredSwapQuoteGuardUseCase].
     */
    private suspend fun isStopped(proposal: TransactionProposal): Boolean =
        if (proposal is SwapTransactionProposal && !expiredSwapQuoteGuard.paysSelectedQuote(proposal)) {
            Twig.warn { "Swap deposit confirmed for a quote that is no longer selected; ignored" }
            true
        } else {
            expiredSwapQuoteGuard(proposal)
        }

    private fun submitZashiProposal(proposal: TransactionProposal) {
        scope.launch {
            try {
                val result =
                    zashiProposalRepository.submit { txIds ->
                        if (proposal is SwapTransactionProposal) {
                            preprocessSwapTransaction(proposal, txIds)
                        }
                    }
                if (proposal is SwapTransactionProposal) {
                    postprocessSwapTransaction(proposal, result)
                }
            } catch (_: Exception) {
                // do nothing
            } finally {
                prefillSend.clear()
            }
        }
    }
}
