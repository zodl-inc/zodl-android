package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.sdk.extension.floor
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.zns.ZnsSendRecipient
import co.electriccoin.zcash.ui.common.zns.ZnsSendRecipientRepository
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionArgs
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedArgs

class CreateProposalUseCase(
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val accountDataSource: AccountDataSource,
    private val navigationRouter: NavigationRouter,
    private val znsSendRecipientRepository: ZnsSendRecipientRepository,
) {
    /**
     * Creates the proposal for [zecSend] and opens review. When the user typed the recipient as a ZNS name,
     * [znsRecipient] is bound to the new proposal, so review shows the name and the check before sending runs for
     * this proposal only.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend operator fun invoke(
        zecSend: ZecSend,
        floor: Boolean,
        znsRecipient: ZnsSendRecipient? = null,
    ) {
        val normalized = if (floor) zecSend.copy(amount = zecSend.amount.floor()) else zecSend
        znsSendRecipientRepository.clear()
        try {
            val account = accountDataSource.getSelectedAccount()
            when (account) {
                is KeystoneAccount -> {
                    keystoneProposalRepository.createProposal(normalized)
                    keystoneProposalRepository.createPCZTFromProposal()
                }

                is LedgerAccount -> {
                    ledgerProposalPipeline.createProposal(normalized)
                    ledgerProposalPipeline.createPCZTFromProposal()
                }

                is ViewOnlyAccount -> {
                    throw AccountOperationUnsupportedException.viewOnly()
                }

                is ZodlAccount -> {
                    zashiProposalRepository.createProposal(normalized)
                }
            }
            if (znsRecipient != null) bindZnsRecipient(znsRecipient, account)
            navigationRouter.forward(ReviewTransactionArgs)
        } catch (_: TexUnsupportedOnKSException) {
            val isLedger = accountDataSource.getSelectedAccount() is LedgerAccount
            navigationRouter.forward(TEXUnsupportedArgs(isLedger = isLedger))
            keystoneProposalRepository.clear()
            ledgerProposalPipeline.clear()
            zashiProposalRepository.clear()
        } catch (_: InsufficientFundsException) {
            keystoneProposalRepository.clear()
            ledgerProposalPipeline.clear()
            zashiProposalRepository.clear()
            navigationRouter.forward(InsufficientFundsArgs)
        } catch (e: Exception) {
            keystoneProposalRepository.clear()
            ledgerProposalPipeline.clear()
            zashiProposalRepository.clear()
            throw e
        }
    }

    private suspend fun bindZnsRecipient(
        recipient: ZnsSendRecipient,
        account: WalletAccount
    ) {
        val proposal =
            when (account) {
                is KeystoneAccount -> keystoneProposalRepository.getTransactionProposal()
                is LedgerAccount -> ledgerProposalPipeline.getTransactionProposal()
                is ViewOnlyAccount -> return
                is ZodlAccount -> zashiProposalRepository.getTransactionProposal()
            }
        znsSendRecipientRepository.bind(recipient, proposal)
    }
}
