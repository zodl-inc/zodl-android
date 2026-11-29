package co.electriccoin.zcash.ui.common.usecase

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.SendTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerNavigator
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.BiometricRepository
import co.electriccoin.zcash.ui.common.repository.BiometricRequest
import co.electriccoin.zcash.ui.common.repository.BiometricsCancelledException
import co.electriccoin.zcash.ui.common.repository.BiometricsFailureException
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.zns.LookUpZnsRecipientUseCase
import co.electriccoin.zcash.ui.common.zns.ZnsConfirmation
import co.electriccoin.zcash.ui.common.zns.ZnsSendRecipientRepository
import co.electriccoin.zcash.ui.common.zns.ZnsSendStopped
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
    private val processSwapTransaction: ProcessSwapTransactionUseCase,
    private val prefillSend: PrefillSendUseCase,
    private val navigateToError: NavigateToErrorUseCase,
    private val lookUpZnsRecipient: LookUpZnsRecipientUseCase,
    private val znsSendRecipientRepository: ZnsSendRecipientRepository,
    private val cancelProposalFlow: CancelProposalFlowUseCase,
) {
    @set:RestrictTo(RestrictTo.Scope.TESTS)
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * Submit Zashi proposal and navigate to Transaction Progress screen, navigate to Keystone PCZT flow, or open
     * the Ledger sign sheet over the confirmation screen. An account that cannot spend gets the
     * unsupported-operation error instead, before any proposal is read.
     */
    suspend operator fun invoke() {
        if (!isZnsRecipientConfirmed()) return
        try {
            biometricRepository.requestBiometrics(
                request =
                    BiometricRequest(
                        message =
                            stringRes(
                                R.string.authentication_system_ui_subtitle,
                                stringRes(R.string.authentication_use_case_send_funds)
                            )
                    )
            )
            val account = accountDataSource.getSelectedAccount()
            if (!account.isSpendable) {
                navigateToError(
                    ErrorArgs.General(
                        AccountOperationUnsupportedException.viewOnly()
                    )
                )
                return
            }
            val proposal =
                when (account) {
                    is KeystoneAccount -> keystoneProposalRepository.getTransactionProposal()
                    is LedgerAccount -> ledgerProposalPipeline.getTransactionProposal()
                    is ViewOnlyAccount -> throw AccountOperationUnsupportedException.viewOnly()
                    is ZodlAccount -> zashiProposalRepository.getTransactionProposal()
                }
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
     * Looks the name of a send to a ZNS name up once more, right before anything is signed or broadcast (against the
     * downloaded index, see [LookUpZnsRecipientUseCase.confirm]). If the name now points elsewhere, was released, or
     * cannot be confirmed, the proposal is released, the user goes back to the send form, and nothing is sent: the
     * address paid is never changed silently.
     *
     * @return true when the send may go ahead
     */
    @Suppress("ReturnCount")
    private suspend fun isZnsRecipientConfirmed(): Boolean {
        if (!znsSendRecipientRepository.hasRecipient) return true
        val proposal =
            when (accountDataSource.getSelectedAccount()) {
                is KeystoneAccount -> keystoneProposalRepository.getTransactionProposal()
                is LedgerAccount -> ledgerProposalPipeline.getTransactionProposal()
                is ViewOnlyAccount -> return true
                is ZodlAccount -> zashiProposalRepository.getTransactionProposal()
            }
        // Only the proposal the send form created from the name is checked: a scanned code or payment link to the
        // same address never is.
        val recipient = znsSendRecipientRepository.recipientFor(proposal) ?: return true
        val confirmation = lookUpZnsRecipient.confirm(name = recipient.name, address = recipient.address)
        if (confirmation == ZnsConfirmation.UNCHANGED) return true
        cancelProposalFlow(clearSendForm = false)
        znsSendRecipientRepository.reportStopped(ZnsSendStopped(recipient = recipient, confirmation = confirmation))
        return false
    }

    private fun submitZashiProposal(proposal: TransactionProposal) {
        scope.launch {
            try {
                val result = zashiProposalRepository.submit()
                if (proposal is SwapTransactionProposal) {
                    processSwapTransaction(proposal, result)
                }
            } catch (_: Exception) {
                // do nothing
            } finally {
                prefillSend.clear()
            }
        }
    }
}
