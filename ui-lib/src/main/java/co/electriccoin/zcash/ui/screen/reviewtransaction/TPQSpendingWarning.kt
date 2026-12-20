package co.electriccoin.zcash.ui.screen.reviewtransaction

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes

/** The flow a spending warning belongs to; it only changes the noun in the copy. */
enum class TPQSpendFlow {
    SEND,
    PAYMENT,
    SWAP
}

/**
 * How a proposal uses PQ transparent funds: [usesShieldedFunds] is true when shielded funds are spent too ("part of
 * this send"), false when the PQ transparent funds alone pay for it.
 */
internal data class TPQSpendUse(
    val usesShieldedFunds: Boolean
)

/**
 * `null` while the proposal does not draw PQ transparent funds, see [drawsTPQFunds]; otherwise whether
 * shielded funds are spent too.
 */
internal fun Proposal.tpqSpendUse(): TPQSpendUse? =
    if (drawsTPQFunds()) {
        TPQSpendUse(
            usesShieldedFunds =
                listOf(TransactionPool.SAPLING, TransactionPool.ORCHARD, TransactionPool.IRONWOOD)
                    .any { amountDrawnFrom(it).value > 0L }
        )
    } else {
        null
    }

/**
 * There is no PQ pool in core: PQ coins are transparent-pool coins held at PQ P2SH receivers. A payment proposal of an
 * account derived from the seed spends shielded funds first and then those PQ coins, and takes no legacy transparent
 * coin (those can only be shielded), see `quantum_safe::pq_spend::spend_policy` in the SDK. So the transparent draw of
 * a payment proposal is the PQ draw; [TransactionPool.TPQ] is only this app's label for it. Only for
 * payment proposals: a PQ move draws legacy transparent coins.
 */
private fun Proposal.drawsTPQFunds() = amountDrawnFrom(TransactionPool.TRANSPARENT).value > 0L

/**
 * How a Pay or Swap from ZEC of [amount] would use PQ transparent funds of [account], decided on the input screen when
 * the user taps Review or Get a Quote, before any quote or proposal exists (MOB-2986, as iOS decides it). It follows
 * core's selection policy, shielded funds first and PQ transparent funds only for the rest: they are used when
 * [amount] is more than the shielded spendable balance and the account holds spendable PQ transparent funds. [amount]
 * is the ZEC the user spends before fees; for Pay it is the ZEC equivalent of the requested amount at current prices.
 * `null` while the account cannot spend PQ funds ([ZodlAccount.isTPQSpendingEnabled]); only a [ZodlAccount] ever can.
 */
internal fun tpqSpendUseAtInput(
    account: WalletAccount?,
    amount: Zatoshi?,
): TPQSpendUse? = (account as? ZodlAccount)?.tpqSpendUseOf(amount)

private fun ZodlAccount.tpqSpendUseOf(amount: Zatoshi?): TPQSpendUse? {
    val spendable = spendableShieldedBalance
    val tpqSpendable = spendableTPQFunds()
    if (amount == null || spendable == null || tpqSpendable == null) return null
    val shielded = spendable - tpqSpendable
    return if (amount.value > shielded.value) TPQSpendUse(usesShieldedFunds = shielded.value > 0L) else null
}

/** The spendable PQ transparent funds, or null while there are none, they are not loaded or PQ spending is off. */
private fun ZodlAccount.spendableTPQFunds() =
    tpqBalance?.spendable?.takeIf { isTPQSpendingEnabled && it.value > 0L }

/**
 * The bottom sheet shown before a Send, Pay or Swap that uses PQ transparent funds (MOB-2986): on the Send
 * confirmation screen, over the Pay and Swap input screens when the user taps Review or Get a Quote, and over the quote
 * at Confirm when only the proposal reveals the PQ funds and the input screen did not ask. It reuses the
 * Orchard privacy warning sheet: same layout, "Continue Anyway" in the destructive style over the dark "Cancel". Cancel
 * and back only dismiss it, the user stays where they are.
 */
internal fun tpqSpendingWarningSheetState(
    flow: TPQSpendFlow,
    use: TPQSpendUse?,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
): ZashiConfirmationState? =
    use?.let {
        ZashiConfirmationState(
            icon = R.drawable.ic_reset_zashi_warning,
            title = stringRes(titleOf(flow)),
            message = stringRes(messageOf(flow, it.usesShieldedFunds)),
            primaryAction =
                ButtonState(
                    text = stringRes(R.string.pqSpend_warning_continue),
                    style = ButtonStyle.DESTRUCTIVE1,
                    onClick = onContinue,
                ),
            secondaryAction =
                ButtonState(
                    text = stringRes(R.string.pqSpend_warning_cancel),
                    style = ButtonStyle.PRIMARY,
                    onClick = onCancel,
                ),
            back = BackNavigation.PredictiveBack(onCancel),
        )
    }

private fun titleOf(flow: TPQSpendFlow) =
    when (flow) {
        TPQSpendFlow.SEND -> R.string.pqSpend_warning_title_send
        TPQSpendFlow.PAYMENT -> R.string.pqSpend_warning_title_payment
        TPQSpendFlow.SWAP -> R.string.pqSpend_warning_title_swap
    }

private fun messageOf(
    flow: TPQSpendFlow,
    usesShieldedFunds: Boolean
) = when (flow) {
    TPQSpendFlow.SEND -> {
        if (usesShieldedFunds) R.string.pqSpend_warning_message_send_part else R.string.pqSpend_warning_message_send
    }

    TPQSpendFlow.PAYMENT -> {
        if (usesShieldedFunds) {
            R.string.pqSpend_warning_message_payment_part
        } else {
            R.string.pqSpend_warning_message_payment
        }
    }

    TPQSpendFlow.SWAP -> {
        if (usesShieldedFunds) R.string.pqSpend_warning_message_swap_part else R.string.pqSpend_warning_message_swap
    }
}
