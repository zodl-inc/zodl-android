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
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Keeps the status of the swaps the activity list shows up to date: a displayed swap that is not terminal is
 * polled until it is.
 *
 * Expired is terminal, but a provider with a memo deposit reports a swap as expired only because its deposit was
 * not seen before the quote expired, and may still complete or refund it later. Such an expired swap is therefore
 * asked once more per app session when it is displayed, whatever its backoff, as iOS does: the session's check is
 * used up once it has run for the selected account, so a check still queued or running when the account changes is
 * asked again once the swap is displayed again, while a failed lookup is not retried before the next app start; the
 * checks are paced [SWAP_PACE_MIN_MS]..[SWAP_PACE_MAX_MS] apart, and only an answer reporting an outcome is saved
 * ([GetSwapStatusUseCase.recheckExpired]), so a late swap is corrected in the list without opening its detail.
 * An expired NEAR swap is never asked again.
 *
 * A NEAR swap is checked at most every [NEAR_POLL_INTERVAL_SECONDS], the pipeline waiting out the rest of it. A swap
 * polled with a backoff ([isStatusPolledWithBackoff], every SwapKit-routed provider) is checked at most every
 * [backedOffStatusPollInterval], and one that is not due yet is set aside until it is rather than holding up the
 * pipeline, so its longer pause never delays another swap. A failed lookup leaves the swap non-terminal, so it is
 * retried at the same cadence. A swap of a provider no active source serves ([GetSwapStatusUseCase.isTracked]
 * false) is never queued and keeps its saved status.
 *
 * @param clock the time the cadence is measured by.
 * @param scope the scope the pipeline runs on.
 */
class UpdateSwapActivityMetadataUseCase(
    accountDataSource: AccountDataSource,
    private val metadataRepository: MetadataRepository,
    private val getSwapStatus: GetSwapStatusUseCase,
    private val clock: Clock = Clock.System,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
) {
    private val pipeline = Channel<Request>()

    private val pipelineCache = linkedSetOf<Request>()

    private val pipelineSemaphore = Mutex()

    private val pipelineCacheSemaphore = Mutex()

    private var pipelineJob: Job? = null

    /**
     * The swap keys of the expired swaps checked again in this app session, marked once the check has run, in memory
     * only, so the next process start asks again; guarded by [pipelineCacheSemaphore].
     */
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
            if (!getSwapStatus.isTracked(swap)) return@launch
            val swapKey = swap.swapKey

            val request =
                pipelineCacheSemaphore.withLock {
                    val isExpiredRecheck = swap.isExpiredRecheckDue() && swapKey !in recheckedExpiredSwapKeys
                    if (swap.status.isTerminal && !isExpiredRecheck) return@launch
                    val found = pipelineCache.find { it.swapKey == swapKey }?.also { it.close() }
                    Request(
                        swapKey = swapKey,
                        timestamp = found?.timestamp.takeUnless { isExpiredRecheck },
                        pollInterval = swap.pollInterval(),
                        isBackedOff = swap.isStatusPolledWithBackoff,
                        isExpiredRecheck = isExpiredRecheck,
                    )
                }
            Twig.debug { "Activities: queue $swapKey" }
            pipeline.send(request)
        }
    }

    private fun TransactionSwapMetadata.isExpiredRecheckDue(): Boolean =
        status == SwapStatus.EXPIRED && SwapProvider.from(provider).isDepositAddressShared

    private fun TransactionSwapMetadata.pollInterval(): Duration =
        if (isStatusPolledWithBackoff) backedOffStatusPollInterval(clock) else NEAR_POLL_INTERVAL_SECONDS.seconds

    private suspend fun killPipeline() {
        pipelineJob?.cancel()
        pipelineJob = null
        pipelineCacheSemaphore.withLock { pipelineCache.clear() }
    }

    private fun startPipeline() {
        pipelineJob =
            scope.launch {
                for (item in pipeline) {
                    pipelineSemaphore.withLock {
                        val swapKey = item.swapKey
                        if (item.timestamp != null) {
                            val timeSinceLastAttempt = clock.now() - item.timestamp
                            if (timeSinceLastAttempt < item.pollInterval) {
                                val remaining =
                                    (item.pollInterval - timeSinceLastAttempt).coerceAtMost(item.pollInterval)
                                if (item.isBackedOff) {
                                    Twig.debug { "Activities: setting $swapKey aside for $remaining" }
                                    setAside(item, remaining)
                                    return@withLock
                                }
                                Twig.debug { "Activities: delaying for $remaining" }
                                delay(remaining)
                            }
                        }

                        val swapMetadata = metadataRepository.getSwapMetadata(swapKey)
                        if (item.isExpiredRecheck && swapMetadata?.status == SwapStatus.EXPIRED) {
                            val isDue = pipelineCacheSemaphore.withLock { swapKey !in recheckedExpiredSwapKeys }
                            if (isDue) {
                                Twig.debug { "Activities: checking expired $swapKey again" }
                                getSwapStatus.recheckExpired(swapMetadata)
                                pipelineCacheSemaphore.withLock { recheckedExpiredSwapKeys += swapKey }
                            }
                            pipelineCacheSemaphore.withLock { item.close() }
                            if (isDue) paceBetweenSwaps()
                        } else if (swapMetadata != null && !swapMetadata.status.isTerminal) {
                            Twig.debug { "Activities: consuming $swapKey" }
                            val apiRequestTimestamp = clock.now()
                            val quoteStatus = getSwapStatus(swapKey)
                            pipelineCacheSemaphore.withLock { item.close() }
                            if (quoteStatus.status?.status?.isTerminal != true) {
                                val nextSwapKey =
                                    pipelineCacheSemaphore.withLock {
                                        pipelineCache.lastOrNull { !it.isSetAside }?.swapKey
                                    }
                                when (nextSwapKey) {
                                    null,
                                    swapKey -> {
                                        requeue(swapKey, swapMetadata, apiRequestTimestamp)
                                        Twig.debug { "Activities: delaying 5..15 seconds" }
                                        delay((SAME_SWAP_PACE_MIN_SECONDS..SAME_SWAP_PACE_MAX_SECONDS).random().seconds)
                                    }

                                    else -> {
                                        requeue(swapKey, swapMetadata, apiRequestTimestamp)
                                        Twig.debug { "Activities: delaying 0.5..1.5 seconds" }
                                        paceBetweenSwaps()
                                    }
                                }
                            }
                        } else {
                            pipelineCacheSemaphore.withLock { item.close() }
                        }
                    }
                    yield()
                }
            }
    }

    private suspend fun paceBetweenSwaps() = delay((SWAP_PACE_MIN_MS..SWAP_PACE_MAX_MS).random().milliseconds)

    private fun requeue(
        swapKey: String,
        swapMetadata: TransactionSwapMetadata,
        timestamp: Instant
    ) {
        scope.launch {
            Twig.debug { "Activities: requeue $swapKey" }
            pipeline.send(
                pipelineCacheSemaphore.withLock {
                    Request(
                        swapKey = swapKey,
                        timestamp = timestamp,
                        pollInterval = swapMetadata.pollInterval(),
                        isBackedOff = swapMetadata.isStatusPolledWithBackoff,
                    )
                }
            )
        }
    }

    /**
     * Sends [item] to the pipeline again once [after] has passed, unless a newer request of its swap replaced it in
     * the meantime (or the pipeline was restarted), which then carries the swap on.
     */
    private fun setAside(item: Request, after: Duration) {
        item.isSetAside = true
        scope.launch {
            delay(after)
            val isCurrent =
                pipelineCacheSemaphore.withLock {
                    (item in pipelineCache).also { if (it) item.isSetAside = false }
                }
            if (isCurrent) pipeline.send(item)
        }
    }

    /**
     * @param pollInterval the shortest time between two checks of the swap.
     * @param isBackedOff whether a check not due yet is set aside rather than waited for in the pipeline.
     * @param isExpiredRecheck whether this is the one session check of an expired swap.
     * @property isSetAside whether the request waits outside the pipeline until it is due (see [setAside]); the
     * pipeline's requeue pause ignores such a request when it looks for another swap waiting in it.
     */
    private inner class Request(
        val swapKey: String,
        val timestamp: Instant?,
        val pollInterval: Duration,
        val isBackedOff: Boolean,
        val isExpiredRecheck: Boolean = false,
    ) : AutoCloseable {
        @Volatile
        var isSetAside: Boolean = false

        init {
            val found = pipelineCache.find { it.swapKey == swapKey }
            if (found != null) pipelineCache.remove(found)
            pipelineCache.add(this)
        }

        override fun close() {
            pipelineCache.remove(this)
        }
    }
}

/**
 * The pause between two swaps the pipeline checks in turn, the session's check of an expired swap included, so a
 * list of many swaps does not send their status calls back to back into the gateway's rate limit.
 */
private const val SWAP_PACE_MIN_MS = 500L

private const val SWAP_PACE_MAX_MS = 1500L

/** The pause before the only swap the pipeline holds is checked again. */
private const val SAME_SWAP_PACE_MIN_SECONDS = 5

private const val SAME_SWAP_PACE_MAX_SECONDS = 15

/** The shortest time between two checks of a NEAR swap. */
private const val NEAR_POLL_INTERVAL_SECONDS = 15
