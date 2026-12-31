package co.electriccoin.zcash.ui.screen.send.model

import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusal
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.errorMessage
import co.electriccoin.zcash.ui.common.model.isBelowTPQMinimum
import co.electriccoin.zcash.ui.common.model.tpqRecipientRefusal
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

/**
 * The error shown under the address field for this recipient when sending from [account], or null when
 * the address is empty or can be sent to.
 *
 * An invalid address is always an error. A TEX address is an error only for a Ledger or Keystone
 * account, which cannot sign the ephemeral transparent hop a TEX payment needs; other accounts can
 * send to it. A PQ-only address is an error for a Ledger or Keystone account
 * (see [tpqRefusal]).
 */
internal fun RecipientAddressState.error(
    account: WalletAccount
): StringResource? =
    when {
        address.isEmpty() -> {
            null
        }

        type is AddressType.Invalid -> {
            stringRes(R.string.send_error_invalidAddress)
        }

        type == AddressType.Tex && account is LedgerAccount -> {
            stringRes(R.string.send_error_ledgerTexAddress)
        }

        type == AddressType.Tex && account is KeystoneAccount -> {
            stringRes(R.string.send_error_keystoneTexAddress)
        }

        else -> {
            tpqRefusal(account)?.errorMessage()
        }
    }

/**
 * Why this recipient cannot be paid from [account], when it is a PQ-only address that cannot be
 * ([tpqRecipientRefusal]); null for any other recipient. Review stays off while it is non-null.
 */
internal fun RecipientAddressState.tpqRefusal(
    account: WalletAccount
): TPQRecipientRefusal? = if (isTPQ) tpqRecipientRefusal(account) else null

/**
 * Whether the post-quantum rules let this recipient be sent [amount] from [account]: a PQ-only recipient must not be
 * refused ([tpqRefusal]) and must be sent at least [co.electriccoin.zcash.ui.common.model.TPQ_MIN_ZATOSHI].
 * Always true for any other recipient.
 */
internal fun RecipientAddressState.allowsTPQSend(
    account: WalletAccount,
    amount: Zatoshi
): Boolean = tpqRefusal(account) == null && !isBelowTPQMinimum(isTPQ, amount)
