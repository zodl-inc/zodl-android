package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.ledger.LedgerSiblingAccount

/**
 * The highest ZIP 32 account the Ledger Zcash app derives, and the highest it accepts as the
 * destination of an output; pczt_ledger's `MAX_BIP44_ACCOUNT`.
 */
internal const val LEDGER_MAX_ACCOUNT_INDEX = 100L

/**
 * The other accounts of the device [signing] is paired with, in the shape the signing session takes,
 * so that an output paying one of them is shown on the device as that account rather than as an
 * address.
 *
 * A sibling is a bound [LedgerAccount] from [wallet] that shares [signing]'s device and whose ZIP 32
 * index the device accepts as an output's destination. [signing] itself is never one, and neither is
 * an account of another device or one without a stored binding.
 */
internal fun siblingAccountsOf(
    signing: LedgerAccount,
    wallet: List<WalletAccount>,
): List<LedgerSiblingAccount> {
    val deviceIdentity = signing.deviceIdentity ?: return emptyList()
    return wallet
        .asSequence()
        .filterIsInstance<LedgerAccount>()
        .filter { it.sdkAccount.accountUuid != signing.sdkAccount.accountUuid }
        .filter { it.deviceIdentity == deviceIdentity }
        .mapNotNull { sibling ->
            sibling.zip32AccountIndex
                ?.takeIf { it.index <= LEDGER_MAX_ACCOUNT_INDEX }
                ?.let { LedgerSiblingAccount(sibling.sdkAccount.accountUuid, it) }
        }.toList()
}
