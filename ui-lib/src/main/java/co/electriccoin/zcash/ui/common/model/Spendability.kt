package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.Zatoshi

/**
 * What an account can spend right now: its spendable shielded funds plus, while payments may spend them
 * ([ZodlAccount.isTPQSpendingEnabled]), its spendable PQ transparent funds ([WalletAccount.spendableShieldedBalance]).
 *
 * The transparent-only reason uses [WalletAccount.isShieldingAvailable], the same threshold that offers shielding
 * elsewhere in the app; transparent funds that are locked for now count as confirming. The reasons do not change what
 * Max or the primary button do (they are all "not now"); they only say why.
 */
sealed interface Spendability {
    /**
     * Whether Review / Get a quote may be used: the spendable balance ([WalletAccount.spendableShieldedBalance]) is
     * known and above zero. Balance driven only: syncing ([Determining]), confirming, transparent-only and empty
     * wallets are all false, and nothing about a recipient or an amount is considered here.
     */
    val allowsPrimaryAction: Boolean
        get() = this is Some

    /**
     * The amount that can be spent now ([WalletAccount.spendableShieldedBalance]): the amount for [Some], zero for
     * [Nothing], and null while the balances are not known ([Determining]), when a caller must wait. Use
     * `spendability?.shieldedSpendableOrNull()` for an account whose spendability may not exist yet.
     */
    fun shieldedSpendableOrNull(): Zatoshi? =
        when (this) {
            is Some -> amount
            is Nothing -> Zatoshi(0)
            Determining -> null
        }

    /** The balances have not been emitted yet; the only state in which a spinner is appropriate. */
    data object Determining : Spendability

    /** Nothing is spendable; [reason] says why. */
    data class Nothing(
        val reason: Reason
    ) : Spendability {
        /** Why nothing is spendable. At most one applies; [TransparentOnly] wins over [FundsConfirming]. */
        enum class Reason {
            /**
             * Transparent funds that can be shielded, above the shielding threshold: the pill shows 0 and its sheet
             * offers Shield.
             */
            TransparentOnly,

            /**
             * Shielded funds are pending, or transparent funds above the shielding threshold are locked
             * ([WalletAccount.transparentLockedBalance]); the user can only wait.
             */
            FundsConfirming,

            /** Nothing to wait for and nothing to shield. */
            Empty
        }
    }

    data class Some(
        val amount: Zatoshi
    ) : Spendability
}

val WalletAccount.spendability: Spendability
    get() {
        val spendable = spendableShieldedBalance ?: return Spendability.Determining
        // Both balances arrive together; until the pending one has, the account's balances are not loaded.
        pendingShieldedBalance ?: return Spendability.Determining
        if (spendable > Zatoshi(0)) return Spendability.Some(spendable)
        // The transparent balance arrives with the shielded ones; without it the reason is not known yet.
        val isShieldingAvailable = isShieldingAvailable ?: return Spendability.Determining
        val reason =
            when {
                isShieldingAvailable -> Spendability.Nothing.Reason.TransparentOnly
                isShieldedPending == true -> Spendability.Nothing.Reason.FundsConfirming
                isTransparentLockedForNow -> Spendability.Nothing.Reason.FundsConfirming
                else -> Spendability.Nothing.Reason.Empty
            }
        return Spendability.Nothing(reason)
    }

/**
 * Whether the account holds transparent funds above the shielding threshold that cannot be shielded only because they
 * are locked for now ([WalletAccount.transparentLockedBalance]), with no shielded funds pending. False while the
 * transparent balance is not known.
 */
val WalletAccount.isTransparentLockedForNow: Boolean
    get() = isShieldingAvailable == false && isTransparentAboveDust == true && isShieldedPending != true

/**
 * The spendable shielded funds a Max proposal can spend: [WalletAccount.spendableShieldedOnlyBalance], null while the
 * balances are not known ([Spendability.Determining]). Unlike [Spendability.shieldedSpendableOrNull] it never counts
 * the PQ transparent funds, which Send Max does not sweep, so it is the figure to compare with a Max baseline and
 * reserve.
 */
fun WalletAccount.shieldedOnlySpendableOrNull(): Zatoshi? =
    if (spendability == Spendability.Determining) null else spendableShieldedOnlyBalance
