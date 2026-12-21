package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.Zatoshi

/**
 * Whether a send of [amount] from this account is refused before any proposal exists.
 *
 * Ledger Zcash app 3.11.1 and later treats a zero-value shielded output as a dummy and never shows
 * it, so a 0 ZEC send, which only carries a memo, would be signed without the user reviewing the
 * memo on the device. A Ledger account therefore cannot make one; every other account can.
 */
fun WalletAccount.isZeroValueSendBlocked(amount: Zatoshi): Boolean = this is LedgerAccount && amount == Zatoshi(0L)

/**
 * A 0 ZEC send was requested from a Ledger account, which cannot sign one.
 */
class LedgerZeroValueSendException : IllegalArgumentException("A Ledger account cannot send 0 ZEC.")

/**
 * A swap deposit paid with a zero-valued memo note (the two-output deposit of every SwapKit ZEC-out quote: Maya, and
 * Flashnet once enabled) was requested from a Ledger account. The note's memo carries where the swap pays out, and a
 * Ledger never shows a zero-value output, so the user could not review that destination on the device; the deposit is
 * refused and the swap falls back to another provider's quote.
 */
class LedgerMemoNoteDepositException :
    IllegalArgumentException("A Ledger account cannot pay a swap deposit with a zero-valued memo note.")

/**
 * Whether this is a [LedgerMemoNoteDepositException], thrown itself or carried anywhere in its chain of causes, however
 * deeply the layers between the refusal and the caller wrapped it. A chain that loops back on itself ends the walk.
 */
fun Throwable.isLedgerMemoNoteDepositRefusal(): Boolean = causeChain().any { it is LedgerMemoNoteDepositException }
