package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * Polls the status of the persisted swap identified by `swapKey`: its
 * [co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata.swapKey], which is the deposit address of a
 * NEAR swap and the deposit transaction id of a swap to a shared deposit address.
 */
class GetSwapStatusUseCase(
    private val metadataRepository: MetadataRepository,
    private val swapRepository: SwapRepository,
) {
    suspend operator fun invoke(swapKey: String) = observe(swapKey).first { !it.isLoading }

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

                while (true) {
                    try {
                        val result = swapRepository.checkSwapStatus(expectedMetadata)
                        metadataRepository.updateSwap(
                            swapKey = expectedMetadata.swapKey,
                            amountOutFormatted = result.amountOutFormatted,
                            status = result.status,
                            mode = result.mode,
                            origin = result.originAsset,
                            destination = result.destinationAsset
                        )
                        data.update {
                            it.copy(
                                status = result,
                                isLoading = false,
                                error = null
                            )
                        }
                        if (result.status.isTerminal) {
                            break
                        }
                    } catch (e: Exception) {
                        data.update { it.copy(isLoading = false, error = e) }
                        break
                    }
                    delay(30.seconds)
                }
            }

            awaitClose()
        }
}

/**
 * @param metadata the persisted swap the status belongs to, once it was found: it names the provider and the
 * [TransactionSwapMetadata.swapKey] the swap is looked up by again, e.g. for a support request.
 */
data class SwapQuoteStatusData(
    val status: SwapQuoteStatus? = null,
    val isLoading: Boolean = true,
    val error: Exception? = null,
    val metadata: TransactionSwapMetadata? = null,
) {
    val originAsset = status?.originAsset
    val destinationAsset = status?.destinationAsset
}
