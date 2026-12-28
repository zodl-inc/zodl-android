package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Proposal
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSource
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

class ZashiProposalRepositoryTPQTest {
    private val seed = FirstClassByteArray(byteArrayOf(1, 2, 3))
    private val account = mockk<ZodlAccount>(relaxed = true)
    private val proposal = mockk<Proposal>()
    private val result = SubmitResult.Success(listOf("abc"))

    private val proposalDataSource =
        mockk<ProposalDataSource>(relaxed = true) {
            coEvery { submitTransaction(any(), any(), any(), any(), any()) } returns result
        }

    private val tpqEntry = mockk<co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry>(relaxed = true)

    private val repository =
        ZashiProposalRepositoryImpl(
            accountDataSource = mockk(relaxed = true) { coEvery { getSelectedAccount() } returns account },
            proposalDataSource = proposalDataSource,
            zashiSpendingKeyDataSource =
                mockk {
                    coEvery { useZashiSeed<SubmitResult>(any()) } coAnswers {
                        firstArg<suspend (FirstClassByteArray) -> SubmitResult>().invoke(seed)
                    }
                },
            signerCapabilitiesProvider = mockk(relaxed = true),
            tpqMigrationEntry = tpqEntry,
        )

    @Test
    fun adoptsATPQMigrationAsTheCurrentTransaction() {
        repository.setTPQMigrationProposal(proposal)

        assertEquals(TPQMigrationTransactionProposal(proposal), repository.transactionProposal.value)
    }

    @Test
    fun submitsThroughTheRegularPipelineAndReportsTheTransactionId() =
        runBlocking<Unit> {
            repository.setTPQMigrationProposal(proposal)

            val submitted = repository.submit()

            assertIs<SubmitResult.Success>(submitted)
            assertEquals(listOf("abc"), submitted.txIds)
            coVerify(exactly = 1) { proposalDataSource.submitTransaction(proposal, account, seed, any(), any()) }
            assertIs<SubmitProposalState.Result>(repository.submitState.value)
        }

    @Test
    fun submitPassesTheHookOnToRunBeforeSending() =
        runBlocking<Unit> {
            repository.setTPQMigrationProposal(proposal)
            val beforeSending: suspend (List<String>) -> Unit = {}

            repository.submit(beforeSending)

            coVerify(exactly = 1) {
                proposalDataSource.submitTransaction(proposal, account, seed, any(), beforeSending)
            }
        }

    @Test
    fun clearDropsTheProposalAndTheSubmitState() =
        runBlocking<Unit> {
            repository.setTPQMigrationProposal(proposal)
            repository.submit()

            repository.clear()

            assertNull(repository.transactionProposal.value)
            assertNull(repository.submitState.value)
        }

    @Test
    fun aCancelledSubmitEndsWithAnErrorResultSoTheProgressScreenStopsSpinning() =
        runBlocking<Unit> {
            val cancellation = CancellationException("cancelled")
            coEvery { proposalDataSource.submitTransaction(any(), any(), any(), any(), any()) } throws cancellation
            repository.setTPQMigrationProposal(proposal)

            assertFailsWith<CancellationException> { repository.submit() }

            val state = assertIs<SubmitProposalState.Result>(repository.submitState.value)
            val error = assertIs<SubmitResult.Error>(state.submitResult)
            assertSame(cancellation, error.cause)
        }

    @Test
    fun aCompletedTPQMoveDismissesTheHomePromptForGood() =
        runBlocking<Unit> {
            repository.setTPQMigrationProposal(proposal)

            repository.submit()

            io.mockk.verify(exactly = 1) { tpqEntry.onMoveCompleted() }
        }
}
