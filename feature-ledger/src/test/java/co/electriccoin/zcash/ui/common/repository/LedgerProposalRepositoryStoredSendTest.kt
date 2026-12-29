package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.Broadcaster
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.CreatedTransaction
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSource
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSourceImpl
import co.electriccoin.zcash.ui.common.model.SubmitResult
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/** How a Ledger send ends when something fails before or after its transaction is stored. */
class LedgerProposalRepositoryStoredSendTest : LedgerProposalRepositoryTestBase() {
    private val transaction =
        CreatedTransaction(
            txId = FirstClassByteArray(ByteArray(32) { it.toByte() }),
            raw = FirstClassByteArray(byteArrayOf(1)),
            expiryHeight = null
        )
    private val broadcaster =
        mockk<Broadcaster> {
            coEvery { createTransactionFromPczt(any(), any(), any()) } returns listOf(transaction)
        }

    @Test
    fun aFailingHookLeavesTheUnansweredSendPending() =
        runTest(dispatcher) {
            coEvery { broadcaster.submit(any(), any()) } returns
                TransactionSubmitResult.Failure(transaction.txId, grpcError = true, code = -1, description = null)
            givenSubmittableStoring()

            val result = repository.submit { error("the hook failed") }

            assertEquals(SubmitResult.GrpcFailure(listOf(transaction.txIdString())), result)
            assertEquals(SubmitProposalState.Result(result), repository.submitState.value)
        }

    @Test
    fun aStoredTransactionThatCannotBeReadBackIsPending() =
        runTest(dispatcher) {
            coEvery { broadcaster.createTransactionFromPczt(any(), any(), any()) } throws
                TransactionEncoderException.TransactionNotFoundException(transaction.txId)
            givenSubmittableStoring()

            val result = repository.submit()

            assertEquals(SubmitResult.GrpcFailure(emptyList()), result)
            assertEquals(SubmitProposalState.Result(result), repository.submitState.value)
        }

    @Test
    fun aFailureToEndTheFlowKeepsTheSuccess() =
        runTest(dispatcher) {
            coEvery { broadcaster.submit(any(), any()) } returns TransactionSubmitResult.Success(transaction.txId)
            every { signerCapabilitiesProvider.endFlow() } throws IllegalStateException("cannot end")
            givenSubmittableStoring()

            val result = repository.submit()

            assertIs<SubmitResult.Success>(result)
            assertEquals(SubmitProposalState.Result(result), repository.submitState.value)
            verify(exactly = 1) { signerCapabilitiesProvider.endFlow() }
        }

    @Test
    fun aFailureBeforeStoringIsAnError() =
        runTest(dispatcher) {
            coEvery { broadcaster.createTransactionFromPczt(any(), any(), any()) } throws
                IllegalStateException("not created")
            givenSubmittableStoring()

            assertFailsWith<IllegalStateException> { repository.submit() }

            val state = assertIs<SubmitProposalState.Result>(repository.submitState.value)
            val error = assertIs<SubmitResult.Error>(state.submitResult)
            assertEquals("not created", error.cause.message)
        }

    /** A signed proposal submitted by a real [ProposalDataSourceImpl] over [broadcaster]. */
    private suspend fun TestScope.givenSubmittableStoring() {
        val synchronizer = mockk<Synchronizer>()
        every { synchronizer.broadcaster } returns broadcaster
        every { synchronizer.rejectedTransactions } returns flowOf(emptyMap())
        val dataSource: ProposalDataSource =
            ProposalDataSourceImpl(
                synchronizerProvider = mockk { coEvery { getSynchronizer() } returns synchronizer },
                persistableWalletProvider = mockk(relaxed = true),
                signerCapabilitiesProvider = signerCapabilitiesProvider
            )
        givenSubmittable { beforeSending ->
            dataSource.submitTransaction(mockk<Pczt>(), mockk<Pczt>(), beforeSending)
        }
    }
}
