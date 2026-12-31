package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.MigrationSweepTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSource
import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SdkTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.datasource.ZashiSpendingKeyDataSource
import co.electriccoin.zcash.ui.common.datasource.Zip321TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.sizeBoundFor
import co.electriccoin.zcash.ui.common.datasource.submitDeadline
import co.electriccoin.zcash.ui.common.extension.runOrFallback
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

@Suppress("TooManyFunctions")
interface ZashiProposalRepository {
    val transactionProposal: StateFlow<TransactionProposal?>

    val submitState: StateFlow<SubmitProposalState?>

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createProposal(zecSend: ZecSend): RegularTransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createZip321Proposal(zip321Uri: String): Zip321TransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createExactInputSwapProposal(zecSend: ZecSend, quote: SwapQuote): ExactInputSwapTransactionProposal

    /**
     * Creates the two-output exact input deposit of [quote] from [zip321Uri], the request of
     * [co.electriccoin.zcash.ui.common.datasource.SwapMemoNoteDepositRequest]: the value to the quote's deposit
     * address and a zero-valued memo note to its [SwapQuote.depositMemoAddress].
     */
    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createExactInputMemoNoteSwapProposal(
        zip321Uri: String,
        quote: SwapQuote
    ): ExactInputSwapTransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createExactOutputSwapProposal(zecSend: ZecSend, quote: SwapQuote): ExactOutputSwapTransactionProposal

    @Throws(TransactionProposalNotCreatedException::class, InsufficientFundsException::class)
    suspend fun createShieldProposal()

    /**
     * Adopt an already-built IMMEDIATE send-max migration [proposal] as the current transaction, so
     * the migration sweep goes through the shared submit + Transaction Progress pipeline exactly
     * like a regular send (mirrors [KeystoneProposalRepository.setMigrationSweepProposal]).
     */
    fun setMigrationSweepProposal(proposal: Proposal, amount: Zatoshi)

    /** Adopt a built PQ migration [proposal] as the current transaction, to go through the shared review and submit. */
    fun setTPQMigrationProposal(proposal: Proposal)

    /** Submits the current proposal; [beforeSending] as in [ProposalDataSource.submitTransaction]. */
    suspend fun submit(beforeSending: suspend (txIds: List<String>) -> Unit = {}): SubmitResult

    suspend fun getTransactionProposal(): TransactionProposal

    fun clear()
}

@Suppress("TooManyFunctions")
class ZashiProposalRepositoryImpl(
    private val accountDataSource: AccountDataSource,
    private val proposalDataSource: ProposalDataSource,
    private val zashiSpendingKeyDataSource: ZashiSpendingKeyDataSource,
    private val signerCapabilitiesProvider: SignerCapabilitiesProvider,
    private val tpqMigrationEntry: TPQMigrationEntry,
) : ZashiProposalRepository {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override val transactionProposal = MutableStateFlow<TransactionProposal?>(null)

    override val submitState = MutableStateFlow<SubmitProposalState?>(null)

    override suspend fun createProposal(zecSend: ZecSend): RegularTransactionProposal =
        createProposalInternal {
            proposalDataSource.createProposal(
                account = accountDataSource.getSelectedAccount(),
                send = zecSend
            )
        }

    override suspend fun createZip321Proposal(zip321Uri: String): Zip321TransactionProposal =
        createProposalInternal {
            proposalDataSource.createZip321Proposal(
                account = accountDataSource.getSelectedAccount(),
                zip321Uri = zip321Uri
            )
        }

    override suspend fun createExactInputSwapProposal(
        zecSend: ZecSend,
        quote: SwapQuote,
    ): ExactInputSwapTransactionProposal =
        createProposalInternal {
            proposalDataSource.createExactInputProposal(
                account = accountDataSource.getSelectedAccount(),
                send = zecSend,
                quote = quote
            )
        }

    override suspend fun createExactInputMemoNoteSwapProposal(
        zip321Uri: String,
        quote: SwapQuote,
    ): ExactInputSwapTransactionProposal =
        createProposalInternal {
            proposalDataSource.createExactInputMemoNoteProposal(
                account = accountDataSource.getSelectedAccount(),
                zip321Uri = zip321Uri,
                quote = quote
            )
        }

    override suspend fun createExactOutputSwapProposal(
        zecSend: ZecSend,
        quote: SwapQuote,
    ): ExactOutputSwapTransactionProposal =
        createProposalInternal {
            proposalDataSource.createExactOutputProposal(
                account = accountDataSource.getSelectedAccount(),
                send = zecSend,
                quote = quote
            )
        }

    override suspend fun createShieldProposal() {
        createProposalInternal {
            proposalDataSource.createShieldProposal(
                account = accountDataSource.getSelectedAccount(),
            )
        }
    }

    override fun setMigrationSweepProposal(proposal: Proposal, amount: Zatoshi) {
        transactionProposal.update { MigrationSweepTransactionProposal(amount, proposal) }
    }

    override fun setTPQMigrationProposal(proposal: Proposal) {
        transactionProposal.update { TPQMigrationTransactionProposal(proposal) }
    }

    @Suppress("TooGenericExceptionCaught", "UseCheckOrError")
    override suspend fun submit(beforeSending: suspend (txIds: List<String>) -> Unit): SubmitResult =
        scope
            .async {
                val transactionProposal = transactionProposal.value
                if (transactionProposal == null) {
                    val cause = IllegalStateException("Transaction proposal is null")
                    submitState.update { SubmitProposalState.Result(SubmitResult.Error(cause)) }
                    throw cause
                } else {
                    submitState.update { SubmitProposalState.Submitting }
                    val result =
                        try {
                            submitProposal(transactionProposal, beforeSending)
                        } catch (e: Exception) {
                            submitState.update { SubmitProposalState.Result(SubmitResult.Error(e)) }
                            throw e
                        }
                    submitState.update { SubmitProposalState.Result(result) }
                    if (result is SubmitResult.Success) onSubmitted(transactionProposal)
                    result
                }
            }.await()

    private suspend fun submitProposal(
        transactionProposal: TransactionProposal,
        beforeSending: suspend (txIds: List<String>) -> Unit
    ): SubmitResult {
        val account =
            accountDataSource.getSelectedAccount() as? ZodlAccount
                ?: error("Only the Zodl account signs with the wallet seed")
        val sizeBound =
            signerCapabilitiesProvider.sizeBoundFor(
                account = account,
                proposal = transactionProposal
            )
        return when (transactionProposal) {
            is SdkTransactionProposal -> {
                zashiSpendingKeyDataSource.useZashiSeed { seed ->
                    proposalDataSource.submitTransaction(
                        proposal = transactionProposal.proposal,
                        account = account,
                        seed = seed,
                        sizeBound = sizeBound,
                        beforeSending = beforeSending,
                        submitDeadline = transactionProposal.submitDeadline
                    )
                }
            }
        }
    }

    /** The transaction is sent, so a failure here is only logged and never changes the result. */
    private suspend fun onSubmitted(transactionProposal: TransactionProposal) {
        runOrFallback("Unable to end the signer capabilities flow", fallback = Unit) {
            signerCapabilitiesProvider.endFlow()
        }
        if (transactionProposal is TPQMigrationTransactionProposal) {
            runOrFallback("Unable to complete the PQ migration entry", fallback = Unit) {
                tpqMigrationEntry.onMoveCompleted()
            }
        }
    }

    override suspend fun getTransactionProposal(): TransactionProposal = transactionProposal.filterNotNull().first()

    override fun clear() {
        transactionProposal.update { null }
        submitState.update { null }
    }

    private inline fun <T : TransactionProposal> createProposalInternal(block: () -> T): T {
        val proposal =
            try {
                block()
            } catch (e: TransactionProposalNotCreatedException) {
                Twig.error(e) { "Unable to create proposal" }
                transactionProposal.update { null }
                throw e
            } catch (e: InsufficientFundsException) {
                Twig.error(e) { "Insufficient funds" }
                transactionProposal.update { null }
                throw e
            }
        transactionProposal.update { proposal }
        return proposal
    }
}
