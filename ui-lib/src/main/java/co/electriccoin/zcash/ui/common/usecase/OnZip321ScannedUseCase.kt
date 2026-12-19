package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionArgs
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow.ADDRESS_BOOK
import co.electriccoin.zcash.ui.screen.scan.ScanFlow.HOMEPAGE
import co.electriccoin.zcash.ui.screen.scan.ScanFlow.SEND
import co.electriccoin.zcash.ui.screen.send.Send
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedArgs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class OnZip321ScannedUseCase(
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val accountDataSource: AccountDataSource,
    private val navigationRouter: NavigationRouter,
    private val prefillSend: PrefillSendUseCase,
    private val navigateToErrorUseCase: NavigateToErrorUseCase
) {
    /**
     * Navigates, and prefills the send form, only while the scanner is on top. Otherwise it drops the proposal it
     * created and calls [onDropped].
     */
    suspend operator fun invoke(
        zip321: Zip321ParseUriValidation.Valid,
        scanArgs: ScanArgs,
        onDropped: () -> Unit = {}
    ) {
        when (scanArgs.flow) {
            ADDRESS_BOOK -> {
                navigate(NavigationCommand.Replace(listOf(AddZashiABContactArgs(zip321.recipient()))), onDropped)
            }

            SEND -> {
                if (scanArgs.isScanZip321Enabled) {
                    propose(
                        zip321 = zip321,
                        onProposed = NavigationCommand.Replace(listOf(ReviewTransactionArgs)),
                        onNotCreated = NavigationCommand.Back,
                        onError = { NavigationCommand.Replace(listOf(it)) },
                        onDropped = onDropped
                    )
                } else {
                    navigationRouter.ifOnTop(ScanArgs::class, onDropped) {
                        prefillSend.request(PrefillSendData.FromAddressScan(address = zip321.recipient()))
                        NavigationCommand.Back
                    }
                }
            }

            HOMEPAGE -> {
                propose(
                    zip321 = zip321,
                    onProposed = NavigationCommand.Replace(listOf(Send(), ReviewTransactionArgs)),
                    onNotCreated = NavigationCommand.Replace(listOf(Send())),
                    onError = { NavigationCommand.Forward(listOf(it)) },
                    onDropped = onDropped
                )
            }
        }
    }

    /** A scanner cancelled while the proposal is built never navigates, not even over a newer scanner. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun propose(
        zip321: Zip321ParseUriValidation.Valid,
        onProposed: NavigationCommand,
        onNotCreated: NavigationCommand,
        onError: (Any) -> NavigationCommand,
        onDropped: () -> Unit
    ) {
        val ownProposals =
            mutableListOf(
                null,
                zashiProposalRepository.transactionProposal.value,
                keystoneProposalRepository.transactionProposal.value,
                ledgerProposalPipeline.transactionProposal.value
            )
        try {
            val proposal = createProposal(zip321.zip321Uri, onCreated = { ownProposals += it })
            navigationRouter.ifOnTop(
                route = ScanArgs::class,
                onDropped = {
                    clearProposals(ownProposals)
                    onDropped()
                }
            ) {
                prefillSend.request(
                    PrefillSendData.All(
                        amount = proposal.amount,
                        address = proposal.destination.address,
                        fee = null,
                        memos =
                            proposal.memo.value
                                .takeIf { it.isNotEmpty() }
                                ?.let { listOf(it) }
                    )
                )
                onProposed
            }
        } catch (e: Exception) {
            clearProposals(ownProposals)
            currentCoroutineContext().ensureActive()
            when (e) {
                is TexUnsupportedOnKSException -> {
                    val isLedger = accountDataSource.getSelectedAccount() is LedgerAccount
                    navigate(NavigationCommand.Forward(listOf(TEXUnsupportedArgs(isLedger = isLedger))), onDropped)
                }

                is InsufficientFundsException -> {
                    navigate(NavigationCommand.Replace(listOf(InsufficientFundsArgs)), onDropped)
                }

                is TransactionProposalNotCreatedException -> {
                    navigationRouter.ifOnTop(ScanArgs::class, onDropped) {
                        prefillSend.requestFromZip321(zip321.payment)
                        onNotCreated
                    }
                }

                else -> {
                    navigateToErrorUseCase(ErrorArgs.General(e)) { navigate(onError(it), onDropped) }
                }
            }
        }
    }

    private suspend fun createProposal(uri: String, onCreated: (TransactionProposal) -> Unit) =
        when (accountDataSource.getSelectedAccount()) {
            is KeystoneAccount -> {
                keystoneProposalRepository.createZip321Proposal(uri).also {
                    onCreated(it)
                    keystoneProposalRepository.createPCZTFromProposal()
                }
            }

            is LedgerAccount -> {
                ledgerProposalPipeline.createZip321Proposal(uri).also {
                    onCreated(it)
                    ledgerProposalPipeline.createPCZTFromProposal()
                }
            }

            is ViewOnlyAccount -> {
                throw AccountOperationUnsupportedException.viewOnly()
            }

            is ZodlAccount -> {
                zashiProposalRepository.createZip321Proposal(uri).also(onCreated)
            }
        }

    /**
     * Clears every repository whose proposal is one of [own], the ones found when the scan was handled and the one it
     * created. Any other proposal belongs to a flow started since then and stays.
     */
    private fun clearProposals(own: List<TransactionProposal?>) {
        if (own.holds(zashiProposalRepository.transactionProposal.value)) zashiProposalRepository.clear()
        if (own.holds(keystoneProposalRepository.transactionProposal.value)) keystoneProposalRepository.clear()
        if (own.holds(ledgerProposalPipeline.transactionProposal.value)) ledgerProposalPipeline.clear()
    }

    /** By identity: another flow's proposal may equal the one of this scan. */
    private fun List<TransactionProposal?>.holds(proposal: TransactionProposal?) = any { it === proposal }

    private fun navigate(command: NavigationCommand, onDropped: () -> Unit) =
        navigationRouter.ifOnTop(ScanArgs::class, command, onDropped)

    private fun Zip321ParseUriValidation.Valid.recipient() = payment.payments[0].recipientAddress.value
}
