package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi

/**
 * A selected [ZodlAccount] with [shielded] spendable and [shieldedPending] pending in Orchard, empty Sapling and
 * Ironwood, [transparent] legacy transparent funds and [pq] at its PQ transparent address. [isTPQSpendingEnabled] is
 * [ZodlAccount.isTPQSpendingEnabled]: only with it do the spendable figures count [pq]. [transparentLocked] is the
 * locked part of [transparent], null while not known.
 */
internal fun zodlAccount(
    shielded: Long = 0L,
    shieldedPending: Long = 0L,
    transparent: Long = 0L,
    tpq: TPQBalance = TPQBalance.ZERO,
    isTPQSpendingEnabled: Boolean = false,
    transparentLocked: Long? = null,
) = ZodlAccount(
    sdkAccount = Account.new(AccountUuid.new(ByteArray(ACCOUNT_UUID_SIZE))),
    unifiedAddress = "u",
    transparentAddress = "t",
    saplingAddress = "s",
    orchardBalance = WalletBalance(Zatoshi(shielded), Zatoshi(0L), Zatoshi(shieldedPending)),
    saplingBalance = WalletBalance(Zatoshi(0L), Zatoshi(0L), Zatoshi(0L)),
    ironwoodBalance = WalletBalance(Zatoshi(0L), Zatoshi(0L), Zatoshi(0L)),
    transparentBalance = Zatoshi(transparent),
    transparentLockedBalance = transparentLocked?.let { Zatoshi(it) },
    isSelected = true,
    tpqBalance = tpq,
    isTPQSpendingEnabled = isTPQSpendingEnabled,
)

private const val ACCOUNT_UUID_SIZE = 16
