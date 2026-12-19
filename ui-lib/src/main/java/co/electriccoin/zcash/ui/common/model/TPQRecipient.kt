package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

/**
 * The smallest amount a payment to a PQ-only recipient (one paid through a post-quantum ZIP 333 output, see
 * [cash.z.ecc.android.sdk.Synchronizer.isTPQAddress]) can carry: the post-quantum dust threshold of ZIP 273.
 * The SDK refuses a smaller one with `ProposalInvalidAmountException`.
 */
const val TPQ_MIN_ZATOSHI = 57L

/**
 * The error telling the user to send a PQ-only recipient at least [TPQ_MIN_ZATOSHI].
 */
fun tpqMinimumAmountMessage(): StringResource =
    stringRes(R.string.send_error_pqMinimumAmount, stringRes(Zatoshi(TPQ_MIN_ZATOSHI)))

/**
 * Whether [amount] is too small to be paid to a PQ-only recipient. Always false for any other recipient.
 */
fun isBelowTPQMinimum(isTPQ: Boolean, amount: Zatoshi): Boolean =
    isTPQ && amount.value < TPQ_MIN_ZATOSHI

/**
 * Why a PQ-only recipient cannot be paid from an account.
 */
enum class TPQRecipientRefusal {
    /** A Ledger account cannot pay a post-quantum output yet (zcash/librustzcash#3540). */
    LEDGER,

    /** A Keystone account cannot pay a post-quantum output yet (zcash/librustzcash#3540). */
    KEYSTONE
}

/**
 * Why [account] cannot pay a PQ-only recipient, or null when it can. Only the account kind matters, on every network.
 */
fun tpqRecipientRefusal(account: WalletAccount): TPQRecipientRefusal? =
    when {
        account is LedgerAccount -> TPQRecipientRefusal.LEDGER
        account is KeystoneAccount -> TPQRecipientRefusal.KEYSTONE
        else -> null
    }

/**
 * The error shown for this refusal.
 */
fun TPQRecipientRefusal.errorMessage(): StringResource =
    when (this) {
        TPQRecipientRefusal.LEDGER -> stringRes(R.string.send_error_ledgerPqAddress)
        TPQRecipientRefusal.KEYSTONE -> stringRes(R.string.send_error_keystonePqAddress)
    }

/**
 * A proposal paying a PQ-only recipient was refused before the SDK was asked, for [refusal].
 */
class TPQRecipientRefusedException(
    val refusal: TPQRecipientRefusal
) : IllegalArgumentException("A PQ-only recipient cannot be paid: $refusal")

/**
 * Whether a payment to this address goes to a transparent-like output, which carries no memo: a transparent address
 * or a PQ-only one.
 */
fun WalletAddress.isTransparentLike(): Boolean =
    this is WalletAddress.Transparent || this is WalletAddress.TPQ

/**
 * The typed [WalletAddress] of [address], whose type is [type], or null for an invalid one. A unified address that is
 * PQ-only ([Synchronizer.isTPQAddress]) becomes a [WalletAddress.TPQ], so it is refused and
 * reviewed as the transparent-like recipient it is.
 */
suspend fun Synchronizer.walletAddressOf(address: String, type: AddressType): WalletAddress? =
    when (type) {
        AddressType.Shielded -> WalletAddress.Sapling.new(address)
        AddressType.Tex -> WalletAddress.Tex.new(address)
        AddressType.Transparent -> WalletAddress.Transparent.new(address)
        AddressType.Unified -> unifiedOrTPQ(address)
        is AddressType.Invalid -> null
    }

/**
 * The typed [WalletAddress] of [address] after validating it, or null for an invalid one.
 */
suspend fun Synchronizer.walletAddressOf(address: String): WalletAddress? =
    walletAddressOf(address, validateAddress(address))

private suspend fun Synchronizer.unifiedOrTPQ(address: String): WalletAddress =
    if (isTPQAddress(address)) {
        WalletAddress.TPQ.new(address)
    } else {
        WalletAddress.Unified.new(address)
    }

/**
 * The error to show for a proposal refused because of its recipient, or null for any other failure. It looks at this
 * exception and its whole chain of causes: a [TPQRecipientRefusedException] gets the copy of its refusal, and the SDK's
 * [TransactionEncoderException.ProposalInvalidAmountException] gets the PQ minimum amount when [isTPQRecipient], else
 * the general invalid-amount copy (a zero payment to a transparent-only recipient). A chain that loops back on itself
 * ends the walk.
 */
fun Throwable.recipientRefusalMessage(isTPQRecipient: Boolean): StringResource? {
    val chain = causeChain().toList()
    val refusal = chain.firstNotNullOfOrNull { (it as? TPQRecipientRefusedException)?.refusal }
    return when {
        refusal != null -> refusal.errorMessage()
        chain.none { it is TransactionEncoderException.ProposalInvalidAmountException } -> null
        isTPQRecipient -> tpqMinimumAmountMessage()
        else -> stringRes(R.string.send_error_invalidAmount)
    }
}
