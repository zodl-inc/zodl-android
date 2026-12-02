package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsUnavailableException
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes

/**
 * [GetSwapStatusUseCase.invoke] emits the first non-loading [SwapQuoteStatusData]: it looks up the
 * stored metadata for the swap key and — when present — hands it to
 * [SwapRepository.checkSwapStatus] (which validates the returned assets against it), then persists the
 * latest status to metadata and surfaces it. A missing metadata entry or a status-lookup failure is
 * surfaced as an error state with metadata left untouched, and a swap of a provider no active source serves is
 * not looked up at all. The stored-metadata/returned-asset mismatch
 * itself is covered by `SwapRepositoryImplTest`.
 */
class GetSwapStatusUseCaseTest {
    private val btc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val zec = SwapAssetTestFixture.zecAsset()

    @Test
    fun emitsStatusAndPersistsMetadataOnSuccess() =
        runTest {
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("deposit") } returns
                        mockk<TransactionSwapMetadata> {
                            every { swapKey } returns "deposit"
                            every { provider } returns "near"
                        }
                }
            val status = swapStatusResult()
            val swapRepository =
                mockk<SwapRepository> {
                    every { providers } returns SwapProvider.entries
                    coEvery { checkSwapStatus(any()) } returns status
                }

            val result = GetSwapStatusUseCase(metadataRepository, swapRepository).invoke("deposit")

            assertFalse(result.isLoading)
            assertNull(result.error)
            assertEquals(status, result.status)
            assertNull(result.savedStatus)
            assertEquals(SwapStatus.SUCCESS, result.swapStatus)
            verify(exactly = 1) {
                metadataRepository.updateSwap(
                    swapKey = "deposit",
                    amountOutFormatted = BigDecimal("1.23"),
                    status = SwapStatus.SUCCESS,
                    mode = SwapMode.EXACT_INPUT,
                    origin = btc,
                    destination = zec,
                    refundedAmountFormatted = null
                )
            }
        }

    /** A refunded swap saves its refunded amount with the refunded status, so a later answer cannot lose it. */
    @Test
    fun aRefundedSwapPersistsItsRefundedAmount() =
        runTest {
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("deposit") } returns
                        mockk<TransactionSwapMetadata> {
                            every { swapKey } returns "deposit"
                            every { provider } returns "near"
                        }
                }
            val status = swapStatusResult(swapStatus = SwapStatus.REFUNDED, refunded = BigDecimal("0.0987"))
            val swapRepository =
                mockk<SwapRepository> {
                    every { providers } returns SwapProvider.entries
                    coEvery { checkSwapStatus(any()) } returns status
                }

            GetSwapStatusUseCase(metadataRepository, swapRepository).invoke("deposit")

            verify(exactly = 1) {
                metadataRepository.updateSwap(
                    swapKey = "deposit",
                    amountOutFormatted = BigDecimal("1.23"),
                    status = SwapStatus.REFUNDED,
                    mode = SwapMode.EXACT_INPUT,
                    origin = btc,
                    destination = zec,
                    refundedAmountFormatted = BigDecimal("0.0987")
                )
            }
        }

    /**
     * A swap to a shared deposit address is looked up and updated by its deposit transaction id, never by the
     * shared address, so the status of one swap cannot overwrite another swap to the same address.
     */
    @Test
    fun aSwapToASharedDepositAddressIsUpdatedByItsTransactionId() =
        runTest {
            val metadata =
                mockk<TransactionSwapMetadata> {
                    every { swapKey } returns "deposittxid"
                    every { depositAddress } returns "u1sharedvault"
                    every { provider } returns "maya"
                    every { lastUpdated } returns Instant.now()
                }
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("deposittxid") } returns metadata
                }
            val status = swapStatusResult(origin = zec, destination = btc)
            val swapRepository =
                mockk<SwapRepository> {
                    every { providers } returns SwapProvider.entries
                    coEvery { checkSwapStatus(metadata) } returns status
                }

            GetSwapStatusUseCase(metadataRepository, swapRepository).invoke("deposittxid")

            verify(exactly = 1) {
                metadataRepository.updateSwap(
                    swapKey = "deposittxid",
                    amountOutFormatted = BigDecimal("1.23"),
                    status = SwapStatus.SUCCESS,
                    mode = SwapMode.EXACT_INPUT,
                    origin = zec,
                    destination = btc,
                    refundedAmountFormatted = null
                )
            }
        }

    @Test
    fun surfacesErrorAndSkipsMetadataWhenStatusLookupFails() =
        runTest {
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("deposit") } returns
                        mockk<TransactionSwapMetadata> { every { provider } returns "near" }
                }
            val failure = SwapAssetsUnavailableException()
            val swapRepository =
                mockk<SwapRepository> {
                    every { providers } returns SwapProvider.entries
                    coEvery { checkSwapStatus(any()) } throws failure
                }

            val result = GetSwapStatusUseCase(metadataRepository, swapRepository).invoke("deposit")

            assertFalse(result.isLoading)
            assertEquals(failure, result.error)
            assertNull(result.status)
            assertNull(result.swapStatus)
            verify(exactly = 0) { metadataRepository.updateSwap(any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun surfacesErrorAndSkipsStatusLookupWhenNoStoredMetadata() =
        runTest {
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("deposit") } returns null
                }
            val swapRepository = mockk<SwapRepository>()

            val result = GetSwapStatusUseCase(metadataRepository, swapRepository).invoke("deposit")

            assertFalse(result.isLoading)
            assertIs<IllegalStateException>(result.error)
            assertNull(result.status)
            coVerify(exactly = 0) { swapRepository.checkSwapStatus(any()) }
            verify(exactly = 0) { metadataRepository.updateSwap(any(), any(), any(), any(), any(), any(), any()) }
        }

    /**
     * A record of a provider no active source serves, such as one left by a provider that is switched off, is never
     * looked up: its metadata is emitted with its saved status to show, no looked-up status and no error, so the
     * detail shows the saved status rather than a status that keeps loading, and the record keeps it.
     */
    @Test
    fun aSwapOfAProviderNoSourceServesIsNotLookedUp() =
        runTest {
            val metadata =
                mockk<TransactionSwapMetadata> {
                    every { swapKey } returns "flashnettx"
                    every { provider } returns "flashnet"
                    every { status } returns SwapStatus.SUCCESS
                }
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("flashnettx") } returns metadata
                }
            val swapRepository =
                mockk<SwapRepository> { every { providers } returns listOf(SwapProvider.NEAR, SwapProvider.MAYA) }
            val useCase = GetSwapStatusUseCase(metadataRepository, swapRepository)

            val result = useCase.invoke("flashnettx")

            assertFalse(useCase.isTracked(metadata))
            assertFalse(result.isLoading)
            assertNull(result.error)
            assertNull(result.status)
            assertEquals(SwapStatus.SUCCESS, result.savedStatus)
            assertEquals(SwapStatus.SUCCESS, result.swapStatus)
            assertEquals(metadata, result.metadata)
            coVerify(exactly = 0) { swapRepository.checkSwapStatus(any()) }
            verify(exactly = 0) { metadataRepository.updateSwap(any(), any(), any(), any(), any(), any(), any()) }
        }

    /**
     * An expired Maya swap asked again, which Maya completed, refunded or failed after its deadline: the late
     * outcome is saved, so Activity and the detail show it.
     */
    @Test
    fun aLateOutcomeOfAnExpiredSwapIsSaved() =
        runTest {
            for (outcome in listOf(SwapStatus.SUCCESS, SwapStatus.REFUNDED, SwapStatus.FAILED)) {
                val metadataRepository = mockk<MetadataRepository>(relaxed = true)
                val swapRepository =
                    mockk<SwapRepository> {
                        coEvery { checkSwapStatus(any()) } returns swapStatusResult(swapStatus = outcome)
                    }

                val saved = GetSwapStatusUseCase(metadataRepository, swapRepository).recheckExpired(expiredMayaSwap())

                assertEquals(outcome, saved)
                verify(exactly = 1) {
                    metadataRepository.updateSwap(
                        swapKey = "mayatx",
                        amountOutFormatted = BigDecimal("1.23"),
                        status = outcome,
                        mode = SwapMode.EXACT_INPUT,
                        origin = btc,
                        destination = zec,
                        refundedAmountFormatted = null
                    )
                }
            }
        }

    /** An answer that is not an outcome, or a failed lookup, saves nothing: the swap stays expired. */
    @Test
    fun anExpiredSwapStillWithoutAnOutcomeIsLeftExpired() =
        runTest {
            val metadataRepository = mockk<MetadataRepository>(relaxed = true)
            val swapRepository =
                mockk<SwapRepository> {
                    coEvery { checkSwapStatus(any()) } returns swapStatusResult(swapStatus = SwapStatus.PROCESSING)
                }
            val useCase = GetSwapStatusUseCase(metadataRepository, swapRepository)

            assertNull(useCase.recheckExpired(expiredMayaSwap()))
            coEvery { swapRepository.checkSwapStatus(any()) } throws IllegalStateException("offline")
            assertNull(useCase.recheckExpired(expiredMayaSwap()))

            verify(exactly = 0) { metadataRepository.updateSwap(any(), any(), any(), any(), any(), any(), any()) }
        }

    /** The session's check of an expired swap saves only a real outcome: no status without one is ever saved. */
    @Test
    fun aRecheckSavesNoStatusWithoutAnOutcome() =
        runTest {
            SwapStatus.entries.filterNot { it.hasOutcome }.forEach { answered ->
                val metadataRepository = mockk<MetadataRepository>(relaxed = true)
                val swapRepository =
                    mockk<SwapRepository> {
                        coEvery { checkSwapStatus(any()) } returns swapStatusResult(swapStatus = answered)
                    }

                assertNull(GetSwapStatusUseCase(metadataRepository, swapRepository).recheckExpired(expiredMayaSwap()))

                verify(exactly = 0) {
                    metadataRepository.updateSwap(any(), any(), any(), any(), any(), any(), any())
                }
            }
        }

    /**
     * Two pollers of one swap: while the detail screen polls a pending swap, the activity list saves its outcome.
     * The detail screen's next lookup starts from the saved outcome, so an answer without one (an unindexed hash)
     * keeps it instead of polling the swap as pending again.
     */
    @Test
    fun theNextLookupStartsFromAnOutcomeAnotherPollerSaved() =
        runTest {
            val pending = nearSwap(SwapStatus.PENDING)
            val completed = nearSwap(SwapStatus.SUCCESS)
            val metadataRepository =
                mockk<MetadataRepository>(relaxed = true) {
                    coEvery { getSwapMetadata("deposit") } returnsMany listOf(pending, completed)
                }
            val swapRepository =
                mockk<SwapRepository> {
                    every { providers } returns SwapProvider.entries
                    coEvery { checkSwapStatus(pending) } returns swapStatusResult(swapStatus = SwapStatus.PENDING)
                    coEvery { checkSwapStatus(completed) } returns swapStatusResult(swapStatus = SwapStatus.SUCCESS)
                }

            val result =
                withTimeout(10.minutes) {
                    GetSwapStatusUseCase(metadataRepository, swapRepository)
                        .observe("deposit")
                        .first { it.swapStatus == SwapStatus.SUCCESS }
                }

            assertEquals(SwapStatus.SUCCESS, result.swapStatus)
            coVerify(exactly = 1) { swapRepository.checkSwapStatus(completed) }
        }

    private fun nearSwap(swapStatus: SwapStatus): TransactionSwapMetadata =
        mockk {
            every { swapKey } returns "deposit"
            every { provider } returns "near"
            every { status } returns swapStatus
        }

    private fun expiredMayaSwap(): TransactionSwapMetadata =
        mockk {
            every { swapKey } returns "mayatx"
            every { provider } returns "maya"
            every { status } returns SwapStatus.EXPIRED
        }

    private fun swapStatusResult(
        origin: SwapAsset = btc,
        destination: SwapAsset = zec,
        swapStatus: SwapStatus = SwapStatus.SUCCESS,
        refunded: BigDecimal? = null,
    ): SwapQuoteStatus =
        mockk {
            every { originAsset } returns origin
            every { destinationAsset } returns destination
            every { status } returns swapStatus
            every { amountOutFormatted } returns BigDecimal("1.23")
            every { mode } returns SwapMode.EXACT_INPUT
            every { refundedFormatted } returns refunded
        }
}
