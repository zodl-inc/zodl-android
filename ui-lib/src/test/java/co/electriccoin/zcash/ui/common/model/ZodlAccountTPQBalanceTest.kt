package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * PQ transparent funds count in the total and, their spendable part while payments may spend them, in the spendable
 * balance, each once; they never count as transparent funds to shield. While the PQ balance is unknown, the totals are
 * unknown too.
 */
class ZodlAccountTPQBalanceTest {
    private fun account(
        tpq: TPQBalance,
        isTPQSpendingEnabled: Boolean = false,
        shielded: Long = SHIELDED,
        shieldedPending: Long = 0L,
        transparent: Long = 0L,
    ) = zodlAccount(
        shielded = shielded,
        shieldedPending = shieldedPending,
        transparent = transparent,
        tpq = tpq,
        isTPQSpendingEnabled = isTPQSpendingEnabled,
    )

    @Test
    fun theTotalIncludesTheQuantumSafeFundsWithTheirPendingPartOnce() {
        val account = account(TPQBalance(spendable = Zatoshi(TPQ), pending = Zatoshi(TPQ_PENDING)))

        assertEquals(Zatoshi(SHIELDED + TPQ + TPQ_PENDING), account.totalBalance)
    }

    @Test
    fun theTotalCountsLegacyTransparentAndTPQFundsOnceEach() {
        val account = account(TPQBalance(Zatoshi(TPQ), Zatoshi(0L)), transparent = LEGACY_TRANSPARENT)

        assertEquals(Zatoshi(SHIELDED + LEGACY_TRANSPARENT + TPQ), account.totalBalance)
        assertEquals(Zatoshi(LEGACY_TRANSPARENT), account.totalTransparentBalance)
    }

    @Test
    fun theSpendableValueLeavesTPQFundsOutWhileCoreCannotSpendThem() {
        val account = account(TPQBalance(spendable = Zatoshi(TPQ), pending = Zatoshi(0L)))

        assertEquals(Zatoshi(SHIELDED), account.spendableShieldedBalance)
    }

    @Test
    fun theSpendableValueIncludesTheSpendableTPQFundsExactlyOnce() {
        val account =
            account(
                TPQBalance(spendable = Zatoshi(TPQ), pending = Zatoshi(TPQ_PENDING)),
                isTPQSpendingEnabled = true
            )

        assertEquals(Zatoshi(SHIELDED + TPQ), account.spendableShieldedBalance)
        assertEquals(Zatoshi(SHIELDED + TPQ), account.loadedBalances?.spendableShieldedBalance)
        assertEquals(Zatoshi(SHIELDED), account.loadedBalances?.spendableShieldedOnlyBalance)
    }

    @Test
    fun canSpendAcceptsAnAmountAboveTheShieldedFundsThatTPQFundsCover() {
        val account = account(TPQBalance(Zatoshi(TPQ), Zatoshi(0L)), isTPQSpendingEnabled = true)

        assertEquals(true, account.canSpend(Zatoshi(SHIELDED + TPQ)))
        assertEquals(true, account.canSpend(Zatoshi(SHIELDED + 1L)))
        assertEquals(false, account.canSpend(Zatoshi(SHIELDED + TPQ + 1L)))
    }

    @Test
    fun aWalletWithShieldedAndTPQFundsAndNothingPendingCountsAsFullyShielded() {
        val account = account(TPQBalance(spendable = Zatoshi(TPQ), pending = Zatoshi(0L)))

        assertEquals(true, account.isAllShielded)
        assertEquals(true, account.loadedBalances?.isAllShielded)
    }

    @Test
    fun aFullyShieldedWalletWithSpendableTPQFundsCountsAsFullyShielded() {
        val account =
            account(
                TPQBalance(spendable = Zatoshi(TPQ), pending = Zatoshi(TPQ_PENDING)),
                isTPQSpendingEnabled = true
            )

        assertTrue(account.isAllShielded == true)
        assertEquals(Zatoshi(SHIELDED), account.spendableShieldedOnlyBalance)
        assertEquals(Zatoshi(SHIELDED), account.loadedBalances?.spendableShieldedOnlyBalance)
        assertEquals(Zatoshi(SHIELDED + TPQ), account.loadedBalances?.spendableShieldedBalance)
    }

    @Test
    fun pendingShieldedFundsNextToTPQFundsAreNotFullyShielded() {
        val account = account(TPQBalance(Zatoshi(TPQ), Zatoshi(0L)), shieldedPending = TPQ_PENDING)

        assertEquals(false, account.isAllShielded)
    }

    @Test
    fun pendingChangeWithSpendableTPQFundsIsNotFullyShielded() {
        val account =
            account(
                TPQBalance(spendable = Zatoshi(TPQ), pending = Zatoshi(0L)),
                isTPQSpendingEnabled = true,
                shielded = SHIELDED - PENDING_CHANGE,
                shieldedPending = PENDING_CHANGE
            )

        assertFalse(account.isAllShielded == true)
        assertEquals(Zatoshi(SHIELDED - PENDING_CHANGE), account.spendableShieldedOnlyBalance)
        assertEquals(Zatoshi(SHIELDED - PENDING_CHANGE + TPQ), account.spendableShieldedBalance)
    }

    @Test
    fun aFullyShieldedWalletWithoutTPQFundsCountsAsFullyShieldedWithSpendingEnabled() {
        val account = account(TPQBalance.ZERO, isTPQSpendingEnabled = true)

        assertTrue(account.isAllShielded == true)
        assertEquals(Zatoshi(SHIELDED), account.spendableShieldedBalance)
    }

    @Test
    fun tpqFundsAloneNeverMakeShieldingAvailable() {
        val account = account(TPQBalance(spendable = Zatoshi(TPQ * 10), pending = Zatoshi(TPQ)))

        assertFalse(account.isShieldingAvailable == true)
    }

    @Test
    fun legacyTransparentFundsStillMakeShieldingAvailableNextToTPQFunds() {
        val account = account(TPQBalance(Zatoshi(TPQ), Zatoshi(0L)), transparent = LEGACY_TRANSPARENT)

        assertTrue(account.isShieldingAvailable == true)
    }

    @Test
    fun theTotalsWaitForTheTPQBalanceInsteadOfCountingItAsZero() {
        val loaded = zodlAccount(shielded = 10L, transparent = 5L, isTPQSpendingEnabled = true)
        val loading = loaded.copy(tpqBalance = null)

        assertNotNull(loaded.totalBalance)
        assertNull(loading.tpqTotal)
        assertNull(loading.totalBalance)
        assertNull(loading.isAllShielded)
        assertNull(loading.spendableShieldedBalance)
    }
}

private const val SHIELDED = 500_000L

private const val TPQ = 200_000L

private const val TPQ_PENDING = 30_000L

private const val PENDING_CHANGE = 200_000L

private const val LEGACY_TRANSPARENT = 300_000L
