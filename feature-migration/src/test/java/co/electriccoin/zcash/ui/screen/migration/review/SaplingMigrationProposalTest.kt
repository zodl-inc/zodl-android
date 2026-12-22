package co.electriccoin.zcash.ui.screen.migration.review

import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SaplingMigrationProposalTest {
    private val balance =
        WalletBalance(
            available = Zatoshi(1_000_000L),
            changePending = Zatoshi(20_000L),
            valuePending = Zatoshi(30_000L),
            locked = Zatoshi(50_000L),
        )

    @Test
    fun validSweepReportsPaymentFeeAndEverythingItLeavesInSapling() {
        val amounts = validateSaplingMigrationProposal(saplingProposal(), balance)

        assertEquals(Zatoshi(990_000L), amounts.amount)
        assertEquals(Zatoshi(10_000L), amounts.fee)
        assertEquals(Zatoshi(1_000_000L), amounts.drawn)
        // Pending (20k + 30k) and locked (50k) funds stay behind.
        assertEquals(Zatoshi(100_000L), amounts.remaining)
    }

    @Test
    fun proposalDrawingFromAnotherPoolIsRejected() {
        TransactionPool.entries.filter { it != TransactionPool.SAPLING && it != TransactionPool.TPQ }.forEach { pool ->
            assertFailsWith<IllegalStateException>(pool.name) {
                validateSaplingMigrationProposal(saplingProposal(otherPool = pool), balance)
            }
        }
    }

    @Test
    fun proposalOfSeveralTransactionsIsRejected() {
        assertFailsWith<IllegalStateException> {
            validateSaplingMigrationProposal(saplingProposal(transactionCount = 2), balance)
        }
    }

    @Test
    fun proposalWithChangeIsRejected() {
        assertFailsWith<IllegalStateException> {
            validateSaplingMigrationProposal(
                saplingProposal(payment = 980_000L, change = 10_000L),
                balance
            )
        }
    }

    @Test
    fun proposalSpendingMoreThanTheSpendableSaplingBalanceIsRejected() {
        assertFailsWith<IllegalStateException> {
            validateSaplingMigrationProposal(
                saplingProposal(drawn = 1_050_000L, payment = 1_040_000L),
                balance
            )
        }
    }

    @Test
    fun proposalMovingNothingIsRejected() {
        assertFailsWith<IllegalStateException> {
            validateSaplingMigrationProposal(saplingProposal(drawn = 10_000L, payment = 0L), balance)
        }
    }

    @Test
    fun saplingArgsRequireImmediate() {
        assertFailsWith<IllegalArgumentException> {
            MigrationReviewArgs(mode = MigrationMode.AUTOMATIC, saplingAccountKeyId = "key")
        }
        val args = MigrationReviewArgs(MigrationMode.IMMEDIATE, saplingAccountKeyId = "key")
        assertEquals("key", args.saplingAccountKeyId)
        assertNull(MigrationReviewArgs(MigrationMode.AUTOMATIC).saplingAccountKeyId)
    }
}

@Suppress("LongParameterList")
internal fun saplingProposal(
    drawn: Long = 1_000_000L,
    payment: Long = 990_000L,
    fee: Long = 10_000L,
    change: Long = 0L,
    transactionCount: Int = 1,
    otherPool: TransactionPool? = null,
): Proposal =
    mockk {
        every { transactionCount() } returns transactionCount
        every { amountDrawnFrom(any()) } answers {
            when (firstArg<TransactionPool>()) {
                TransactionPool.SAPLING -> Zatoshi(drawn)
                otherPool -> Zatoshi(1L)
                else -> Zatoshi(0L)
            }
        }
        every { totalPaymentAmount() } returns Zatoshi(payment)
        every { totalFeeRequired() } returns Zatoshi(fee)
        every { changeAmount() } returns Zatoshi(change)
    }
