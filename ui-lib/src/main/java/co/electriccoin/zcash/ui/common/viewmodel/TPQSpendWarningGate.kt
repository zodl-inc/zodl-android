package co.electriccoin.zcash.ui.common.viewmodel

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.repository.TPQSpendWarningRepository
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.screen.reviewtransaction.TPQSpendFlow
import co.electriccoin.zcash.ui.screen.reviewtransaction.TPQSpendUse
import co.electriccoin.zcash.ui.screen.reviewtransaction.tpqSpendUseAtInput
import co.electriccoin.zcash.ui.screen.reviewtransaction.tpqSpendingWarningSheetState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Duration.Companion.milliseconds

/**
 * How long the PQ spending warning gets to animate out after Continue Anyway before the tap goes on (a quote request,
 * a review or the quote's submission) and can navigate. Shared by this gate and the quote's own warning.
 */
internal const val TPQ_WARNING_SHEET_HIDE_DELAY_MS = 350L

/**
 * The PQ spending warning (MOB-2986) on the Pay and Swap input screens. [confirm] shows it over the screen when the
 * user taps Review (Pay) or Get a Quote (Swap) and the spend would use PQ transparent funds (see [tpqSpendUseAtInput]),
 * and suspends until the user answers. Each tap records in [warnings] whether the user continued past the warning,
 * so the quote's Confirm, which checks the real proposal for PQ funds the amount alone cannot reveal (fees,
 * slippage, provider costs, unusable prices), never asks a second time: the warning appears once per transaction.
 * The review screen never shows it for a Pay or Swap. A swap into ZEC spends no ZEC from the wallet and never asks.
 *
 * [flow] picks the noun of the copy: [TPQSpendFlow.PAYMENT] or [TPQSpendFlow.SWAP].
 */
internal class TPQSpendWarningGate(
    private val flow: TPQSpendFlow,
    private val warnings: TPQSpendWarningRepository,
) {
    private val sheetFlow = MutableStateFlow<ZashiConfirmationState?>(null)

    private var pendingAnswer: CompletableDeferred<Boolean>? = null

    /** Whether a Continue Anyway answer still waits out [TPQ_WARNING_SHEET_HIDE_DELAY_MS] before its tap goes on. */
    private var isProceeding = false

    /** The warning sheet while it is shown, null otherwise. */
    val sheet: StateFlow<ZashiConfirmationState?> = sheetFlow.asStateFlow()

    /**
     * Whether the Review or Get a Quote tap may go on: true right away when [account] spending [amount] uses no PQ
     * transparent funds, otherwise once the user taps Continue Anyway on the warning. Cancel and back answer false
     * and leave the input screen with its values as it is. A new call answers a still pending one with false, and a
     * call made while a Continue Anyway answer still waits for the sheet to hide answers false right away, so a second
     * tap in that window cannot start a second flow.
     */
    suspend fun confirm(
        account: WalletAccount?,
        amount: Zatoshi?
    ): Boolean {
        if (isProceeding) return false
        warnings.setWarned(false)
        val use = tpqSpendUseAtInput(account, amount)
        return use == null || ask(use)
    }

    /** Shows the warning for [use] and answers once the user has, after the sheet had time to hide on Continue. */
    private suspend fun ask(use: TPQSpendUse): Boolean {
        val previous = pendingAnswer
        val answer = CompletableDeferred<Boolean>()
        pendingAnswer = answer
        previous?.complete(false)
        sheetFlow.update {
            tpqSpendingWarningSheetState(
                flow = flow,
                use = use,
                onContinue = { answer.complete(true) },
                onCancel = { answer.complete(false) },
            )
        }
        val isConfirmed =
            try {
                answer.await()
            } finally {
                if (pendingAnswer === answer) {
                    pendingAnswer = null
                    sheetFlow.update { null }
                }
            }
        if (isConfirmed) {
            warnings.setWarned(true)
            isProceeding = true
            try {
                delay(TPQ_WARNING_SHEET_HIDE_DELAY_MS.milliseconds)
            } finally {
                isProceeding = false
            }
        }
        return isConfirmed
    }
}
