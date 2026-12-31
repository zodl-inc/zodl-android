package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.model.Zatoshi
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ledger Zcash app 3.11.1 and later treats a zero-value shielded output as a dummy and never shows
 * it, so only a Ledger account is refused a 0 ZEC send; every other account keeps sending a memo-only
 * transaction, and no account is refused a send that carries value.
 */
class LedgerZeroValueSendTest {
    private val ledger = mockk<LedgerAccount>()
    private val software = mockk<ZodlAccount>()
    private val keystone = mockk<KeystoneAccount>()

    @Test
    fun aLedgerAccountCannotSendZero() {
        assertTrue(ledger.isZeroValueSendBlocked(Zatoshi(0L)))
    }

    @Test
    fun aLedgerAccountCanSendTheSmallestAmount() {
        assertFalse(ledger.isZeroValueSendBlocked(Zatoshi(1L)))
    }

    @Test
    fun aLedgerAccountCanSendAnyLargerAmount() {
        assertFalse(ledger.isZeroValueSendBlocked(Zatoshi(MANY_ZATOSHI)))
    }

    @Test
    fun otherAccountsCanSendZero() {
        assertFalse(software.isZeroValueSendBlocked(Zatoshi(0L)))
        assertFalse(keystone.isZeroValueSendBlocked(Zatoshi(0L)))
    }

    private companion object {
        const val MANY_ZATOSHI = 123_456_789L
    }
}
