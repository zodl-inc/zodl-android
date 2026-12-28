package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Broadcaster
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.CreatedTransaction
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.PersistableWallet
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.SubmitRejection
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import java.util.concurrent.CopyOnWriteArrayList

internal typealias SubmitOverload = suspend FakeSubmission.() -> SubmitResult

/** A real [ProposalDataSourceImpl] over a fake synchronizer ([connected]), whose every step a test can replace. */
internal class FakeSubmission(
    private val connected: Synchronizer = mockk<Synchronizer>()
) {
    var hook: suspend (List<String>) -> Unit = {}
    var create: suspend () -> List<CreatedTransaction> = { listOf(transaction(1)) }
    var submit: suspend (CreatedTransaction) -> TransactionSubmitResult = { TransactionSubmitResult.Success(it.txId) }
    var onEndpointRead: () -> Unit = {}
    var rejected: Flow<Map<TransactionId, SubmitRejection>> = flowOf(emptyMap())

    /** What reached the SDK, in order: `create`, then one `submit` per submission. */
    val steps: MutableList<String> = CopyOnWriteArrayList()

    private val broadcaster =
        mockk<Broadcaster> {
            coEvery { createProposedTransactions(any(), any(), any(), any(), any(), any()) } coAnswers {
                steps += "create"
                create()
            }
            coEvery { createTransactionFromPczt(any(), any(), any()) } coAnswers {
                steps += "create"
                create()
            }
            coEvery { submit(any(), any()) } coAnswers {
                steps += "submit"
                this@FakeSubmission.submit(firstArg())
            }
        }
    private val wallet =
        mockk<PersistableWallet> { every { endpoint } returns LightWalletEndpoint("example.com", 443, true) }

    val dataSource: ProposalDataSource =
        ProposalDataSourceImpl(
            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns connected },
            persistableWalletProvider =
                mockk {
                    coEvery { requirePersistableWallet() } coAnswers {
                        onEndpointRead()
                        wallet
                    }
                },
            signerCapabilitiesProvider = mockk()
        )

    init {
        every { connected.broadcaster } returns broadcaster
        every { connected.rejectedTransactions } answers { rejected }
    }

    fun failEndpointReadAfterCreation() {
        onEndpointRead = { check(steps.isEmpty()) { "The endpoint cannot be read again" } }
    }

    fun failReadingRejections() {
        rejected = flow { error("The rejections cannot be read") }
    }

    fun failReadBack() {
        create = { throw TransactionEncoderException.TransactionNotFoundException(transaction(1).txId) }
    }

    fun answerWithTransportFailure() {
        submit = { failure(it, code = -1, grpcError = true) }
    }

    companion object {
        /** Both overloads of [ProposalDataSource.submitTransaction]: from a proposal and from a signed PCZT. */
        val overloads: List<SubmitOverload> =
            listOf(
                {
                    dataSource.submitTransaction(
                        mockk<Proposal>(),
                        mockk<ZodlAccount>(relaxed = true),
                        FirstClassByteArray(byteArrayOf(1)),
                        TransactionSizeBound.CONSENSUS,
                        hook
                    )
                },
                { dataSource.submitTransaction(mockk<Pczt>(), mockk<Pczt>(), hook) }
            )

        /** One submission for each way to fail after storing. None gets an answer from a server, so all are pending. */
        fun failingAfterStoring(): List<FakeSubmission> =
            listOf<FakeSubmission.() -> Unit>(
                { hook = { error("The hook failed") } },
                { failEndpointReadAfterCreation() },
                { failReadingRejections() },
                { failReadBack() }
            ).map { fail ->
                FakeSubmission().apply {
                    answerWithTransportFailure()
                    fail()
                }
            }

        fun transaction(seed: Int) =
            CreatedTransaction(
                txId = FirstClassByteArray(ByteArray(32) { (it + seed).toByte() }),
                raw = FirstClassByteArray(byteArrayOf(1)),
                expiryHeight = null
            )

        fun failure(
            transaction: CreatedTransaction,
            code: Int,
            grpcError: Boolean = false,
            rejection: SubmitRejection? = null
        ): TransactionSubmitResult =
            TransactionSubmitResult.Failure(
                txId = transaction.txId,
                grpcError = grpcError,
                code = code,
                description = "refused",
                rejection = rejection
            )
    }
}
