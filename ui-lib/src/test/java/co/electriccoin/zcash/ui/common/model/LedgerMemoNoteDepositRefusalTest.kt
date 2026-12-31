package co.electriccoin.zcash.ui.common.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A Ledger account's refusal of a memo note deposit is recognised however many layers wrapped it on the way to the
 * swap's fallback and the error sheet, and nothing else is taken for it.
 */
class LedgerMemoNoteDepositRefusalTest {
    @Test
    fun theRefusalItselfIsRecognised() {
        assertTrue(LedgerMemoNoteDepositException().isLedgerMemoNoteDepositRefusal())
    }

    @Test
    fun theRefusalAsTheCauseIsRecognised() {
        assertTrue(IllegalStateException("proposal", LedgerMemoNoteDepositException()).isLedgerMemoNoteDepositRefusal())
    }

    @Test
    fun theRefusalSeveralCausesDeepIsRecognised() {
        val wrapped =
            RuntimeException(
                "outer",
                IllegalStateException("middle", IllegalArgumentException("inner", LedgerMemoNoteDepositException()))
            )

        assertTrue(wrapped.isLedgerMemoNoteDepositRefusal())
    }

    @Test
    fun otherFailuresAreNotTheRefusal() {
        assertFalse(IllegalStateException("no quote").isLedgerMemoNoteDepositRefusal())
        assertFalse(RuntimeException("outer", LedgerZeroValueSendException()).isLedgerMemoNoteDepositRefusal())
    }

    @Test
    fun aChainThatLoopsBackEndsTheWalk() {
        val first = IllegalStateException("first")
        val second = IllegalStateException("second", first)
        first.initCause(second)

        assertFalse(first.isLedgerMemoNoteDepositRefusal())
    }
}
