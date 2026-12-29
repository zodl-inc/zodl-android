package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.SdkSynchronizer
import cash.z.ecc.android.sdk.model.CreatedTransaction
import cash.z.ecc.android.sdk.model.SubmitRejection
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import co.electriccoin.zcash.ui.common.model.SubmitResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

/** What [ProposalDataSource.submitTransaction] makes of a failure before and after its transactions are stored. */
class ProposalDataSourceAfterStoringTest {
    private val first = FakeSubmission.transaction(1)
    private val second = FakeSubmission.transaction(2)

    @Test
    fun everyFailureAfterStoringIsPendingWithoutADescription() =
        withBothOverloads { submitWith ->
            FakeSubmission.failingAfterStoring().forEach { submission ->
                val result = assertIs<SubmitResult.GrpcFailure>(submission.submitWith())

                assertNull(result.description)
                assertNull(result.reason)
            }
        }

    @Test
    fun theEndpointReadBeforeCreationIsUsedWhenItCannotBeReadAgain() =
        withBothOverloads { submitWith ->
            val submission = FakeSubmission().apply { failEndpointReadAfterCreation() }

            assertEquals(SubmitResult.Success(listOf(first.txIdString())), submission.submitWith())
            assertEquals(listOf("create", "submit"), submission.steps)
        }

    @Test
    fun nothingIsCreatedWhenTheEndpointCannotBeRead() =
        withBothOverloads { submitWith ->
            val submission = FakeSubmission().apply { onEndpointRead = { error("no endpoint") } }

            assertFailsWith<IllegalStateException> { submission.submitWith() }
            assertEquals(emptyList<String>(), submission.steps)
        }

    @Test
    fun aSubmissionThatThrowsLeavesEveryTransactionPending() =
        withBothOverloads { submitWith ->
            val transactions = FailingOnceList(listOf(first, second))
            val submission =
                FakeSubmission().apply {
                    create = { transactions }
                    hook = { transactions.isNextReadFailing = true }
                }

            assertEquals(
                SubmitResult.GrpcFailure(listOf(first.txIdString(), second.txIdString())),
                submission.submitWith()
            )
            assertEquals(listOf("create"), submission.steps)
        }

    @Test
    fun withoutTheRejectionsTheSubmitResultsStillDecide() =
        withBothOverloads { submitWith ->
            val rejection = SubmitRejection.TOO_LARGE
            val deadlinePassed = TransactionSubmitResult.Failure.CODE_SUBMIT_DEADLINE_PASSED
            val accepted = FakeSubmission().apply { failReadingRejections() }
            val rejected =
                FakeSubmission().apply {
                    failReadingRejections()
                    submit = { FakeSubmission.failure(it, code = -25, rejection = rejection) }
                }
            val refusedForItsDeadline =
                FakeSubmission().apply {
                    failReadingRejections()
                    submit = { FakeSubmission.failure(it, code = deadlinePassed) }
                }
            val partlyRefused =
                FakeSubmission().apply {
                    failReadingRejections()
                    create = { listOf(first, second) }
                    submit = {
                        if (it == first) {
                            TransactionSubmitResult.Success(it.txId)
                        } else {
                            FakeSubmission.failure(it, code = deadlinePassed)
                        }
                    }
                }

            assertIs<SubmitResult.Success>(accepted.submitWith())
            assertEquals(rejection, assertIs<SubmitResult.Failure>(rejected.submitWith()).rejection)
            assertEquals(deadlinePassed, assertIs<SubmitResult.Failure>(refusedForItsDeadline.submitWith()).code)
            assertIs<SubmitResult.Partial>(partlyRefused.submitWith())
        }

    @Test
    fun aFailingRefreshKeepsTheResultAndTheOtherRefresh() =
        withBothOverloads { submitWith ->
            val synchronizer = mockk<SdkSynchronizer>()
            every { synchronizer.refreshTransactions() } throws IllegalStateException("no transactions")
            coEvery { synchronizer.refreshAllBalances() } throws IllegalStateException("no balances")

            assertIs<SubmitResult.Success>(FakeSubmission(synchronizer).submitWith())

            verify(exactly = 1) { synchronizer.refreshTransactions() }
            coVerify(exactly = 1) { synchronizer.refreshAllBalances() }
        }

    /** The hook still runs, so that a swap known by its deposit address is saved; that may fail as well. */
    @Test
    fun transactionsThatCannotBeReadBackArePendingWithoutIds() =
        withBothOverloads { submitWith ->
            listOf(false, true).forEach { isHookFailing ->
                val hookIds = mutableListOf<List<String>>()
                val submission =
                    FakeSubmission().apply {
                        failReadBack()
                        hook = {
                            hookIds += it
                            check(!isHookFailing) { "the hook failed" }
                        }
                    }

                assertEquals(SubmitResult.GrpcFailure(emptyList()), submission.submitWith())
                assertEquals(listOf(emptyList<String>()), hookIds)
                assertEquals(listOf("create"), submission.steps)
            }
        }

    @Test
    fun theCancellationOfTheCallerIsRethrownAndNothingIsSent() =
        withBothOverloads { submitWith ->
            val isHookRunning = CompletableDeferred<Unit>()
            val submission =
                FakeSubmission().apply {
                    hook = {
                        isHookRunning.complete(Unit)
                        awaitCancellation()
                    }
                }

            coroutineScope {
                val submitting = async { submission.submitWith() }
                isHookRunning.await()
                submitting.cancel()

                assertFailsWith<CancellationException> { submitting.await() }
            }
            assertEquals(listOf("create"), submission.steps)
        }

    @Test
    fun aTimeoutInsideAStepIsAFailureOfThatStepOnly() =
        withBothOverloads { submitWith ->
            val submission = FakeSubmission().apply { hook = { withTimeout(1) { awaitCancellation() } } }

            assertIs<SubmitResult.Success>(submission.submitWith())
            assertEquals(listOf("create", "submit"), submission.steps)
        }

    private fun withBothOverloads(test: suspend (SubmitOverload) -> Unit) =
        runBlocking { FakeSubmission.overloads.forEach { test(it) } }

    /** Throws from the next iteration after [isNextReadFailing] is set, then reads normally again. */
    private class FailingOnceList(
        private val transactions: List<CreatedTransaction>
    ) : List<CreatedTransaction> by transactions {
        var isNextReadFailing = false

        override fun iterator(): Iterator<CreatedTransaction> {
            if (isNextReadFailing) {
                isNextReadFailing = false
                error("the submission failed")
            }
            return transactions.iterator()
        }
    }
}
