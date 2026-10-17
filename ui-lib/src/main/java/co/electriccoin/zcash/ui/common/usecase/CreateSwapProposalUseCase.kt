package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.SwapMemoNoteDepositRequest
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.ZashiAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedArgs
import kotlinx.coroutines.CancellationException
import java.math.BigDecimal

/**
 * Builds the ZEC deposit proposal of a swap quote for the selected account, through the Zashi, Keystone (PCZT) or
 * Ledger pipeline. A quote without a [SwapQuote.depositMemoAddress] is paid by a send of its exact input to its
 * deposit address carrying its [SwapQuote.depositMemo]. A quote with one (the SwapKit-routed providers) is paid by
 * one transaction with two outputs, proposed from the ZIP-321 request of [SwapMemoNoteDepositRequest]: the exact
 * input to the deposit address without a memo, and a zero-valued note carrying the memo to the memo note address.
 */
class CreateSwapProposalUseCase(
    private val navigationRouter: NavigationRouter,
    private val navigateToErrorUseCase: NavigateToErrorUseCase,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val accountDataSource: AccountDataSource,
    private val synchronizerProvider: SynchronizerProvider,
) {
    /**
     * Clears every proposal holder, then builds the proposal of [quote]. On failure it clears [swapRepository]'s
     * quote and every proposal, and routes to the TEX-unsupported, insufficient-funds or error screen. A build
     * cancelled midway clears every proposal too, so a proposal whose PCZT was never created cannot be confirmed.
     *
     * @param isQuoteScreenOpen true when the build runs under the open quote screen, as after picking another
     * provider: on failure the quote screen, which has no quote left to show, is closed back to the swap or pay
     * form before the failure is shown.
     * @return whether the proposal was built.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend operator fun invoke(
        quote: SwapQuote,
        swapRepository: SwapRepository,
        isQuoteScreenOpen: Boolean = false,
    ): Boolean {
        clearProposals()
        return try {
            createProposal(quote)
            true
        } catch (e: CancellationException) {
            clearProposals()
            throw e
        } catch (_: TexUnsupportedOnKSException) {
            dropQuote(quote, swapRepository, isQuoteScreenOpen)
            val isLedger = accountDataSource.getSelectedAccount() is LedgerAccount
            navigationRouter.forward(TEXUnsupportedArgs(isLedger = isLedger))
            false
        } catch (_: InsufficientFundsException) {
            dropQuote(quote, swapRepository, isQuoteScreenOpen)
            navigationRouter.forward(InsufficientFundsArgs)
            false
        } catch (e: Exception) {
            dropQuote(quote, swapRepository, isQuoteScreenOpen)
            navigateToErrorUseCase(ErrorArgs.General(e))
            false
        }
    }

    private fun dropQuote(quote: SwapQuote, swapRepository: SwapRepository, isQuoteScreenOpen: Boolean) {
        swapRepository.clearQuote()
        clearProposals()
        if (isQuoteScreenOpen) {
            navigationRouter.backTo(if (quote.mode == EXACT_OUTPUT) PayArgs::class else SwapArgs::class)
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

            is ZashiAccount -> {
                zashiProposalRepository.transactionProposal.value.isDepositOf(quote)
            }
        }

    private fun TransactionProposal?.isDepositOf(quote: SwapQuote): Boolean =
        (this as? SwapTransactionProposal)?.pays(quote) == true

    private suspend fun createProposal(quote: SwapQuote) {
        val memoAddress = quote.depositMemoAddress
        if (memoAddress == null) createSendProposal(quote) else createMemoNoteProposal(quote, memoAddress)
    }

    /**
     * The two-output deposit of [quote], which sells with an exact input only: its value to the deposit address and
     * a zero-valued note carrying the deposit memo to [memoAddress].
     */
    private suspend fun createMemoNoteProposal(quote: SwapQuote, memoAddress: SwapAddress) {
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
        when (accountDataSource.getSelectedAccount()) {
            is KeystoneAccount -> {
                keystoneProposalRepository.createExactInputMemoNoteSwapProposal(zip321Uri, quote)
                keystoneProposalRepository.createPCZTFromProposal()
            }

            is LedgerAccount -> {
                ledgerProposalPipeline.createExactInputMemoNoteSwapProposal(zip321Uri, quote)
                ledgerProposalPipeline.createPCZTFromProposal()
            }

            is ZashiAccount -> {
                zashiProposalRepository.createExactInputMemoNoteSwapProposal(zip321Uri, quote)
            }
        }
    }

    @Suppress("ThrowsCount")
    private suspend fun createSendProposal(quote: SwapQuote) {
        val send =
            ZecSend(
                destination = getWalletAddress(quote.depositAddress.address),
                amount = quote.amountIn.toExactQuoteZatoshi(),
                memo = Memo(quote.depositMemo.orEmpty()),
                proposal = null
            )

        when (accountDataSource.getSelectedAccount()) {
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

            is ZashiAccount -> {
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
