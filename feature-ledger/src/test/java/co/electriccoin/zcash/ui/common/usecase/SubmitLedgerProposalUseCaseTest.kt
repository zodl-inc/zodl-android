package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.SwapTrackingMetadata
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.LedgerProposalRepository
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/**
 * [SubmitLedgerProposalUseCase] submits the proposal the device has signed, off-thread, and replaces
 * the whole back stack with Transaction Progress in one command. Swap proposals additionally run
 * [ProcessSwapTransactionUseCase], and the send prefill is always cleared once submission settles,
 * success or failure.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SubmitLedgerProposalUseCaseTest {
    @Test
    fun submitsClearsSwapStateAndNavigatesToProgress() =
        runTest {
            val fx = useCase()
            fx.givenProposal(mockk<TransactionProposal>())

            fx.useCase()

            coVerify(exactly = 1) { fx.ledgerProposalRepository.submit() }
            verify(exactly = 1) { fx.swapRepository.clear() }
            verify(exactly = 1) { fx.navigationRouter.replaceAll(TransactionProgressArgs) }
        }

    @Test
    fun aSecondSignedAfterANewPcztSubmitsAgain() =
        runTest {
            val fx = useCase()
            val submitState = MutableStateFlow<SubmitProposalState?>(null)
            every { fx.ledgerProposalRepository.submitState } returns submitState
            fx.givenProposal(mockk<TransactionProposal>())

            fx.useCase()
            submitState.value = SubmitProposalState.Result(mockk(relaxed = true))
            fx.useCase()

            coVerify(exactly = 2) { fx.ledgerProposalRepository.submit() }
            verify(exactly = 2) { fx.navigationRouter.replaceAll(TransactionProgressArgs) }
        }

    @Test
    fun anEmptyRepositoryFailsTheSessionInsteadOfSubmitting() =
        runTest {
            val fx = useCase()
            every { fx.ledgerProposalRepository.transactionProposal } returns MutableStateFlow(null)

            fx.useCase()

            coVerify(exactly = 0) { fx.ledgerProposalRepository.getTransactionProposal() }
            coVerify(exactly = 0) { fx.ledgerProposalRepository.submit() }
            verify(exactly = 0) { fx.navigationRouter.replaceAll(*anyVararg()) }
            verify(exactly = 1) { fx.ledgerProposalRepository.failSignedSessionWithoutProposal() }
        }

    @Test
    fun swapProposalsRunPostProcessing() =
        runTest {
            val fx = useCase()
            val proposal = mockk<SwapTransactionProposal>(relaxed = true)
            val result = mockk<SubmitResult>(relaxed = true)
            fx.givenProposal(proposal, result)

            fx.useCase()

            coVerify(exactly = 1) { fx.processSwapTransaction(proposal, result) }
        }

    /** A swap deposit whose quote expired while the device signed it is never broadcast. */
    @Test
    fun anExpiredSwapQuoteIsNotSubmitted() =
        runTest {
            val fx = useCase()
            val proposal = mockk<SwapTransactionProposal>(relaxed = true)
            fx.givenProposal(proposal)
            coEvery { fx.expiredSwapQuoteGuard(proposal) } returns true

            fx.useCase()

            coVerify(exactly = 0) { fx.ledgerProposalRepository.submit() }
            verify(exactly = 0) { fx.swapRepository.clear() }
            verify(exactly = 0) { fx.navigationRouter.replaceAll(*anyVararg()) }
        }

    @Test
    fun nonSwapProposalsSkipPostProcessing() =
        runTest {
            val fx = useCase()
            fx.givenProposal(mockk<TransactionProposal>())

            fx.useCase()

            coVerify(exactly = 0) { fx.processSwapTransaction(any(), any()) }
        }

    @Test
    fun theSendPrefillIsClearedEvenWhenSubmitFails() =
        runTest {
            val fx = useCase()
            fx.givenProposal(mockk<TransactionProposal>())
            coEvery { fx.ledgerProposalRepository.submit() } throws RuntimeException("boom")

            fx.useCase()

            verify(exactly = 1) { fx.prefillSend.clear() }
            verify(exactly = 1) { fx.navigationRouter.replaceAll(TransactionProgressArgs) }
        }

    /**
     * A Ledger Maya deposit is recorded once its submit returns, with the Maya record: keyed by the deposit
     * transaction, with the quote details `/track` cannot echo. A transport timeout still leaves the deposit to track.
     */
    @Test
    fun aLedgerMayaSwapIsRecordedWithItsMayaRecord() =
        runTest {
            listOf(
                SubmitResult.Success(listOf("deposittxid")),
                SubmitResult.GrpcFailure(
                    txIds = listOf("deposittxid"),
                    reason = SubmitResult.GrpcFailure.Reason.TIMEOUT
                ),
            ).forEach { result ->
                val metadataRepository = mockk<MetadataRepository>(relaxed = true)
                val fx =
                    useCase(ProcessSwapTransactionUseCase(metadataRepository, mockk<SwapRepository>(relaxed = true)))
                fx.givenProposal(mayaProposal(), result)

                fx.useCase()

                coVerify(exactly = 1) {
                    metadataRepository.markTxAsSwap(
                        depositAddress = VAULT,
                        provider = "maya",
                        origin = mayaOrigin,
                        destination = mayaDestination,
                        totalFees = Zatoshi(1000),
                        totalFeesUsd = BigDecimal("0.5"),
                        amountOutFormatted = BigDecimal("1.23"),
                        mode = SwapMode.EXACT_INPUT,
                        status = SwapStatus.PENDING,
                        tracking =
                            SwapTrackingMetadata(
                                depositTxId = "deposittxid",
                                chainId = "zcash",
                                swapId = "swap-id",
                                slippage = BigDecimal("2"),
                                deadline = DEADLINE.toJavaInstant(),
                                affiliateFee = BigDecimal("0.001"),
                                amountInFormatted = BigDecimal("0.1"),
                                destinationAddress = "bc1qdestination",
                                refundAddress = "u1refund",
                                amountInUsd = BigDecimal("3"),
                                amountOutUsd = BigDecimal("2.9"),
                                originAssetId = "ZEC.ZEC",
                                destinationAssetId = "BTC.BTC",
                                quotedAmountOutFormatted = BigDecimal("1.23"),
                            )
                    )
                }
            }
        }

    private val mayaOrigin = mockk<SwapAsset> { every { assetId } returns "ZEC.ZEC" }

    private val mayaDestination = mockk<SwapAsset> { every { assetId } returns "BTC.BTC" }

    /** A Maya deposit to [VAULT], its quote stubbed with the details a Maya record keeps. */
    private suspend fun mayaProposal(): SwapTransactionProposal {
        val stubbed =
            mockk<SwapQuote> {
                every { provider } returns SwapProvider.MAYA
                every { swapId } returns "swap-id"
                every { trackingChainId } returns "zcash"
                every { slippage } returns BigDecimal("2")
                every { deadline } returns DEADLINE
                every { affiliateFee } returns BigDecimal("0.001")
                every { originAsset } returns mayaOrigin
                every { destinationAsset } returns mayaDestination
                every { amountOutFormatted } returns BigDecimal("1.23")
                every { amountInFormatted } returns BigDecimal("0.1")
                every { amountInUsd } returns BigDecimal("3")
                every { amountOutUsd } returns BigDecimal("2.9")
                every { mode } returns SwapMode.EXACT_INPUT
            }
        val quote =
            object : SwapQuote by stubbed {
                override val destinationAddress: SwapAddress = DynamicSwapAddress("bc1qdestination")
                override val refundAddress: SwapAddress = DynamicSwapAddress("u1refund")
            }
        val vault = WalletAddress.Transparent.new(VAULT)
        return mockk {
            every { this@mockk.quote } returns quote
            every { destination } returns vault
            every { totalFees } returns Zatoshi(1000)
            every { totalFeesUsd } returns BigDecimal("0.5")
        }
    }

    private fun Fixtures.givenProposal(
        proposal: TransactionProposal,
        submitResult: SubmitResult = mockk(relaxed = true),
    ) {
        every { ledgerProposalRepository.transactionProposal } returns MutableStateFlow(proposal)
        coEvery { ledgerProposalRepository.submit() } returns submitResult
    }

    /** Pins the use case's off-thread submit scope to the test scheduler so it runs eagerly. */
    private fun TestScope.useCase(
        processSwapTransaction: ProcessSwapTransactionUseCase = mockk(relaxed = true)
    ): Fixtures {
        val fx = Fixtures(processSwapTransaction)
        fx.useCase.scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        return fx
    }

    private class Fixtures(
        val processSwapTransaction: ProcessSwapTransactionUseCase
    ) {
        val navigationRouter = mockk<NavigationRouter>(relaxed = true)
        val ledgerProposalRepository =
            mockk<LedgerProposalRepository>(relaxed = true)
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val prefillSend = mockk<PrefillSendUseCase>(relaxed = true)
        val expiredSwapQuoteGuard = mockk<ExpiredSwapQuoteGuardUseCase>(relaxed = true)
        val useCase =
            SubmitLedgerProposalUseCase(
                ledgerProposalRepository = ledgerProposalRepository,
                navigationRouter = navigationRouter,
                swapRepository = swapRepository,
                processSwapTransaction = processSwapTransaction,
                prefillSend = prefillSend,
                expiredSwapQuoteGuard = expiredSwapQuoteGuard,
            )
    }
}

private const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"

private val DEADLINE = Instant.fromEpochSeconds(1_800_000_000)
