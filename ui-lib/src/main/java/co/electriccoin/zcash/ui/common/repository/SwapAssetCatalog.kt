package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.crash.android.GlobalCrashReporter
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The supported-asset catalog of one swap provider: loaded by [loadTokens], kept in [assets], refreshed every
 * [refreshInterval] while a periodic refresh is requested, and hydrated from (and persisted to) the provider's
 * own [swapAssetCacheProvider]. A swap repository holds one catalog per provider it quotes.
 *
 * @param scope the scope the refresh jobs run on, read whenever one starts so a repository's test seam replacing its
 * scope after construction also applies here.
 * @param refreshInterval the pause between two periodic refreshes, [ASSET_REFRESH_INTERVAL_SECONDS] unless the
 * provider's API asks for less frequent calls.
 */
internal class SwapAssetCatalog(
    private val loadTokens: suspend () -> List<SwapAsset>,
    private val swapAssetCacheProvider: SwapAssetCacheProvider,
    private val scope: () -> CoroutineScope,
    private val refreshInterval: Duration = ASSET_REFRESH_INTERVAL_SECONDS.seconds,
) {
    private val mutableAssets = MutableStateFlow(SwapAssetsData())

    val assets: StateFlow<SwapAssetsData> = mutableAssets.asStateFlow()

    private var refreshSession: AssetsRefreshSession? = null

    fun requestRefresh() {
        getOrStartRefreshSession(keepRefreshing = true)
    }

    suspend fun requestRefreshOnce() {
        while (true) {
            val session = getOrStartRefreshSession(keepRefreshing = false)
            session.firstRefresh.join()
            if (!session.firstRefresh.isCancelled) return
        }
    }

    /**
     * Both public refresh entry points share this job. Besides avoiding duplicate catalog calls,
     * hydrating here ensures an on-demand refresh can expose cached metadata just like navigation.
     *
     * A completed first refresh means the periodic job is sleeping, so a user-driven refresh cancels it and fetches
     * immediately instead of waiting for the next tick. The launched job may be cancelled before its body is
     * dispatched, so its cleanup runs on completion rather than in a finally block inside the coroutine.
     */
    private fun getOrStartRefreshSession(keepRefreshing: Boolean): AssetsRefreshSession =
        synchronized(this) {
            val activeSession = refreshSession?.takeIf { it.job?.isActive == true }
            if (activeSession != null && !activeSession.firstRefresh.isCompleted) {
                activeSession.keepRefreshing = activeSession.keepRefreshing || keepRefreshing
                return@synchronized activeSession
            }

            val shouldKeepRefreshing = keepRefreshing || activeSession?.keepRefreshing == true
            activeSession?.job?.cancel()

            AssetsRefreshSession(keepRefreshing = shouldKeepRefreshing).also { session ->
                refreshSession = session
                val job =
                    scope()
                        .launch {
                            hydrateFromCache()
                            do {
                                refresh()
                                session.firstRefresh.complete(Unit)
                                val continueRefreshing =
                                    synchronized(this@SwapAssetCatalog) {
                                        if (refreshSession === session && session.keepRefreshing) {
                                            true
                                        } else {
                                            if (refreshSession === session) refreshSession = null
                                            false
                                        }
                                    }
                                if (!continueRefreshing) break
                                delay(refreshInterval)
                            } while (true)
                        }.also { launchedJob ->
                            launchedJob.invokeOnCompletion {
                                if (!session.firstRefresh.isCompleted) session.firstRefresh.cancel()
                            }
                        }
                session.job = job
            }
        }

    private class AssetsRefreshSession(
        val firstRefresh: CompletableDeferred<Unit> = CompletableDeferred(),
        var keepRefreshing: Boolean,
        var job: Job? = null,
    )

    /**
     * Only assets the live path can actually offer are persisted: prices themselves are stripped by the cache
     * provider, but a cached selection then still exists in the next live catalog instead of becoming a permanently
     * disabled orphan. Cached metadata deliberately has no prices, so a failure keeps its error unless live prices
     * are shown; without it the CTA would be disabled with loading stopped and no way for the user to retry.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun refresh() {
        fun filterSwapAssets(assets: List<SwapAsset>) =
            assets.filterNot {
                val usdPrice = it.usdPrice
                it.isZCashAsset || usdPrice == null || usdPrice == BigDecimal.ZERO
            }

        mutableAssets.update { it.copy(isLoading = true, error = null) }
        try {
            val tokens = loadTokens()
            val filtered = filterSwapAssets(tokens)
            val zecAsset = tokens.find { asset -> asset.isZCashAsset }
            try {
                swapAssetCacheProvider.store(tokens.filter { it.isZCashAsset || it in filtered })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GlobalCrashReporter.reportCaughtException(e)
            }
            mutableAssets.update {
                it.copy(
                    data = filtered,
                    zecAsset = zecAsset,
                    error = null,
                    isLoading = false
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableAssets.update { assets ->
                assets.copy(
                    isLoading = false,
                    error = e.takeUnless { assets.hasUsableLivePrices }
                )
            }
        }
    }

    private suspend fun hydrateFromCache() {
        if (assets.value.data != null) return
        val cachedAssets = swapAssetCacheProvider.get()
        if (cachedAssets.isEmpty()) return
        mutableAssets.update {
            it.copy(
                data = cachedAssets.filterNot(SwapAsset::isZCashAsset),
                zecAsset = cachedAssets.find(SwapAsset::isZCashAsset),
                error = null,
                isLoading = true,
            )
        }
    }

    /**
     * The supported-token list a status lookup needs to map asset ids back to [SwapAsset]s. Uses the already-loaded
     * [assets] when present, otherwise refreshes once on demand. The ZEC asset (kept separately in
     * [SwapAssetsData.zecAsset], filtered out of [SwapAssetsData.data]) is appended so both sides of a swap resolve.
     */
    suspend fun supportedTokensForStatus(): List<SwapAsset> {
        val loaded = assets.value
        if (loaded.data != null && loaded.zecAsset != null) {
            return loaded.data + loaded.zecAsset
        }
        requestRefreshOnce()
        val refreshed = assets.firstOrNull { !it.isLoading }
        if (refreshed?.data != null && refreshed.zecAsset != null) {
            return refreshed.data + refreshed.zecAsset
        }
        refreshed?.error?.let { throw it }
        throw SwapAssetsUnavailableException()
    }

    /** Stops refreshing; loaded data is kept, an empty catalog is reset. */
    fun clear() {
        synchronized(this) {
            refreshSession?.job?.cancel()
            refreshSession = null
        }
        mutableAssets.update {
            if (it.data == null) SwapAssetsData() else it.copy(isLoading = false, error = null)
        }
    }
}

/** The default pause between two periodic catalog refreshes, NEAR's. */
private const val ASSET_REFRESH_INTERVAL_SECONDS = 30
