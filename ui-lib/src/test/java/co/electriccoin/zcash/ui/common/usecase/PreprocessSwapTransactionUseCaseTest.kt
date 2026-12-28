package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.MarkTxAsSwapParams
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/**
 * [PreprocessSwapTransactionUseCase] saves the swap (deposit address + quote details, status PENDING) before its
 * deposit is sent, and never keeps the deposit from being sent: a save that fails or hangs only ends the wait for it.
 *
 * Runs under Robolectric because the failure paths log via `Twig` (android.util.Log).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreprocessSwapTransactionUseCaseTest {
    private val origin = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val destinationAsset = SwapAssetTestFixture.asset(tokenTicker = "eth", chainTicker = "eth")

    @Test
    fun savesSwapMetadataFromProposalAndQuote() =
        runTest {
            val fx = Fixtures()
            val proposal = swapProposal()

            fx.useCase(proposal, listOf("tx1"))

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(
                    MarkTxAsSwapParams(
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
                )
            }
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

            fx.useCase(swapProposal(SwapProvider.MAYA), listOf("deposittxid"))

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(mayaParams())
            }
        }

    /** Without a deposit transaction there is nothing to track a Maya swap by, so nothing is saved. */
    @Test
    fun aMayaSwapWithoutATransactionIsNotSaved() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(SwapProvider.MAYA), emptyList())

            coVerify(exactly = 0) {
                fx.metadataRepository.markTxAsSwap(any())
            }
        }

    /** The record is keyed by the last transaction, the one paying the vault. */
    @Test
    fun aMayaSwapIsKeyedByItsLastNonEmptyTransactionId() =
        runTest {
            listOf(listOf("shieldtx", "deposittxid"), listOf("deposittxid", "")).forEach { txIds ->
                val fx = Fixtures()

                fx.useCase(swapProposal(SwapProvider.MAYA), txIds)

                coVerify(exactly = 1) {
                    fx.metadataRepository.markTxAsSwap(mayaParams())
                }
            }
        }

    /** A blank transaction id has nothing to track a Maya swap by: nothing is saved. */
    @Test
    fun aMayaSwapWithOnlyAnEmptyTransactionIdIsNotSaved() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(SwapProvider.MAYA), listOf(""))

            coVerify(exactly = 0) {
                fx.metadataRepository.markTxAsSwap(any())
            }
        }

    /** A NEAR swap is keyed by its own deposit address, so it needs no transaction id. */
    @Test
    fun aNearSwapIsSavedWithoutATransactionId() =
        runTest {
            val fx = Fixtures()

            fx.useCase(swapProposal(), emptyList())

            coVerify(exactly = 1) {
                fx.metadataRepository.markTxAsSwap(any())
            }
        }

    @Test
    fun aSaveThatThrowsDoesNotStopTheDeposit() =
        runTest {
            val fx = Fixtures()
            coEvery { fx.metadataRepository.markTxAsSwap(any()) } throws IllegalStateException("boom")

            fx.useCase(swapProposal(), listOf("tx1"))

            coVerify(exactly = 1) { fx.metadataRepository.markTxAsSwap(any()) }
        }

    @Test
    fun aSaveThatFailsDoesNotStopTheDeposit() =
        runTest {
            val fx = Fixtures()
            coEvery { fx.metadataRepository.markTxAsSwap(any()) } returns false

            fx.useCase(swapProposal(), listOf("tx1"))

            coVerify(exactly = 1) { fx.metadataRepository.markTxAsSwap(any()) }
        }

    @Test
    fun aSaveThatHangsIsWaitedForAtMostFiveSeconds() =
        runTest {
            val fx = Fixtures()
            coEvery { fx.metadataRepository.markTxAsSwap(any()) } coAnswers { awaitCancellation() }

            fx.useCase(swapProposal(), listOf("tx1"))

            assertEquals(5.seconds.inWholeMilliseconds, currentTime)
        }

    /** The save being cancelled on its own side is a failed save, not the cancellation of the send. */
    @Test
    fun aSaveCancelledOnItsOwnDoesNotStopTheDeposit() =
        runTest {
            val fx = Fixtures()
            coEvery { fx.metadataRepository.markTxAsSwap(any()) } throws CancellationException("save cancelled")

            fx.useCase(swapProposal(), listOf("tx1"))

            coVerify(exactly = 1) { fx.metadataRepository.markTxAsSwap(any()) }
        }

    @Test
    fun theCancellationOfTheCallerIsRethrown() =
        runTest {
            val fx = Fixtures()
            val proposal = swapProposal()
            var thrown: Throwable? = null
            coEvery { fx.metadataRepository.markTxAsSwap(any()) } coAnswers { awaitCancellation() }
            val job =
                launch {
                    thrown = runCatching { fx.useCase(proposal, listOf("tx1")) }.exceptionOrNull()
                }
            runCurrent()

            job.cancelAndJoin()

            assertIs<CancellationException>(thrown)
            assertEquals(0, currentTime)
        }

    private fun mayaParams() =
        MarkTxAsSwapParams(
            depositAddress = "deposit-address",
            provider = "maya",
            origin = origin,
            destination = destinationAsset,
            totalFees = Zatoshi(1000),
            totalFeesUsd = BigDecimal("0.5"),
            amountOutFormatted = BigDecimal("1.23"),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.PENDING,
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
                every { destinationAsset } returns this@PreprocessSwapTransactionUseCaseTest.destinationAsset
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
        val metadataRepository =
            mockk<MetadataRepository> {
                coEvery { markTxAsSwap(any()) } returns true
            }
        val useCase = PreprocessSwapTransactionUseCase(metadataRepository)
    }
}

private val DEADLINE = Instant.fromEpochSeconds(1_800_000_000)
