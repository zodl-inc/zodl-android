package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.Transaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GetIsTPQMovePendingUseCaseTest {
    @Test
    fun aPendingSendToTheTPQAddressIsAPendingMove() =
        runTest {
            assertEquals(true, observe(listOf(pending(received = Zatoshi(5L)))))
        }

    @Test
    fun aPendingSwapToTheTPQAddressIsNoMove() =
        runTest {
            assertEquals(false, observe(listOf(pending(received = Zatoshi(5L))), swap = mockk()))
        }

    @Test
    fun aConfirmedMoveOrAPendingSendElsewhereIsNoPendingMoveAndNeedsNoMetadata() =
        runTest {
            val metadata = metadataRepository(swap = null)
            val transactions = listOf(confirmed(received = Zatoshi(5L)), pending(received = null))

            assertEquals(false, useCase(transactions, metadata).observe().first())
            verify(exactly = 0) { metadata.observeTransactionMetadata(any()) }
        }

    @Test
    fun aTransactionListNotLoadedYetLeavesThePendingMoveUnknown() =
        runTest {
            assertNull(observe(null))
        }

    @Test
    fun aLoadedEmptyTransactionListMeansNoPendingMove() =
        runTest {
            assertEquals(false, observe(emptyList()))
        }

    private suspend fun observe(
        transactions: List<Transaction>?,
        swap: TransactionSwapMetadata? = null
    ) = useCase(transactions, metadataRepository(swap)).observe().first()

    private fun useCase(
        transactions: List<Transaction>?,
        metadata: MetadataRepository
    ) = GetIsTPQMovePendingUseCase(
        transactionRepository =
            mockk<TransactionRepository> { every { this@mockk.transactions } returns flowOf(transactions) },
        metadataRepository = metadata,
    )

    private fun metadataRepository(swap: TransactionSwapMetadata?) =
        mockk<MetadataRepository> {
            every { observeTransactionMetadata(any()) } returns flowOf(TransactionMetadata(false, false, null, swap))
        }

    private fun overview(received: Zatoshi?) =
        mockk<TransactionOverview> { every { tpqReceived } returns received }

    private fun pending(received: Zatoshi?) =
        SendTransaction.Pending(ID, Zatoshi(10L), null, 0, null, emptyList(), overview(received), null)

    private fun confirmed(received: Zatoshi?) =
        SendTransaction.Success(ID, Zatoshi(10L), null, 0, null, emptyList(), overview(received), null)
}

private const val TRANSACTION_ID_SIZE = 32

private val ID: TransactionId = TransactionId.new(ByteArray(TRANSACTION_ID_SIZE) { 1 })
