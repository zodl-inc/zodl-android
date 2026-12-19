package co.electriccoin.zcash.ui.screen.swap.quote

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.GiftCardAddressNotAllowedException
import co.electriccoin.zcash.ui.common.datasource.QuoteLowAmountException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.gift.GiftResources
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.NEAR_GENERIC_QUOTE_ERROR
import co.electriccoin.zcash.ui.common.provider.OhttpNearErrorException
import co.electriccoin.zcash.ui.common.provider.ResponseWithNearErrorException
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.TPQSpendWarningRepository
import co.electriccoin.zcash.ui.common.usecase.CancelSwapQuoteUseCase
import co.electriccoin.zcash.ui.common.usecase.CancelSwapUseCase
import co.electriccoin.zcash.ui.common.usecase.CreateSwapProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.SelectSwapProviderUseCase
import co.electriccoin.zcash.ui.common.usecase.SubmitProposalUseCase
import co.electriccoin.zcash.ui.common.viewmodel.TPQ_WARNING_SHEET_HIDE_DELAY_MS
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.screen.reviewtransaction.TPQSpendFlow
import co.electriccoin.zcash.ui.screen.reviewtransaction.tpqSpendUse
import co.electriccoin.zcash.ui.screen.reviewtransaction.tpqSpendingWarningSheetState
import co.electriccoin.zcash.ui.screen.swap.orconfirmation.ORSwapConfirmationArgs
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

internal class SwapQuoteVM(
    private val observeProposal: ObserveProposalUseCase,
    observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase,
    applicationStateProvider: ApplicationStateProvider,
    private val swapRepository: SwapAggregatorRepository,
    private val cancelSwapQuote: CancelSwapQuoteUseCase,
    private val cancelSwap: CancelSwapUseCase,
    private val swapQuoteSuccessMapper: SwapQuoteVMMapper,
    private val submitProposal: SubmitProposalUseCase,
    private val selectSwapProvider: SelectSwapProviderUseCase,
    private val createSwapProposal: CreateSwapProposalUseCase,
    private val navigationRouter: NavigationRouter,
    private val giftResources: GiftResources,
    private val tpqSpendWarnings: TPQSpendWarningRepository,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private var selectProviderJob: Job? = null

    private val tpqSpendingWarningSheet = MutableStateFlow<ZashiConfirmationState?>(null)

    /**
     * The PQ spending warning (MOB-2986) over the quote at Confirm, or null. The input screen asks first, from the
     * amount alone; this one shows only when the real proposal spends PQ transparent funds the amount did not reveal
     * (fees, slippage, provider costs, unusable prices) and the input screen did not warn for this transaction.
     */
    val tpqSpendingWarning: StateFlow<ZashiConfirmationState?> = tpqSpendingWarningSheet.asStateFlow()

    private var selectingProvider: SwapProvider? = null

    /** The generation of the latest provider selection; only that one may end [isSelectingProvider]. */
    private var selectionGeneration = 0

    /**
     * Whether a provider selection is running. Its proposal can be emitted before a Keystone or Ledger PCZT
     * exists, so Confirm waits for the whole selection; when it ends, readiness is checked again.
     */
    private val isSelectingProvider = MutableStateFlow(false)

    private var confirmLoadingDelayJob: Job? = null

    /** Whether the running provider selection has outlasted [CONFIRM_LOADING_DELAY_MS], so Confirm shows loading. */
    private val isSelectionSlow = MutableStateFlow(false)

    /** Whether a Confirm tap made during a provider selection waits for that selection to finish. */
    private val isConfirmPending = MutableStateFlow(false)

    private val providerSwitch =
        combine(isSelectingProvider, isSelectionSlow, isConfirmPending) { isSelecting, isSlow, isPending ->
            when {
                !isSelecting -> ProviderSwitch.NONE
                isSlow || isPending -> ProviderSwitch.LOADING
                else -> ProviderSwitch.QUIET
            }
        }

    val state: StateFlow<SwapQuoteState?> =
        combine(
            swapRepository.quote.filterNotNull(),
            swapRepository.quotes,
            observeProposal.observeNullable(),
            observeSelectedWalletAccount.require().distinctUntilChangedBy { it.sdkAccount.accountUuid to it.name },
            providerSwitch,
        ) { quote, quotes, proposal, account, switch ->
            when (quote) {
                SwapQuoteData.Loading -> null
                is SwapQuoteData.Error -> createErrorState(quote)
                is SwapQuoteData.Success -> createState(proposal, quote, quotes, account, switch)
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null
        )

    init {
        applicationStateProvider
            .observeOnForeground()
            .onEach {
                val quote = (swapRepository.quote.first() as? SwapQuoteData.Success)?.quote ?: return@onEach

                if ((Clock.System.now() - quote.timestamp) >= 3.minutes) {
                    cancelSwapQuote()
                }
            }.launchIn(viewModelScope)
    }

    /**
     * Only a proposal that pays the quote on screen is shown, and Confirm turns on only once that proposal is
     * fully built (see [CreateSwapProposalUseCase.isBuilt]): for a Keystone or Ledger account, with its PCZT.
     * While a provider selection still builds it, Confirm keeps its normal look for [CONFIRM_LOADING_DELAY_MS] and
     * shows loading after that, or as soon as the user taps it (see [confirm]).
     */
    private suspend fun createState(
        proposal: TransactionProposal?,
        quote: SwapQuoteData.Success,
        quotes: List<SwapQuoteData>?,
        account: WalletAccount,
        switch: ProviderSwitch,
    ): SwapQuoteState.Success =
        swapQuoteSuccessMapper.createState(
            state =
                SwapQuoteInternalState(
                    proposal = (proposal as? SwapTransactionProposal)?.takeIf { it.pays(quote.quote) },
                    quote = quote.quote,
                    account = account,
                    isProposalBuilt = switch == ProviderSwitch.NONE && createSwapProposal.isBuilt(quote.quote),
                    isSwitchingProvider = switch == ProviderSwitch.QUIET
                ),
            successQuotes = quotes?.filterIsInstance<SwapQuoteData.Success>()?.map { it.quote }.orEmpty(),
            back = predictiveBack,
            onSubmitQuoteClick = ::onSubmitQuoteClick,
            onNavigateToOnRampSwap = ::onNavigateToOnRampSwap,
            onSelectProvider = ::onSelectProvider
        )

    /**
     * A tap on the provider whose selection is still running is ignored, so it cannot cancel that selection's
     * proposal build. A tap on another provider cancels the running selection and waits for it to stop before it
     * starts. The wait cannot be cancelled: a selection cancelled while it waits still waits for every older one,
     * whose native build keeps running after its cancellation and clears the proposals when it stops, so two never
     * build proposals at once and an older selection never clears the proposal of a newer one.
     *
     * Confirm shows loading only once selections have run without a break for [CONFIRM_LOADING_DELAY_MS], so a quick
     * rebuild never makes it flicker.
     */
    private fun onSelectProvider(provider: SwapProvider) {
        val previous = selectProviderJob
        if (previous?.isActive == true && selectingProvider == provider) return
        selectingProvider = provider
        val generation = ++selectionGeneration
        if (!isSelectingProvider.value) {
            confirmLoadingDelayJob =
                viewModelScope.launch {
                    delay(CONFIRM_LOADING_DELAY_MS.milliseconds)
                    isSelectionSlow.update { true }
                }
        }
        isSelectingProvider.update { true }
        selectProviderJob =
            viewModelScope.launch {
                try {
                    withContext(NonCancellable) { previous?.cancelAndJoin() }
                    ensureActive()
                    selectSwapProvider(provider)
                } finally {
                    if (generation == selectionGeneration) {
                        confirmLoadingDelayJob?.cancel()
                        isSelectionSlow.update { false }
                        isSelectingProvider.update { false }
                    }
                }
            }
    }

    private fun onNavigateToOnRampSwap() = confirm { navigationRouter.forward(ORSwapConfirmationArgs) }

    /**
     * Runs [action] right away when no provider selection is running. A tap during a selection waits for it
     * instead, with Confirm loading, and runs [action] only if no newer selection started meanwhile and the quote
     * then shown is the selected provider's, with its whole deposit proposal built (for Keystone and Ledger, with
     * its PCZT); otherwise the tap is dropped. Further taps while one waits are ignored, so it runs [action] once.
     */
    private fun confirm(action: suspend () -> Unit) {
        val selection = selectProviderJob
        if (selection?.isActive != true) {
            viewModelScope.launch { action() }
            return
        }
        if (isConfirmPending.value) return
        val generation = selectionGeneration
        val provider = selectingProvider
        isConfirmPending.update { true }
        viewModelScope.launch {
            val isReady =
                try {
                    selection.join()
                    val shown = (swapRepository.quote.first() as? SwapQuoteData.Success)?.quote
                    generation == selectionGeneration &&
                        shown != null &&
                        shown.provider == provider &&
                        (shown.destinationAsset.isZCashAsset || createSwapProposal.isBuilt(shown))
                } finally {
                    isConfirmPending.update { false }
                }
            if (isReady) action()
        }
    }

    private fun createErrorState(quote: SwapQuoteData.Error): SwapQuoteState.Error {
        val message =
            when (quote.exception) {
                is GiftCardAddressNotAllowedException -> {
                    giftResources.swapLinkError()
                }

                is QuoteLowAmountException if quote.exception.amountFormatted != null -> {
                    stringRes(
                        R.string.swap_quote_error_too_low_try_at_least,
                        stringResByDynamicCurrencyNumber(
                            amount = quote.exception.amountFormatted,
                            ticker = quote.exception.asset.tokenTicker
                        )
                    )
                }

                is QuoteLowAmountException -> {
                    stringRes(R.string.swap_quote_error_too_low_try_higher)
                }

                is ResponseWithNearErrorException if !quote.exception.error.message
                    .contains(NEAR_GENERIC_QUOTE_ERROR, ignoreCase = true) -> {
                    stringRes(quote.exception.error.message)
                }

                is OhttpNearErrorException if !quote.exception.error.message
                    .contains(NEAR_GENERIC_QUOTE_ERROR, ignoreCase = true) -> {
                    stringRes(quote.exception.error.message)
                }

                else -> {
                    when (quote.mode) {
                        EXACT_INPUT, FLEX_INPUT -> stringRes(R.string.swap_quoteUnavailableSwap)
                        EXACT_OUTPUT -> stringRes(R.string.swap_quoteUnavailable)
                    }
                }
            }

        return SwapQuoteState.Error(
            icon = imageRes(R.drawable.ic_error_circle),
            title = stringRes(R.string.swapAndPay_quoteUnavailable),
            subtitle = message,
            negativeButton =
                ButtonState(
                    text =
                        when (quote.mode) {
                            EXACT_INPUT, FLEX_INPUT -> stringRes(R.string.swapAndPay_cancelSwap)
                            EXACT_OUTPUT -> stringRes(R.string.swapAndPay_cancelPayment)
                        },
                    onClick = ::onCancelPaymentClick
                ),
            positiveButton =
                ButtonState(
                    text =
                        when (quote.mode) {
                            EXACT_INPUT, FLEX_INPUT -> stringRes(R.string.swapAndPay_editSwap)
                            EXACT_OUTPUT -> stringRes(R.string.swapAndPay_editPayment)
                        },
                    onClick = ::onBack
                ),
            back = predictiveBack
        )
    }

    private fun onBack() = cancelSwapQuote()

    private fun onSubmitQuoteClick() =
        confirm {
            if (isContinuingPastTPQWarning) return@confirm
            val warning = createTPQSpendingWarning()
            if (warning == null) submitProposal() else tpqSpendingWarningSheet.update { warning }
        }

    /**
     * The warning from the real proposal. Null once the input screen or an earlier Confirm warned for this
     * transaction. Cancel sends nothing and keeps the quote, with the user's values, as it is.
     */
    private suspend fun createTPQSpendingWarning(): ZashiConfirmationState? {
        if (tpqSpendWarnings.isWarned.value) return null
        val quote = (swapRepository.quote.first() as? SwapQuoteData.Success)?.quote
        val use =
            (observeProposal.observeNullable().first() as? SwapTransactionProposal)
                ?.proposal
                ?.tpqSpendUse()
        return tpqSpendingWarningSheetState(
            flow = if (quote?.mode == EXACT_OUTPUT) TPQSpendFlow.PAYMENT else TPQSpendFlow.SWAP,
            use = use,
            onContinue = ::onTPQWarningContinue,
            onCancel = { tpqSpendingWarningSheet.update { null } },
        )
    }

    /** Whether Continue Anyway is waiting for the warning sheet to hide; a Confirm tap meanwhile does nothing. */
    private var isContinuingPastTPQWarning = false

    /**
     * Hides the warning, then submits once the sheet had time to animate out, as
     * [co.electriccoin.zcash.ui.common.viewmodel.TPQSpendWarningGate] does.
     */
    private fun onTPQWarningContinue() {
        tpqSpendingWarningSheet.update { null }
        tpqSpendWarnings.setWarned(true)
        confirm {
            isContinuingPastTPQWarning = true
            try {
                delay(TPQ_WARNING_SHEET_HIDE_DELAY_MS.milliseconds)
            } finally {
                isContinuingPastTPQWarning = false
            }
            submitProposal()
        }
    }

    private fun onCancelPaymentClick() = cancelSwap()

    /** The provider selection Confirm has to account for. */
    private enum class ProviderSwitch {
        /** No selection is running. */
        NONE,

        /** A selection is running briefly and no Confirm tap waits for it: Confirm keeps its normal look. */
        QUIET,

        /** A selection has run past [CONFIRM_LOADING_DELAY_MS], or a Confirm tap waits for it. */
        LOADING
    }
}

/** How long a provider selection may rebuild the proposal before Confirm shows loading. */
internal const val CONFIRM_LOADING_DELAY_MS = 300L

/**
 * @param proposal the deposit proposal of [quote], or null while none that pays it exists yet.
 * @param isProposalBuilt whether the whole deposit proposal of [quote] is built and no provider selection is
 * running: for a Keystone or Ledger account, its PCZT exists too.
 * @param isSwitchingProvider whether a provider selection is rebuilding the proposal briefly, with no Confirm tap
 * waiting for it: Confirm stays enabled without loading, and a tap waits for the rebuild.
 */
internal data class SwapQuoteInternalState(
    val proposal: SwapTransactionProposal?,
    val quote: SwapQuote,
    val account: WalletAccount,
    val isProposalBuilt: Boolean,
    val isSwitchingProvider: Boolean = false,
) {
    /**
     * Whether Confirm can be pressed: a swap into ZEC needs no proposal, every other quote needs the fully built
     * proposal that pays it.
     */
    val isConfirmable: Boolean = quote.destinationAsset.isZCashAsset || (proposal != null && isProposalBuilt)

    val total: BigDecimal = quote.getTotal(proposal?.proposal)
    val totalUsd: BigDecimal? = quote.getTotalUsd(proposal?.proposal)
    val totalFees = quote.affiliateFee
    val totalFeesZatoshi: Zatoshi = quote.getTotalFeesZatoshi(proposal?.proposal)
    val totalFeesUsd: BigDecimal = quote.getTotalFeesUsd(proposal?.proposal)
}
