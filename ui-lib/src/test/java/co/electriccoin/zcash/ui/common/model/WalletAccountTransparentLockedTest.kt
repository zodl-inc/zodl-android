package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.Zatoshi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Transparent outputs found after a sync over Tor stay locked for a while: they are part of every total, cannot be
 * shielded yet, and are not dust.
 */
class WalletAccountTransparentLockedTest {
    private fun account(
        locked: Long?,
        transparent: Long = TRANSPARENT,
        shielded: Long = SHIELDED
    ) = zodlAccount(shielded = shielded, transparent = transparent, transparentLocked = locked)

    @Test
    fun theShieldableBalanceIsWhatIsNotLocked() {
        assertEquals(Zatoshi(TRANSPARENT), account(locked = null).shieldableTransparentBalance)
        assertEquals(Zatoshi(TRANSPARENT), account(locked = 0L).shieldableTransparentBalance)
        assertEquals(Zatoshi(TRANSPARENT - THRESHOLD), account(locked = THRESHOLD).shieldableTransparentBalance)
        assertEquals(Zatoshi(0L), account(locked = TRANSPARENT).shieldableTransparentBalance)
        assertEquals(Zatoshi(0L), account(locked = TRANSPARENT + 1).shieldableTransparentBalance, "never negative")
        assertEquals(
            Zatoshi(TRANSPARENT - THRESHOLD),
            account(locked = THRESHOLD).loadedBalances?.shieldableTransparentBalance
        )
    }

    @Test
    fun allLockedLeavesNothingToShield() {
        assertEquals(false, account(locked = TRANSPARENT).isShieldingAvailable)
    }

    @Test
    fun aPartLockedLeavesTheRestToShieldWhenItIsAboveTheThreshold() {
        assertEquals(true, account(locked = TRANSPARENT - THRESHOLD - 1).isShieldingAvailable)
        assertEquals(false, account(locked = TRANSPARENT - THRESHOLD).isShieldingAvailable)
    }

    @Test
    fun nothingLockedOrAnUnknownLockedValueLeavesEverythingToShield() {
        assertEquals(true, account(locked = 0L).isShieldingAvailable)
        assertEquals(true, account(locked = null).isShieldingAvailable)
        assertEquals(false, account(locked = null, transparent = THRESHOLD).isShieldingAvailable)
    }

    @Test
    fun shieldingIsUnknownWhileTheTransparentBalanceIs() {
        val account = account(locked = TRANSPARENT).copy(transparentBalance = null)

        assertNull(account.shieldableTransparentBalance)
        assertNull(account.isShieldingAvailable)
        assertNull(account.isTransparentAboveDust)
    }

    @Test
    fun aLargeLockedOutputIsNotDustLeftInAShieldedWallet() {
        val account = account(locked = TRANSPARENT)

        assertEquals(false, account.isAllShielded)
        assertEquals(false, account.loadedBalances?.isAllShielded)
        assertEquals(true, account(locked = THRESHOLD, transparent = THRESHOLD).isAllShielded, "locked dust is dust")
    }

    @Test
    fun theTotalsCountTheLockedValue() {
        val account = account(locked = TRANSPARENT)

        assertEquals(Zatoshi(SHIELDED + TRANSPARENT), account.totalBalance)
        assertEquals(Zatoshi(TRANSPARENT), account.totalTransparentBalance)
    }

    @Test
    fun lockedTransparentFundsAloneAreConfirming() {
        assertEquals(
            Spendability.Nothing(Spendability.Nothing.Reason.FundsConfirming),
            account(locked = TRANSPARENT, shielded = 0L).spendability
        )
    }

    @Test
    fun transparentFundsThatCanBeShieldedWinOverLockedOnes() {
        assertEquals(
            Spendability.Nothing(Spendability.Nothing.Reason.TransparentOnly),
            account(locked = THRESHOLD, shielded = 0L).spendability
        )
    }

    @Test
    fun lockedDustIsNothingToWaitFor() {
        assertEquals(
            Spendability.Nothing(Spendability.Nothing.Reason.Empty),
            account(locked = THRESHOLD, transparent = THRESHOLD, shielded = 0L).spendability
        )
    }

    private companion object {
        const val SHIELDED = 500_000L
        const val TRANSPARENT = 300_000L
        const val THRESHOLD = 100_000L
    }
}
