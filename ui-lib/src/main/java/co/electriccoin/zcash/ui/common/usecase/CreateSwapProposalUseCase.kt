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
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.isProposalTooLarge
import co.electriccoin.zcash.ui.common.model.requireSpendable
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
 * Builds the ZEC deposit proposal of a swap quote for the selected account, through the Zodl, Keystone (PCZT) or
 * Ledger pipeline. A quote without a [SwapQuote.depositMemoAddress] is paid by a send of its exact input to its
 * deposit address carrying its [SwapQuote.depositMemo]. A quote with one (the SwapKit-routed providers) is paid by
 * one transaction with two outputs, proposed from the ZIP-321 request of [SwapMemoNoteDepositRequest]: the exact
 * input to the deposit address without a memo, and a zero-valued note carrying the memo to the memo note address.
 * Either deposit is proposed within the size bound of the account's signer, so a deposit needing too many notes
 * ends on the too-many-notes sheet whichever provider quoted it.
 *
 * Builds run one at a time, across every caller, so a build of an earlier quote round still running when a new
 * round starts finishes, sees that its round has ended and drops its result before the new round's build starts.
 * Registered as a single for that reason.
 */
class CreateSwapProposalUseCase(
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
     * [build], reduced to whether the proposal was built.
     *
     * @return whether the proposal was built.
     */
    suspend operator fun invoke(
        quote: SwapQuote,
        swapRepository: SwapAggregatorRepository,
        isQuoteScreenOpen: Boolean = false,
        round: Long = swapRepository.round,
    ): Boolean = build(quote, swapRepository, isQuoteScreenOpen, round) == SwapProposalOutcome.Built

    /**
     * Builds the proposal of [quote], each attempt clearing every proposal holder first. When the deposit cannot be
     * built, the quote is dropped from [round] ([SwapAggregatorRepository.dropQuote]) and the proposal of the best
     * quote left is built instead, until one is built or none is left. Only then does the failure show: every
     * proposal and [swapRepository]'s quote are cleared, and it routes to the too-many-notes sheet when any attempt
     * needed more notes than fit in one transaction, else to insufficient funds when any attempt ran out of funds,
     * else to the TEX-unsupported or error screen of the last failure. A build cancelled midway clears every proposal
     * too, so a proposal whose PCZT was never created cannot be confirmed.
     *
     * Once [round] is no longer [swapRepository]'s current round, as when the user left the quote or requested a new
     * one meanwhile, the build stops with [SwapProposalOutcome.Dropped]: a proposal it built is cleared, no other
     * quote is tried, and neither the quote nor the navigation is touched. The failure is shown only while the round
     * the build's own clearing of the quote started is still current, so a round started after the build released
     * its lock is not interrupted by it either (iOS drops such an orphaned failure too).
     *
     * @param isQuoteScreenOpen true when the build runs under the open quote screen, as after picking another
     * provider: on failure the quote screen, which has no quote left to show, is replaced by the failure in one
     * navigation command, so it closes back to the swap or pay form underneath. A swap deposit with too many notes is
     * then handed to the swap form ([NavigateToTooManyNotesUseCase.requestOnSwapForm]), which outlives the closed
     * quote screen, shows the sheet in its place and handles the outcome as after its own quote request; the result
     * is [SwapProposalOutcome.Failed].
     * @param round the quote round [quote] belongs to, read before the build waits for an earlier one to finish.
     */
    suspend fun build(
        quote: SwapQuote,
        swapRepository: SwapAggregatorRepository,
        isQuoteScreenOpen: Boolean = false,
        round: Long = swapRepository.round,
    ): SwapProposalOutcome {
        var failure: Exception? = null
        var failedRound = round
        val outcome =
            buildLock.withLock {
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
                when {
                    swapRepository.round != round -> {
                        if (isBuilt) clearProposals()
                        Twig.info { "Swap deposit dropped: its quote round has ended" }
                        SwapProposalOutcome.Dropped
                    }

                    isBuilt -> {
                        SwapProposalOutcome.Built
                    }

                    else -> {
                        swapRepository.clearQuote()
                        failedRound = swapRepository.round
                        failure = failures.shownFailure()
                        SwapProposalOutcome.Failed
                    }
                }
            }
        val shown = failure ?: return outcome
        return if (swapRepository.round == failedRound) {
            routeFailure(quote, shown, isQuoteScreenOpen)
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
     * a zero-valued note carrying the deposit memo to [memoAddress].
     */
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
                ledgerProposalPipeline.createExactInputMemoNoteSwapProposal(zip321Uri, quote)
                ledgerProposalPipeline.createPCZTFromProposal()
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

    private suspend fun getWalletAddress(address: String): WalletAddress =
        when (val result = synchronizerProvider.getSynchronizer().validateAddress(address)) {
            AddressType.Shielded -> WalletAddress.Sapling.new(address)
            AddressType.Tex -> WalletAddress.Tex.new(address)
            AddressType.Transparent -> WalletAddress.Transparent.new(address)
            AddressType.Unified -> WalletAddress.Unified.new(address)
            is AddressType.Invalid -> throw IllegalStateException(result.reason)
        }
}

private fun TransactionProposal?.isDepositOf(quote: SwapQuote): Boolean =
    (this as? SwapTransactionProposal)?.pays(quote) == true

/**
 * The failure to show when no quote of a round could be built, as on iOS: a deposit needing too many notes ahead of
 * insufficient funds, insufficient funds ahead of any other failure, else the last one.
 */
private fun List<Exception>.shownFailure(): Exception =
    firstOrNull { it.isProposalTooLarge() } ?: firstOrNull { it is InsufficientFundsException } ?: last()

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
    val amount: BigDecimal,
    cause: ArithmeticException
) : IllegalArgumentException("Swap quote amount must be an exact zatoshi value: $amount", cause)
