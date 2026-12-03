package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.provider.IsSwapRefundWarningDismissedStorageProvider
import co.electriccoin.zcash.ui.screen.swap.refundwarning.SwapRefundWarningArgs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import java.math.BigDecimal
import kotlin.time.Duration.Companion.milliseconds

/**
 * Gates a swap or payment behind the sub-$300 "no refunds" warning sheet, which only applies to NEAR. All
 * three surfaces share the sheet: Swap to ZEC and CrossPay, which only NEAR serves, raise it before the quote
 * ([invoke]); Swap from ZEC, where the user picks the provider on the quote sheet, raises it on Confirm and only
 * for a NEAR quote ([forSelectedQuote]). The "Don't show this message again" flag that suppresses it is kept per
 * surface, so silencing the warning on Swap leaves it armed for CrossPay.
 */
class NavigateToSwapRefundWarningUseCase(
    private val navigationRouter: NavigationRouter,
    private val isSwapRefundWarningDismissed: IsSwapRefundWarningDismissedStorageProvider,
) {
    private val pipeline = MutableSharedFlow<SwapRefundWarningPipelineResult>()

    /**
     * Guards against a second sheet being pushed while one is already awaiting its result, which
     * would leave the first caller suspended forever. A plain field needs no synchronisation: every
     * caller enters through a `viewModelScope` coroutine, so all reads and writes happen on Main.
     */
    private var isPending = false

    /**
     * Suspends until the user resolves the warning: `true` means carry on to the quote, `false`
     * means the user backed out or a sheet was already pending. Returns `true` without showing
     * anything when the amount is at or above the threshold, or when the warning has already been
     * dismissed for good on this surface.
     *
     * The threshold is evaluated on the app's own pre-quote estimate of the USD value being sent,
     * which each surface derives differently: [SwapMode.FLEX_INPUT] is the token amount-in times
     * that token's USD price, and [SwapMode.EXACT_OUTPUT] the destination amount times its USD
     * price - the best estimate of the amount-in available before a quote exists. A null
     * [fiatAmount] means the app cannot price the amount at all, which fails safe: the warning is
     * shown rather than skipped.
     *
     * The suppression flag is persisted here rather than in the sheet, and only once a confirmed
     * result has actually reached the awaiting caller: a sheet restored after process death has
     * nobody left to resolve, and must not silence a warning whose Continue leads nowhere.
     */
    suspend operator fun invoke(fiatAmount: BigDecimal?, mode: SwapMode): Boolean =
        isWarningSkipped(fiatAmount, mode) || showWarning(mode)

    /**
     * The Swap from ZEC gate on the quote sheet's Confirm: suspends until the user resolves the warning for the
     * selected [quote], with the same result as [invoke]. Only a NEAR quote of a swap from ZEC can raise it, on the
     * quote's own USD amount-in, which fails safe like [invoke] when the app cannot price it; every other quote
     * passes without a sheet. After a Continue it waits [REFUND_WARNING_DISMISS_DELAY_MS] for the sheet to animate
     * out before the caller navigates on.
     */
    suspend fun forSelectedQuote(quote: SwapQuote): Boolean {
        val mode = quote.mode
        val isWarned =
            mode == SwapMode.EXACT_INPUT &&
                quote.provider == SwapProvider.NEAR &&
                !isWarningSkipped(quote.amountInUsd, mode)
        if (!isWarned) return true
        val isConfirmed = showWarning(mode)
        if (isConfirmed) delay(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
        return isConfirmed
    }

    private suspend fun isWarningSkipped(fiatAmount: BigDecimal?, mode: SwapMode): Boolean {
        val isAboveThreshold = fiatAmount != null && fiatAmount >= SWAP_REFUND_WARNING_THRESHOLD_USD
        return isAboveThreshold || isSwapRefundWarningDismissed.get(mode)
    }

    /**
     * Shows the sheet and suspends until it resolves, or resolves `false` right away when another
     * sheet is still pending.
     *
     * The pipeline is subscribed before the screen is forwarded, so a result emitted as soon as the
     * screen appears can never be dropped (a bare SharedFlow emit with no collector is lost and
     * would hang the caller).
     */
    private suspend fun showWarning(mode: SwapMode): Boolean {
        if (isPending) return false

        isPending = true
        val result =
            try {
                val args = SwapRefundWarningArgs(mode = mode)
                pipeline
                    .onSubscription { navigationRouter.forward(args) }
                    .first { it.args.requestId == args.requestId }
            } finally {
                isPending = false
            }
        return when (result) {
            is SwapRefundWarningPipelineResult.Cancelled -> {
                false
            }

            is SwapRefundWarningPipelineResult.Confirmed -> {
                if (result.dontShowAgain) {
                    isSwapRefundWarningDismissed.store(mode, true)
                }
                true
            }
        }
    }

    /**
     * Hands the awaiting caller the user's Continue, together with the state of the
     * "Don't show this message again" checkbox for it to persist. The result is emitted before
     * anything else happens, so a Cancel racing this call cannot win the pipeline after the flag
     * has been written.
     */
    suspend fun onContinue(args: SwapRefundWarningArgs, dontShowAgain: Boolean) {
        pipeline.emit(SwapRefundWarningPipelineResult.Confirmed(args = args, dontShowAgain = dontShowAgain))
        navigationRouter.back()
    }

    suspend fun onCancel(args: SwapRefundWarningArgs) {
        pipeline.emit(SwapRefundWarningPipelineResult.Cancelled(args))
        navigationRouter.back()
    }
}

private sealed interface SwapRefundWarningPipelineResult {
    val args: SwapRefundWarningArgs

    data class Cancelled(
        override val args: SwapRefundWarningArgs
    ) : SwapRefundWarningPipelineResult

    data class Confirmed(
        override val args: SwapRefundWarningArgs,
        val dontShowAgain: Boolean
    ) : SwapRefundWarningPipelineResult
}

/** NEAR only refunds user error - a wrong address or a wrong network - above this USD value. */
val SWAP_REFUND_WARNING_THRESHOLD_USD = BigDecimal("300")

/** How long the warning sheet takes to animate out after a Continue, before the quote sheet navigates on. */
internal const val REFUND_WARNING_DISMISS_DELAY_MS = 350L
