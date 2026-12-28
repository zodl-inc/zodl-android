package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Broadcaster
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import co.electriccoin.zcash.ui.common.model.SwapQuote
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** How the deadline of a swap deposit reaches the SDK. */
class ProposalDataSourceSubmitDeadlineTest {
    private val broadcaster =
        mockk<Broadcaster> {
            coEvery { createProposedTransactions(any(), any(), any(), any(), any(), any()) } returns emptyList()
            coEvery { createTransactionFromPczt(any(), any(), any()) } returns emptyList()
        }
    private val connected = mockk<Synchronizer>().also { every { it.broadcaster } returns broadcaster }
    private val dataSource =
        ProposalDataSourceImpl(
            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns connected },
            persistableWalletProvider = mockk(relaxed = true),
            signerCapabilitiesProvider = mockk()
        )

    @Test
    fun bothOverloadsPassTheDeadlineOn() =
        runBlocking<Unit> {
            listOf(DEADLINE, null).forEach { deadline ->
                dataSource.submitTransaction(
                    proposal = mockk<Proposal>(),
                    account = mockk(relaxed = true),
                    seed = FirstClassByteArray(byteArrayOf(1)),
                    sizeBound = TransactionSizeBound.CONSENSUS,
                    submitDeadline = deadline
                )
                dataSource.submitTransaction(mockk<Pczt>(), mockk<Pczt>(), submitDeadline = deadline)

                coVerify(exactly = 1) {
                    broadcaster.createProposedTransactions(any(), any(), any(), any(), any(), deadline)
                }
                coVerify(exactly = 1) { broadcaster.createTransactionFromPczt(any(), any(), deadline) }
            }
        }

    @Test
    fun onlyASwapDepositHasADeadline() {
        val quote = mockk<SwapQuote> { every { deadline } returns DEADLINE }

        val exactInput = mockk<ExactInputSwapTransactionProposal>().also { every { it.quote } returns quote }
        val exactOutput = mockk<ExactOutputSwapTransactionProposal>().also { every { it.quote } returns quote }

        assertEquals(DEADLINE, exactInput.submitDeadline)
        assertEquals(DEADLINE, exactOutput.submitDeadline)
        assertNull(mockk<RegularTransactionProposal>().submitDeadline)
        assertNull(mockk<MigrationSweepTransactionProposal>().submitDeadline)
    }

    private companion object {
        val DEADLINE = Instant.parse("2026-12-28T10:00:00Z")
    }
}
