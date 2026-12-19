package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Polls the status of the persisted swap identified by its swap key. A backed-off swap ([isStatusPolledWithBackoff])
 * keeps polling through failed lookups and rereads its metadata before each one, so it never takes back an outcome
 * saved meanwhile ([SwapStatus.hasOutcome]); a swap no active source serves ([isTracked] false) is never polled.
 */
class GetSwapStatusUseCase(
    private val metadataRepository: MetadataRepository,
    private val swapRepository: SwapRepository,
    private val clock: Clock = Clock.System,
) {
    suspend operator fun invoke(swapKey: String) = observe(swapKey).first { !it.isLoading }

    /**
     * Asks once more for the status of [swapMetadata], a swap saved as expired, and saves the answer only when it
     * [SwapStatus.hasOutcome]; anything else, including a failed lookup, saves nothing and leaves it expired.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun recheckExpired(swapMetadata: TransactionSwapMetadata) {
        try {
            val result = swapRepository.checkSwapStatus(swapMetadata)
            if (result.status.hasOutcome) save(swapMetadata, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Twig.warn { "Expired swap ${swapMetadata.provider} could not be checked again: ${e.javaClass.simpleName}" }
        }
    }

    /** Whether the provider of [swapMetadata] is served by an active source, so its status can be checked. */
    fun isTracked(swapMetadata: TransactionSwapMetadata): Boolean =
        SwapProvider.from(swapMetadata.provider) in swapRepository.providers

    @Suppress("TooGenericExceptionCaught", "LoopWithTooManyJumpStatements")
    fun observe(swapKey: String): Flow<SwapQuoteStatusData> =
        channelFlow {
            val data = MutableStateFlow(SwapQuoteStatusData())

            launch {
                data.collect { send(it) }
            }

            launch {
                val expectedMetadata = metadataRepository.getSwapMetadata(swapKey)

                if (expectedMetadata == null) {
                    data.update {
                        it.copy(
                            isLoading = false,
                            error = IllegalStateException("No metadata for deposit addr")
                        )
                    }
                    return@launch
                }

                data.update { it.copy(metadata = expectedMetadata) }

                if (!isTracked(expectedMetadata)) {
                    data.update { it.copy(isLoading = false, savedStatus = expectedMetadata.status) }
                    return@launch
                }

                val isBackedOff = expectedMetadata.isStatusPolledWithBackoff
                var consecutiveErrors = 0
                var currentMetadata: TransactionSwapMetadata = expectedMetadata
                while (true) {
                    try {
                        val result = swapRepository.checkSwapStatus(currentMetadata)
                        save(currentMetadata, result)
                        data.update {
                            it.copy(
                                status = result,
                                isLoading = false,
                                error = null
                            )
                        }
                        consecutiveErrors = 0
                        if (result.status.isTerminal) {
                            break
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        data.update { it.copy(isLoading = false, error = e) }
                        if (!isBackedOff) break
                        consecutiveErrors++
                    }
                    delay(
                        if (isBackedOff) {
                            backedOffDelay(expectedMetadata, consecutiveErrors)
                        } else {
                            POLL_INTERVAL_SECONDS.seconds
                        }
                    )
                    currentMetadata = metadataRepository.getSwapMetadata(swapKey) ?: currentMetadata
                }
            }

            awaitClose()
        }

    private fun save(swapMetadata: TransactionSwapMetadata, result: SwapQuoteStatus) =
        metadataRepository.updateSwap(
            swapKey = swapMetadata.swapKey,
            amountOutFormatted = result.amountOutFormatted,
            status = result.status,
            mode = result.mode,
            origin = result.originAsset,
            destination = result.destinationAsset,
            refundedAmountFormatted = result.refundedFormatted,
        )

    private fun backedOffDelay(swapMetadata: TransactionSwapMetadata, consecutiveErrors: Int): Duration =
        maxOf(
            POLL_INTERVAL_SECONDS.seconds,
            swapMetadata.backedOffStatusPollInterval(clock),
            statusErrorRetryDelay(POLL_INTERVAL_SECONDS.seconds, consecutiveErrors)
        )
}

/** How often the transaction detail asks a swap's status again; see [GetSwapStatusUseCase]. */
private const val POLL_INTERVAL_SECONDS = 30

/**
 * @param metadata the persisted swap the status belongs to, once it was found: it names the provider and the
 * [TransactionSwapMetadata.swapKey] the swap is looked up by again, e.g. for a support request.
 * @param savedStatus the saved status of a swap that is never looked up (see [GetSwapStatusUseCase.isTracked]),
 * null for every other swap.
 */
data class SwapQuoteStatusData(
    val status: SwapQuoteStatus? = null,
    val isLoading: Boolean = true,
    val error: Exception? = null,
    val metadata: TransactionSwapMetadata? = null,
    val savedStatus: SwapStatus? = null,
) {
    val originAsset = status?.originAsset
    val destinationAsset = status?.destinationAsset

    /** The status to show: the looked-up one, else the [savedStatus] of a swap that is never looked up. */
    val swapStatus: SwapStatus? = status?.status ?: savedStatus
}
