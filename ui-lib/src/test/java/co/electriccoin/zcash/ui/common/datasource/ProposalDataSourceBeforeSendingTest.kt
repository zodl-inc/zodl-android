package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Broadcaster
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.CreatedTransaction
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

private typealias Submission = suspend (ProposalDataSource, suspend (List<String>) -> Unit) -> SubmitResult

/** When [ProposalDataSource.submitTransaction] runs its `beforeSending` hook, and with which ids. */
class ProposalDataSourceBeforeSendingTest {
    /** What the hook saves must be in place before the first transaction can leave, under the ids the result has. */
    @Test
    fun theHookRunsAfterCreationAndBeforeTheFirstSubmit() =
        runBlocking {
            submissions().forEach { submission ->
                val steps = mutableListOf<String>()
                val hookIds = mutableListOf<List<String>>()
                val broadcaster = broadcaster(steps) { listOf(createdTransaction(1), createdTransaction(2)) }

                val result =
                    submission(submittingDataSource(broadcaster)) {
                        steps += "hook"
                        hookIds += it
                    }

                assertEquals(listOf("create", "hook", "submit", "submit"), steps)
                assertIs<SubmitResult.Success>(result)
                assertEquals(listOf(result.txIds), hookIds)
                assertEquals(listOf(createdTransaction(1), createdTransaction(2)).map { it.txIdString() }, result.txIds)
            }
        }

    @Test
    fun theHookDoesNotRunWhenNoTransactionWasCreated() =
        runBlocking {
            submissions().forEach { submission ->
                val steps = mutableListOf<String>()

                val result = submission(submittingDataSource(broadcaster(steps) { emptyList() })) { steps += "hook" }

                assertIs<SubmitResult.Failure>(result)
                assertEquals(listOf("create"), steps)
            }
        }

    @Test
    fun theHookDoesNotRunWhenTheCreationFails() =
        runBlocking {
            submissions().forEach { submission ->
                val steps = mutableListOf<String>()
                val broadcaster = broadcaster(steps) { error("creation failed") }

                assertFailsWith<IllegalStateException> {
                    submission(submittingDataSource(broadcaster)) { steps += "hook" }
                }

                assertEquals(listOf("create"), steps)
            }
        }

    /** The transactions are stored and the SDK would send them anyway, so a failing hook does not stop them. */
    @Test
    fun aFailingHookDoesNotStopTheTransactionsFromBeingSent() =
        runBlocking {
            submissions().forEach { submission ->
                val steps = mutableListOf<String>()
                val broadcaster = broadcaster(steps) { listOf(createdTransaction(1), createdTransaction(2)) }

                val result =
                    submission(submittingDataSource(broadcaster)) {
                        steps += "hook"
                        error("the hook failed")
                    }

                assertEquals(listOf("create", "hook", "submit", "submit"), steps)
                assertIs<SubmitResult.Success>(result)
                assertEquals(listOf(createdTransaction(1), createdTransaction(2)).map { it.txIdString() }, result.txIds)
            }
        }

    /** Both overloads of [ProposalDataSource.submitTransaction]: from a proposal and from a signed PCZT. */
    private fun submissions(): List<Submission> =
        listOf(
            { dataSource, hook ->
                dataSource.submitTransaction(
                    mockk<Proposal>(),
                    mockk<ZodlAccount>(relaxed = true),
                    FirstClassByteArray(byteArrayOf(1)),
                    TransactionSizeBound.CONSENSUS,
                    hook
                )
            },
            { dataSource, hook -> dataSource.submitTransaction(mockk<Pczt>(), mockk<Pczt>(), hook) }
        )

    private fun broadcaster(
        steps: MutableList<String>,
        create: () -> List<CreatedTransaction>
    ): Broadcaster =
        mockk {
            coEvery { createProposedTransactions(any(), any(), any(), any(), any()) } coAnswers {
                steps += "create"
                create()
            }
            coEvery { createTransactionFromPczt(any(), any()) } coAnswers {
                steps += "create"
                create()
            }
            coEvery { submit(any(), any()) } coAnswers {
                steps += "submit"
                TransactionSubmitResult.Success(firstArg<CreatedTransaction>().txId)
            }
        }

    private fun submittingDataSource(broadcaster: Broadcaster): ProposalDataSource {
        val synchronizer = mockk<Synchronizer>()
        every { synchronizer.broadcaster } returns broadcaster
        every { synchronizer.rejectedTransactions } returns MutableStateFlow(emptyMap())
        return ProposalDataSourceImpl(
            synchronizerProvider = mockk { coEvery { getSynchronizer() } returns synchronizer },
            persistableWalletProvider =
                mockk {
                    coEvery { requirePersistableWallet() } returns
                        mockk { every { endpoint } returns LightWalletEndpoint("example.com", 443, true) }
                },
            signerCapabilitiesProvider = mockk()
        )
    }

    /** Ids that are not palindromes, so a wrong byte order shows. */
    private fun createdTransaction(seed: Int) =
        CreatedTransaction(
            txId = FirstClassByteArray(ByteArray(32) { (it + seed).toByte() }),
            raw = FirstClassByteArray(byteArrayOf(1)),
            expiryHeight = null
        )
}
