package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.time.Duration
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Keeps the status of the swaps the activity list shows up to date: a displayed swap that is not terminal is
 * polled until it is.
 *
 * Expired is terminal, but a provider with a memo deposit reports a swap as expired only because its deposit was
 * not seen before the quote expired, and may still execute it later. Such an expired swap is therefore checked
 * once more per app session when it is displayed, while it expired less than [EXPIRED_RECHECK_WINDOW] ago: one
 * status request per recent record and session, so a late swap is corrected in the list without opening its
 * detail, and older records cost nothing.
 */
class UpdateSwapActivityMetadataUseCase(
    accountDataSource: AccountDataSource,
    private val metadataRepository: MetadataRepository,
    private val getSwapStatus: GetSwapStatusUseCase
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val pipeline = Channel<Request>()

    private val pipelineCache = linkedSetOf<Request>()

    private val pipelineSemaphore = Mutex()

    private val pipelineCacheSemaphore = Mutex()

    private var pipelineJob: Job? = null

    /** The swap keys of the expired swaps checked again in this app session; guarded by [pipelineCacheSemaphore]. */
    private val recheckedExpiredSwapKeys = mutableSetOf<String>()

    init {
        accountDataSource.selectedAccount
            .map { it?.sdkAccount?.accountUuid }
            .distinctUntilChanged()
            .onEach {
                killPipeline()
                if (it != null) startPipeline()
            }.launchIn(scope)
    }

    operator fun invoke(activity: ActivityData) {
        scope.launch {
            val swap =
                when (activity) {
                    is ActivityData.BySwap -> activity.swap
                    is ActivityData.ByTransaction -> activity.metadata.swapMetadata
                } ?: return@launch
            val swapKey = swap.swapKey

            val request =
                pipelineCacheSemaphore.withLock {
                    val isExpiredRecheck = swap.isExpiredRecheckDue() && recheckedExpiredSwapKeys.add(swapKey)
                    if (swap.status.isTerminal && !isExpiredRecheck) return@launch
                    val found = pipelineCache.find { it.swapKey == swapKey }?.also { it.close() }
                    Request(
                        swapKey = swapKey,
                        timestamp = found?.timestamp,
                        isExpiredRecheck = isExpiredRecheck,
                    )
                }
            Twig.debug { "Activities: queue $swapKey" }
            pipeline.send(request)
        }
    }

    private fun TransactionSwapMetadata.isExpiredRecheckDue(): Boolean =
        status == SwapStatus.EXPIRED &&
            SwapProvider.from(provider).isDepositAddressShared &&
            Duration.between(deadline ?: lastUpdated, java.time.Instant.now()) < EXPIRED_RECHECK_WINDOW

    private fun killPipeline() {
        pipelineJob?.cancel()
        pipelineJob = null
        pipelineCache.clear()
    }

    @Suppress("MagicNumber")
    private fun startPipeline() {
        pipelineJob =
            scope.launch {
                for (item in pipeline) {
                    pipelineSemaphore.withLock {
                        val swapKey = item.swapKey
                        if (item.timestamp != null) {
                            val timeSinceLastAttempt = Clock.System.now() - item.timestamp
                            if (timeSinceLastAttempt < 15.seconds) {
                                Twig.debug { "Activities: delaying for ${15.seconds - timeSinceLastAttempt}" }
                                delay(15.seconds - timeSinceLastAttempt)
                            }
                        }

                        val swapMetadata = metadataRepository.getSwapMetadata(swapKey)
                        val isDue =
                            when {
                                swapMetadata == null -> false
                                !swapMetadata.status.isTerminal -> true
                                else -> item.isExpiredRecheck && swapMetadata.status == SwapStatus.EXPIRED
                            }
                        if (isDue) {
                            Twig.debug { "Activities: consuming $swapKey" }
                            val apiRequestTimestamp = Clock.System.now()
                            val quoteStatus = getSwapStatus(swapKey)
                            pipelineCacheSemaphore.withLock { item.close() }
                            if (quoteStatus.status?.status?.isTerminal != true) {
                                when (pipelineCache.lastOrNull()?.swapKey) {
                                    null,
                                    swapKey -> {
                                        requeue(swapKey, apiRequestTimestamp)
                                        Twig.debug { "Activities: delaying 5..15 seconds" }
                                        delay((5..15).random().seconds)
                                    }

                                    else -> {
                                        requeue(swapKey, apiRequestTimestamp)
                                        Twig.debug { "Activities: delaying 0.5..1.5 seconds" }
                                        delay((500..1500).random().milliseconds)
                                    }
                                }
                            }
                        }
                    }
                    yield()
                }
            }
    }

    private fun requeue(swapKey: String, timestamp: Instant) {
        scope.launch {
            Twig.debug { "Activities: requeue $swapKey" }
            pipeline.send(
                pipelineCacheSemaphore.withLock {
                    Request(
                        swapKey = swapKey,
                        timestamp = timestamp
                    )
                }
            )
        }
    }

    /** @param isExpiredRecheck whether this is the one session check of an expired swap. */
    private inner class Request(
        val swapKey: String,
        val timestamp: Instant?,
        val isExpiredRecheck: Boolean = false,
    ) : AutoCloseable {
        init {
            val found = pipelineCache.find { it.swapKey == swapKey }
            if (found != null) pipelineCache.remove(found)
            pipelineCache.add(this)
        }

        override fun close() {
            pipelineCache.remove(this)
        }
    }

    private companion object {
        val EXPIRED_RECHECK_WINDOW: Duration = Duration.ofHours(24)
    }
}
