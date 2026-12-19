package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.SwapMemoNoteDepositRequest
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.LedgerMemoNoteDepositException
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.isLedgerMemoNoteDepositRefusal
import co.electriccoin.zcash.ui.common.model.isProposalTooLarge
import co.electriccoin.zcash.ui.common.model.requireSpendable
import co.electriccoin.zcash.ui.common.model.walletAddressOf
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal

/** How building the deposit proposal of a swap quote ended. */
sealed interface SwapProposalOutcome {
    /** The proposal was built. */
    data object Built : SwapProposalOutcome

    /** The proposal was not built and the failure was shown. */
    data object Failed : SwapProposalOutcome

    /**
     * The quote round the proposal was built for ended before the build did: nothing of it is kept, no other quote
     * is tried and nothing is shown, so it cannot land in the round that replaced it.
     */
    data object Dropped : SwapProposalOutcome

    /**
     * The deposit needs more notes than fit in one transaction within the account's size bound; [outcome] is how the
     * user left the too-many-notes sheet.
     */
    data class TooManyNotes(
        val outcome: TooManyNotesOutcome
    ) : SwapProposalOutcome
}

/**
 * Builds the ZEC deposit proposal of a swap quote for the selected account through the Zodl, Keystone or Ledger
 * pipeline; a quote with a [SwapQuote.depositMemoAddress] is paid by the two-output request of
 * [SwapMemoNoteDepositRequest]. Registered as a single so [buildLock] serialises builds across callers.
 */
class CreateSwapProposalUseCase(
    private val swapRepository: SwapAggregatorRepository,
    private val navigationRouter: NavigationRouter,
    private val navigateToErrorUseCase: NavigateToErrorUseCase,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val accountDataSource: AccountDataSource,
    private val synchronizerProvider: SynchronizerProvider,
    private val navigateToTooManyNotes: NavigateToTooManyNotesUseCase,
) {
    private val buildLock = Mutex()

    /**
     * Builds the proposal of [quote], falling back to the next-best quote of [round] while a deposit cannot be built
     * (iOS parity); the failure shown prefers too-many-notes, then insufficient funds, then the last one. Once [round]
     * is no longer current the build is [SwapProposalOutcome.Dropped] and touches nothing, so it never lands in the
     * round that replaced it.
     *
     * @param isQuoteScreenOpen true when the open quote screen is replaced by the failure in one navigation command.
     * @param round the quote round [quote] belongs to, read before the build waits for an earlier one to finish.
     */
    suspend fun build(
        quote: SwapQuote,
        isQuoteScreenOpen: Boolean = false,
        round: Long = swapRepository.round,
    ): SwapProposalOutcome =
        buildLock
            .withLock {
                val failures = mutableListOf<Exception>()
                var candidate: SwapQuote? = quote
                var isBuilt = false
                while (!isBuilt && candidate != null && swapRepository.round == round) {
                    val attemptFailure = buildOrFailure(candidate)
                    if (attemptFailure == null) {
                        isBuilt = true
                    } else {
                        failures += attemptFailure
                        candidate = swapRepository.nextQuoteAfter(candidate, round)
                    }
                }
                if (swapRepository.round != round) {
                    if (isBuilt) clearProposals()
                    Twig.info { "Swap deposit dropped: its quote round has ended" }
                    return SwapProposalOutcome.Dropped
                }
                if (isBuilt) return SwapProposalOutcome.Built
                swapRepository.clearQuote()
                failures.shownFailure() to swapRepository.round
            }.let { (failure, failedRound) ->
                if (swapRepository.round == failedRound) {
                    routeFailure(quote, failure, isQuoteScreenOpen)
                } else {
                    Twig.info { "Swap deposit failure dropped: a new quote round started before it was shown" }
                    SwapProposalOutcome.Dropped
                }
            }

    /**
     * Builds the proposal of [quote] and returns null, or clears every proposal and returns why it could not be
     * built.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun buildOrFailure(quote: SwapQuote): Exception? {
        clearProposals()
        return try {
            createProposal(quote)
            null
        } catch (e: CancellationException) {
            clearProposals()
            throw e
        } catch (e: Exception) {
            clearProposals()
            Twig.warn { "Swap deposit for ${quote.provider} could not be built: ${e.javaClass.simpleName}" }
            e
        }
    }

    /**
     * Shows [failure], the one of a build in which no quote could be built (see [shownFailure]). It runs once the
     * build has released its lock, since the too-many-notes sheet waits for the user's answer.
     */
    private suspend fun routeFailure(
        quote: SwapQuote,
        failure: Exception,
        isQuoteScreenOpen: Boolean
    ): SwapProposalOutcome =
        when {
            failure.isProposalTooLarge() -> {
                navigateToTooManyNotes.outcomeFor(quote, isQuoteScreenOpen)
            }

            failure is InsufficientFundsException -> {
                navigationRouter.showFailure(InsufficientFundsArgs, isQuoteScreenOpen)
                SwapProposalOutcome.Failed
            }

            failure is TexUnsupportedOnKSException -> {
                val isLedger = accountDataSource.getSelectedAccount() is LedgerAccount
                navigationRouter.showFailure(TEXUnsupportedArgs(isLedger = isLedger), isQuoteScreenOpen)
                SwapProposalOutcome.Failed
            }

            else -> {
                navigateToErrorUseCase(ErrorArgs.General(failure)) { showFailure(it, isQuoteScreenOpen) }
                SwapProposalOutcome.Failed
            }
        }

    /** Drops the proposal of every account type, so no proposal of an earlier quote can be submitted. */
    fun clearProposals() {
        zashiProposalRepository.clear()
        keystoneProposalRepository.clear()
        ledgerProposalPipeline.clear()
    }

    /**
     * Whether the selected account already holds the whole deposit proposal of [quote]: one that pays it and, for a
     * Keystone or Ledger account, whose PCZT was created.
     */
    suspend fun isBuilt(quote: SwapQuote): Boolean =
        when (accountDataSource.getSelectedAccount()) {
            is KeystoneAccount -> {
                keystoneProposalRepository.transactionProposal.value.isDepositOf(quote) &&
                    keystoneProposalRepository.getProposalPCZT() != null
            }

            is LedgerAccount -> {
                ledgerProposalPipeline.transactionProposal.value.isDepositOf(quote) &&
                    ledgerProposalPipeline.getProposalPCZT() != null
            }

            is ViewOnlyAccount -> {
                false
            }

            is ZodlAccount -> {
                zashiProposalRepository.transactionProposal.value.isDepositOf(quote)
            }
        }

    /**
     * Spends from the selected account, so an account that cannot spend is refused before anything is derived from
     * the quote.
     */
    private suspend fun createProposal(quote: SwapQuote) {
        val account = accountDataSource.getSelectedAccount().requireSpendable()
        Twig.info { "Swap quote deposit address: ${quote.depositAddress::class.simpleName}" }
        val memoAddress = quote.depositMemoAddress
        if (memoAddress == null) {
            createSendProposal(account, quote)
        } else {
            createMemoNoteProposal(account, quote, memoAddress)
        }
    }

    /**
     * The two-output deposit of [quote], which sells with an exact input only: its value to the deposit address and
     * a zero-valued note carrying the deposit memo to [memoAddress]. A Ledger never shows that note, so a
     * [LedgerAccount] is refused with [LedgerMemoNoteDepositException] before anything is proposed, and [build] falls
     * back to the next quote.
     *
     * MOB-2996: re-enable SwapKit memo-note deposits (Maya, and Flashnet once enabled) for Ledger accounts once the
     * Zcash app displays zero-valued memo outputs.
     */
    @Suppress("ThrowsCount")
    private suspend fun createMemoNoteProposal(account: WalletAccount, quote: SwapQuote, memoAddress: SwapAddress) {
        if (quote.mode != EXACT_INPUT) {
            throw UnsupportedOperationException("A memo note deposit pays an exact input only, not ${quote.mode}")
        }
        val zip321Uri =
            SwapMemoNoteDepositRequest.uri(
                vaultAddress = quote.depositAddress.address,
                amount = quote.amountIn.toExactQuoteZatoshi(),
                memoAddress = memoAddress.address,
                memo = checkNotNull(quote.depositMemo) { "A memo note deposit needs a deposit memo" },
            )
        when (account) {
            is KeystoneAccount -> {
                keystoneProposalRepository.createExactInputMemoNoteSwapProposal(zip321Uri, quote)
                keystoneProposalRepository.createPCZTFromProposal()
            }

            is LedgerAccount -> {
                throw LedgerMemoNoteDepositException()
            }

            is ViewOnlyAccount -> {
                throw AccountOperationUnsupportedException.viewOnly()
            }

            is ZodlAccount -> {
                zashiProposalRepository.createExactInputMemoNoteSwapProposal(zip321Uri, quote)
            }
        }
    }

    @Suppress("ThrowsCount")
    private suspend fun createSendProposal(account: WalletAccount, quote: SwapQuote) {
        val send =
            ZecSend(
                destination = getWalletAddress(quote.depositAddress.address),
                amount = quote.amountIn.toExactQuoteZatoshi(),
                memo = Memo(quote.depositMemo.orEmpty()),
                proposal = null
            )

        when (account) {
            is KeystoneAccount -> {
                when (quote.mode) {
                    EXACT_INPUT -> keystoneProposalRepository.createExactInputSwapProposal(send, quote)
                    EXACT_OUTPUT -> keystoneProposalRepository.createExactOutputSwapProposal(send, quote)
                    FLEX_INPUT -> throw UnsupportedOperationException("Flex input swap not supported")
                }
                keystoneProposalRepository.createPCZTFromProposal()
            }

            is LedgerAccount -> {
                when (quote.mode) {
                    EXACT_INPUT -> ledgerProposalPipeline.createExactInputSwapProposal(send, quote)
                    EXACT_OUTPUT -> ledgerProposalPipeline.createExactOutputSwapProposal(send, quote)
                    FLEX_INPUT -> throw UnsupportedOperationException("Flex input swap not supported")
                }
                ledgerProposalPipeline.createPCZTFromProposal()
            }

            is ViewOnlyAccount -> {
                throw AccountOperationUnsupportedException.viewOnly()
            }

            is ZodlAccount -> {
                when (quote.mode) {
                    EXACT_INPUT -> zashiProposalRepository.createExactInputSwapProposal(send, quote)
                    EXACT_OUTPUT -> zashiProposalRepository.createExactOutputSwapProposal(send, quote)
                    FLEX_INPUT -> throw UnsupportedOperationException("Flex input swap not supported")
                }
            }
        }
    }

    /**
     * The typed deposit address ([walletAddressOf]): a PQ-only one becomes a [WalletAddress.TPQ], so it is
     * refused or reviewed as the transparent-like recipient it is.
     */
    private suspend fun getWalletAddress(address: String): WalletAddress {
        val synchronizer = synchronizerProvider.getSynchronizer()
        val type = synchronizer.validateAddress(address)
        return synchronizer.walletAddressOf(address, type)
            ?: throw IllegalStateException((type as? AddressType.Invalid)?.reason)
    }
}

private fun TransactionProposal?.isDepositOf(quote: SwapQuote): Boolean =
    (this as? SwapTransactionProposal)?.pays(quote) == true

/**
 * The failure to show when no quote of a round could be built, as on iOS: a deposit needing too many notes ahead of
 * insufficient funds, insufficient funds ahead of any other failure, else the last one. A Ledger's refusal of a memo
 * note deposit ([LedgerMemoNoteDepositException], thrown itself or as the cause) shows only when every quote failed
 * with it, since another quote's failure says more about why the swap cannot go ahead.
 */
private fun List<Exception>.shownFailure(): Exception =
    firstOrNull { it.isProposalTooLarge() }
        ?: firstOrNull { it is InsufficientFundsException }
        ?: lastOrNull { !it.isLedgerMemoNoteDepositRefusal() }
        ?: last()

/** The best quote of [round] left once [failed]'s is dropped; null when it cannot be dropped or none is left. */
private suspend fun SwapAggregatorRepository.nextQuoteAfter(failed: SwapQuote, round: Long): SwapQuote? =
    if (dropQuote(failed.provider, round)) (quote.first() as? SwapQuoteData.Success)?.quote else null

/** Shows the failure [route], in place of the quote screen when it is open, in one navigation command. */
private fun NavigationRouter.showFailure(route: Any, isQuoteScreenOpen: Boolean) =
    if (isQuoteScreenOpen) replaceFrom(SwapQuoteArgs::class, route) else forward(route)

/**
 * Shows the too-many-notes destination for [quote]'s deposit and returns how it ended. Under the open quote screen
 * of a swap, which is closing, the swap form shows it instead ([NavigateToTooManyNotesUseCase.requestOnSwapForm]);
 * under that of a payment, it replaces the quote screen.
 */
private suspend fun NavigateToTooManyNotesUseCase.outcomeFor(
    quote: SwapQuote,
    isQuoteScreenOpen: Boolean
): SwapProposalOutcome =
    when {
        !isQuoteScreenOpen -> {
            SwapProposalOutcome.TooManyNotes(this())
        }

        quote.mode == EXACT_OUTPUT -> {
            SwapProposalOutcome.TooManyNotes(replacingQuote())
        }

        else -> {
            requestOnSwapForm()
            SwapProposalOutcome.Failed
        }
    }

private fun BigDecimal.toExactQuoteZatoshi(): Zatoshi =
    try {
        Zatoshi(longValueExact())
    } catch (e: ArithmeticException) {
        throw InvalidSwapQuoteAmountException(this, e)
    }

private class InvalidSwapQuoteAmountException(
    amount: BigDecimal,
    cause: ArithmeticException
) : IllegalArgumentException("Swap quote amount must be an exact zatoshi value: $amount", cause)
