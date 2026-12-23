package co.electriccoin.zcash.ui.screen.migration.review

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi

/**
 * The figures of a validated Sapling → Ironwood send-max proposal.
 *
 * @property amount what arrives in Ironwood, the proposal's payment.
 * @property fee the proposal's fee.
 * @property drawn the Sapling value the proposal spends, [amount] plus [fee].
 * @property remaining the account's Sapling value the proposal does not spend: pending and locked funds included.
 */
internal data class SaplingMigrationAmounts(
    val amount: Zatoshi,
    val fee: Zatoshi,
    val drawn: Zatoshi,
    val remaining: Zatoshi,
)

/**
 * Checks that [proposal] is one transaction moving only spendable Sapling funds, all of it except the fee as the
 * payment, with no change, and returns its figures against [saplingBalance], the account's current Sapling balance.
 *
 * @throws IllegalStateException when the proposal is not such a transaction.
 */
internal fun validateSaplingMigrationProposal(
    proposal: Proposal,
    saplingBalance: WalletBalance,
): SaplingMigrationAmounts {
    check(proposal.transactionCount() == 1) { "The Sapling migration must be a single transaction" }
    val otherPools = TransactionPool.entries.filter { it != TransactionPool.SAPLING }
    check(otherPools.all { proposal.amountDrawnFrom(it).value == 0L }) {
        "The Sapling migration must draw from Sapling only"
    }
    val drawn = proposal.amountDrawnFrom(TransactionPool.SAPLING).value
    val amount = proposal.totalPaymentAmount().value
    val fee = proposal.totalFeeRequired().value
    check(amount > 0L) { "The Sapling migration moves nothing" }
    check(proposal.changeAmount().value == 0L) { "The Sapling migration must move the whole drawn value" }
    check(drawn == amount + fee) { "The Sapling migration draw does not match its payment and fee" }
    check(drawn <= saplingBalance.available.value) {
        "The Sapling migration spends more than the spendable Sapling balance"
    }
    val owned = saplingBalance.total.value + saplingBalance.locked.value
    return SaplingMigrationAmounts(
        amount = Zatoshi(amount),
        fee = Zatoshi(fee),
        drawn = Zatoshi(drawn),
        remaining = Zatoshi((owned - drawn).coerceAtLeast(0L)),
    )
}
