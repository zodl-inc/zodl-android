package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.SwapTrackingMetadata
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/**
 * [ProcessSwapTransactionUseCase] records a freshly-submitted swap: it writes the swap metadata
 * (deposit address + quote details, status PENDING) and then forwards each broadcast transaction id
 * to the swap provider as a deposit. Empty tx ids are skipped, and a per-deposit submission failure
 * is logged and swallowed so the remaining deposits still go out.
 *
 * Runs under Robolectric because the swallowed-failure path logs via `Twig` (android.util.Log).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProcessSwapTransactionUseCaseTest {
    private val origin = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val destinationAsset = SwapAssetTestFixture.asset(tokenTicker = "eth", chainTicker = "eth")

    @Test
    fun savesSwapMetadataFromProposalAndQuote() =
        runTest {
            val fx = Fixtures()
            val proposal = swapProposal()

            fx.useCase(proposal, SubmitResult.Success(listOf("tx1")))

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(
                    depositAddress = "deposit-address",
                    provider = "near",
                    origin = origin,
                    destination = destinationAsset,
                    totalFees = Zatoshi(1000),
                    totalFeesUsd = BigDecimal("0.5"),
                    amountOutFormatted = BigDecimal("1.23"),
                    mode = SwapMode.EXACT_INPUT,
                    status = SwapStatus.PENDING
                )
            }
        }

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
    fun savesMetadataButSubmitsNothingWhenThereAreNoTxIds() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(), SubmitResult.Success(emptyList()))

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any()
                )
            }
            coVerify(exactly = 0) { fx.swapRepository.submitDepositTransaction(any(), any()) }
        }

    /**
     * A Maya swap is keyed by its deposit transaction, Maya's vault being shared by every swap, so the record
     * keeps that transaction id, the quote details `/track` cannot echo, the amount sent, the user's destination
     * address, the refund address, the quote-time USD values of both amounts, the provider's identifiers of both
     * assets and the quoted amount received.
     */
    @Test
    fun savesTheDepositTransactionAndTrackingDetailsOfAMayaSwap() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(SwapProvider.MAYA), SubmitResult.Success(listOf("deposittxid")))

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(
                    depositAddress = "deposit-address",
                    provider = "maya",
                    origin = origin,
                    destination = destinationAsset,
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
                            originAssetId = origin.assetId,
                            destinationAssetId = destinationAsset.assetId,
                            quotedAmountOutFormatted = BigDecimal("1.23"),
                        )
                )
            }
        }

    /** Without a deposit transaction there is nothing to track a Maya swap by, so nothing is saved. */
    @Test
    fun aMayaSwapWithoutATransactionIsNotSaved() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(SwapProvider.MAYA), SubmitResult.Success(emptyList()))

            coVerify(exactly = 0) {
                fx.metadataRepository.markTxAsSwap(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            }
        }

    /** No transaction was created: no funds moved, so a Maya swap leaves no record to poll for a deposit. */
    @Test
    fun aMayaDepositThatWasNeverCreatedIsNotSaved() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(SwapProvider.MAYA), SubmitResult.Error(IllegalStateException("boom")))

            coVerify(exactly = 0) {
                fx.metadataRepository.markTxAsSwap(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            }
        }

    /**
     * A deposit some server accepted, one still being resubmitted, or one every server rejected, which the SDK's
     * background resubmission can still broadcast, may arrive, so it is tracked.
     */
    @Test
    fun aMayaDepositThatMayReachTheNetworkIsSaved() =
        runTest {
            val fx = Fixtures()

            fx.useCase(
                swapProposal(SwapProvider.MAYA),
                SubmitResult.Partial(txIds = listOf("deposittxid"), statuses = listOf("success"))
            )
            fx.useCase(swapProposal(SwapProvider.MAYA), SubmitResult.GrpcFailure(txIds = listOf("deposittxid")))
            fx.useCase(
                swapProposal(SwapProvider.MAYA),
                SubmitResult.Failure(txIds = listOf("deposittxid"), code = 18, description = "rejected")
            )

            coVerify(exactly = 3) {
                fx.metadataRepository.markTxAsSwap(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            }
        }

    /**
     * A software Maya deposit whose submission timed out or failed in transport still exists and may still reach the
     * chain: it is saved with the full Maya record, keyed by the last transaction id, the one paying the vault.
     */
    @Test
    fun aMayaDepositWhoseSubmissionTimedOutIsSavedWithItsRecord() =
        runTest {
            listOf(
                SubmitResult.GrpcFailure(
                    txIds = listOf("shieldtx", "deposittxid"),
                    reason = SubmitResult.GrpcFailure.Reason.TIMEOUT
                ),
                SubmitResult.GrpcFailure(txIds = listOf("deposittxid", "")),
            ).forEach { result ->
                val fx = Fixtures()

                fx.useCase(swapProposal(SwapProvider.MAYA), result)

                coVerify(exactly = 1) {
                    fx.metadataRepository.markTxAsSwap(
                        depositAddress = "deposit-address",
                        provider = "maya",
                        origin = origin,
                        destination = destinationAsset,
                        totalFees = Zatoshi(1000),
                        totalFeesUsd = BigDecimal("0.5"),
                        amountOutFormatted = BigDecimal("1.23"),
                        mode = SwapMode.EXACT_INPUT,
                        status = SwapStatus.PENDING,
                        tracking = mayaTracking()
                    )
                }
            }
        }

    /** A transport failure that left no transaction id has nothing to track a Maya swap by: nothing is saved. */
    @Test
    fun aMayaDepositWithoutATransactionIdAfterATimeoutIsNotSaved() =
        runTest {
            val fx = Fixtures()

            fx.useCase(
                swapProposal(SwapProvider.MAYA),
                SubmitResult.GrpcFailure(txIds = listOf(""), reason = SubmitResult.GrpcFailure.Reason.TIMEOUT)
            )

            coVerify(exactly = 0) {
                fx.metadataRepository.markTxAsSwap(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            }
        }

    /** A NEAR swap keeps main's behaviour: it is saved whatever the submit result. */
    @Test
    fun aNearSwapIsSavedEvenWhenItsSubmitFailed() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(), SubmitResult.Failure(txIds = listOf("tx1"), code = 18, description = null))

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            }
        }

    @Test
    fun continuesSubmittingRemainingDepositsWhenOneFails() =
        runTest {
            val fx = Fixtures()
            val proposal = swapProposal()
            coEvery {
                fx.swapRepository.submitDepositTransaction(txId = "tx1", transactionProposal = any())
            } throws RuntimeException("boom")

            // Must not throw — the failure is logged and the next deposit is still attempted.
            fx.useCase(proposal, SubmitResult.Success(listOf("tx1", "tx2")))

            coVerify(exactly = 1) {
                fx.swapRepository.submitDepositTransaction(txId = "tx1", transactionProposal = proposal)
            }
            coVerify(exactly = 1) {
                fx.swapRepository.submitDepositTransaction(txId = "tx2", transactionProposal = proposal)
            }
        }

    private fun mayaTracking() =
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
            originAssetId = origin.assetId,
            destinationAssetId = destinationAsset.assetId,
            quotedAmountOutFormatted = BigDecimal("1.23"),
        )

    private suspend fun swapProposal(swapProvider: SwapProvider = SwapProvider.NEAR): SwapTransactionProposal {
        val walletAddress = WalletAddress.Unified.new("deposit-address")
        val stubbed =
            mockk<SwapQuote> {
                every { provider } returns swapProvider
                every { swapId } returns "swap-id"
                every { trackingChainId } returns "zcash"
                every { slippage } returns BigDecimal("2")
                every { deadline } returns DEADLINE
                every { affiliateFee } returns BigDecimal("0.001")
                every { originAsset } returns origin
                every { destinationAsset } returns this@ProcessSwapTransactionUseCaseTest.destinationAsset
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
        return mockk {
            every { this@mockk.quote } returns quote
            every { destination } returns walletAddress
            every { totalFees } returns Zatoshi(1000)
            every { totalFeesUsd } returns BigDecimal("0.5")
        }
    }

    private class Fixtures {
        val metadataRepository = mockk<MetadataRepository>(relaxed = true)
        val swapRepository = mockk<SwapRepository>(relaxed = true)
        val useCase = ProcessSwapTransactionUseCase(metadataRepository, swapRepository)
    }
}

private val DEADLINE = Instant.fromEpochSeconds(1_800_000_000)
