package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

/**
 * [PostprocessSwapTransactionUseCase] forwards each transaction id of a sent swap to the swap provider as a deposit.
 * Empty tx ids are skipped, and a per-deposit submission failure is logged and swallowed so the remaining deposits
 * still go out.
 *
 * Runs under Robolectric because the swallowed-failure path logs via `Twig` (android.util.Log).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PostprocessSwapTransactionUseCaseTest {
    @Test
    fun submitsEachTxIdAsADepositTransaction() =
        runTest {
            val fx = Fixtures()
            val proposal = swapProposal()

            fx.useCase(proposal, SubmitResult.Success(listOf("tx1", "tx2")))

            coVerify(exactly = 1) {
                fx.swapRepository.submitDepositTransaction(txId = "tx1", transactionProposal = proposal)
            }
            coVerify(exactly = 1) {
                fx.swapRepository.submitDepositTransaction(txId = "tx2", transactionProposal = proposal)
            }
            coVerify(exactly = 2) { fx.swapRepository.submitDepositTransaction(any(), any()) }
        }

    @Test
    fun skipsEmptyTxIds() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(), SubmitResult.Success(listOf("tx1", "", "tx2")))

            coVerify(exactly = 2) { fx.swapRepository.submitDepositTransaction(any(), any()) }
            coVerify(exactly = 0) { fx.swapRepository.submitDepositTransaction(txId = "", transactionProposal = any()) }
        }

    @Test
    fun submitsNothingWhenThereAreNoTxIds() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(), SubmitResult.Success(emptyList()))
            fx.useCase(swapProposal(), SubmitResult.Error(IllegalStateException("boom")))

            coVerify(exactly = 0) { fx.swapRepository.submitDepositTransaction(any(), any()) }
        }

    /** A deposit that may still reach the chain is reported whatever the submit result. */
    @Test
    fun reportsADepositWhoseSubmitDidNotSucceed() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(), SubmitResult.Partial(txIds = listOf("tx1"), statuses = listOf("success")))
            fx.useCase(swapProposal(), SubmitResult.GrpcFailure(txIds = listOf("tx1")))
            fx.useCase(swapProposal(), SubmitResult.Failure(txIds = listOf("tx1"), code = 18, description = null))

            coVerify(exactly = 3) {
                fx.swapRepository.submitDepositTransaction(txId = "tx1", transactionProposal = any())
            }
        }

    /** Saving again would replace the record, and with it a status polling saved while the deposit was being sent. */
    @Test
    fun neverSavesTheSwapAgain() =
        runTest {
            val metadataRepository = mockk<MetadataRepository>(relaxed = true)
            val koin =
                koinApplication {
                    modules(
                        module {
                            single { metadataRepository }
                            single { mockk<SwapRepository>(relaxed = true) }
                            singleOf(::PostprocessSwapTransactionUseCase)
                        }
                    )
                }.koin

            koin.get<PostprocessSwapTransactionUseCase>()(swapProposal(), SubmitResult.Success(listOf("tx1")))

            coVerify(exactly = 0) { metadataRepository.markTxAsSwap(any()) }
        }

    @Test
    fun continuesSubmittingRemainingDepositsWhenOneFails() =
        runTest {
            val fx = Fixtures()
            val proposal = swapProposal()
            coEvery {
                fx.swapRepository.submitDepositTransaction(txId = "tx1", transactionProposal = any())
            } throws RuntimeException("boom")

            fx.useCase(proposal, SubmitResult.Success(listOf("tx1", "tx2")))

            coVerify(exactly = 1) {
                fx.swapRepository.submitDepositTransaction(txId = "tx1", transactionProposal = proposal)
            }
            coVerify(exactly = 1) {
                fx.swapRepository.submitDepositTransaction(txId = "tx2", transactionProposal = proposal)
            }
        }

    private fun swapProposal(): SwapTransactionProposal = mockk()

    private class Fixtures {
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val useCase = PostprocessSwapTransactionUseCase(swapRepository)
    }
}
