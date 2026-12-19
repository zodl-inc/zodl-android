package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.SendTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

class ObserveProposalUseCase(
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val accountDataSource: AccountDataSource,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke() =
        accountDataSource.selectedAccount
            .filterNotNull()
            .flatMapLatest {
                when (it) {
                    is KeystoneAccount -> keystoneProposalRepository.transactionProposal
                    is LedgerAccount -> ledgerProposalPipeline.transactionProposal
                    is ViewOnlyAccount -> flowOf(null)
                    is ZodlAccount -> zashiProposalRepository.transactionProposal
                }
            }.filterNotNull()

    fun filterSend() = this().filterIsInstance<SendTransactionProposal>()

    /** The proposals the review screen shows: a regular send or the PQ migration. */
    fun filterReview() = this().filter { it is SendTransactionProposal || it is TPQMigrationTransactionProposal }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeNullable() =
        accountDataSource.selectedAccount
            .filterNotNull()
            .flatMapLatest {
                when (it) {
                    is KeystoneAccount -> keystoneProposalRepository.transactionProposal
                    is LedgerAccount -> ledgerProposalPipeline.transactionProposal
                    is ViewOnlyAccount -> flowOf(null)
                    is ZodlAccount -> zashiProposalRepository.transactionProposal
                }
            }
}
