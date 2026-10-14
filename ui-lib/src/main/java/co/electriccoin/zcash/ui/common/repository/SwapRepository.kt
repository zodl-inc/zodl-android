package co.electriccoin.zcash.ui.common.repository

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.crash.android.GlobalCrashReporter
import co.electriccoin.zcash.ui.common.datasource.AFFILIATE_ADDRESS
import co.electriccoin.zcash.ui.common.datasource.AssetNotFoundException
import co.electriccoin.zcash.ui.common.datasource.SwapDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.model.near.requireMatchingAsset
import co.electriccoin.zcash.ui.common.model.near.requireQuoteMatchesUserAmount
import co.electriccoin.zcash.ui.common.model.swapQuoteMismatchSignal
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

/**
 * The wallet's own ZEC address of a quote request to the given provider: the refund address of a swap from ZEC,
 * the destination of a swap into ZEC. Each provider asked resolves it once for itself, so two providers never see
 * the same address.
 */
typealias SwapZecAddressSource = suspend (SwapProvider) -> String

interface SwapRepository {
    val assets: StateFlow<SwapAssetsData>

    /**
     * Per-provider quote result. `null` means no request is in flight for this provider; a non-null
     * value ([SwapQuoteData.Loading], [SwapQuoteData.Success] or [SwapQuoteData.Error]) means a
     * request is in progress or has settled. Declared as [Flow] (not [StateFlow]) so implementations
     * that aggregate several providers ([SwapAggregatorRepository]) cannot be read synchronously via
     * `.value` before their combined result has settled — always collect via [Flow] operators.
     */
    val quote: Flow<SwapQuoteData?>

    fun requestRefreshAssets()

    suspend fun requestRefreshAssetsOnce()

    /**
     * Requests a quote of a swap from ZEC. The provider is [SwapQuoteData.Loading] once this returns; it resolves
     * its [refundAddress] while loading.
     */
    fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    )

    /** As [requestExactInputQuote], for an exact output. */
    fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    )

    /** As [requestExactInputQuote], for a swap into ZEC paid to [destinationAddress]. */
    fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: SwapZecAddressSource,
        originAsset: SwapAsset,
        slippage: BigDecimal
    )

    @Throws(ResponseException::class)
    suspend fun submitDepositTransaction(txId: String, transactionProposal: SwapTransactionProposal)

    @Throws(
        ResponseException::class,
        AssetNotFoundException::class,
        SwapAssetsUnavailableException::class,
        IllegalArgumentException::class
    )
    suspend fun checkSwapStatus(swapMetadata: TransactionSwapMetadata): SwapQuoteStatus

    fun clear()

    fun clearQuote()
}

sealed interface SwapQuoteData {
    data class Success(
        val quote: SwapQuote
    ) : SwapQuoteData

    data class Error(
        val mode: SwapMode,
        /**
         * The failure that ended the quote request. A [SwapQuoteMismatchException.Reported] carries the
         * report context of a rejected quote and routes to the mismatch sheet; every other failure stays
         * on the generic quote-error path.
         */
        val exception: Exception
    ) : SwapQuoteData

    data object Loading : SwapQuoteData
}

data class SwapAssetsData(
    val data: List<SwapAsset>? = null,
    val zecAsset: SwapAsset? = null,
    val isLoading: Boolean = false,
    val error: Exception? = null,
) {
    val hasUsableLivePrices: Boolean
        get() =
            data?.any { asset -> asset.usdPrice?.let { it > BigDecimal.ZERO } == true } == true &&
                zecAsset?.usdPrice?.let { it > BigDecimal.ZERO } == true
}

/** Thrown by [SwapRepository.checkSwapStatus] when the supported-asset list could not be loaded. */
class SwapAssetsUnavailableException : Exception("Swap assets are unavailable")

/**
 * The quotes and assets of one [provider]. Every quote rejection it reports names [provider] when the data source
 * had not attached one already.
 */
@Suppress("TooManyFunctions")
class SwapRepositoryImpl(
    private val provider: SwapProvider,
    private val swapDataSource: SwapDataSource,
    private val swapAssetCacheProvider: SwapAssetCacheProvider,
) : SwapRepository {
    /**
     * Scope the background refresh/quote jobs run on. A test seam: unit tests replace it with a
     * test dispatcher before invoking any method, so the fire-and-forget jobs run deterministically.
     */
    @set:RestrictTo(RestrictTo.Scope.TESTS)
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    override val assets = MutableStateFlow(SwapAssetsData())

    override val quote = MutableStateFlow<SwapQuoteData?>(null)

    private var refreshSession: AssetsRefreshSession? = null

    private var requestQuoteJob: Job? = null

    override fun requestRefreshAssets() {
        getOrStartRefreshAssetsSession(keepRefreshing = true)
    }

    override suspend fun requestRefreshAssetsOnce() {
        while (true) {
            val session = getOrStartRefreshAssetsSession(keepRefreshing = false)
            session.firstRefresh.join()
            if (!session.firstRefresh.isCancelled) return
        }
    }

    /**
     * Both public refresh entry points share this job. Besides avoiding duplicate catalog calls,
     * hydrating here ensures an on-demand refresh can expose cached metadata just like navigation.
     */
    private fun getOrStartRefreshAssetsSession(keepRefreshing: Boolean): AssetsRefreshSession =
        synchronized(this) {
            val activeSession = refreshSession?.takeIf { it.job?.isActive == true }
            if (activeSession != null && !activeSession.firstRefresh.isCompleted) {
                activeSession.keepRefreshing = activeSession.keepRefreshing || keepRefreshing
                return@synchronized activeSession
            }

            // A completed first refresh means the periodic job is sleeping. A user-driven refresh
            // must fetch immediately instead of waiting for the next 30-second tick.
            val shouldKeepRefreshing = keepRefreshing || activeSession?.keepRefreshing == true
            activeSession?.job?.cancel()

            AssetsRefreshSession(keepRefreshing = shouldKeepRefreshing).also { session ->
                refreshSession = session
                val job =
                    scope
                        .launch {
                            hydrateAssetsFromCache()
                            do {
                                refreshAssetsInternal()
                                session.firstRefresh.complete(Unit)
                                val continueRefreshing =
                                    synchronized(this@SwapRepositoryImpl) {
                                        if (refreshSession === session && session.keepRefreshing) {
                                            true
                                        } else {
                                            if (refreshSession === session) refreshSession = null
                                            false
                                        }
                                    }
                                if (!continueRefreshing) break
                                delay(ASSET_REFRESH_INTERVAL)
                            } while (true)
                        }.also { launchedJob ->
                            // launch may be cancelled before its body is dispatched, so cleanup cannot
                            // rely on a finally block inside the coroutine.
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

    @Suppress("TooGenericExceptionCaught")
    private suspend fun refreshAssetsInternal() {
        fun findZecSwapAsset(assets: List<SwapAsset>) = assets.find { asset -> asset.isZCashAsset }

        fun filterSwapAssets(assets: List<SwapAsset>) =
            assets
                .toMutableList()
                .apply {
                    removeIf {
                        val usdPrice = it.usdPrice
                        it.isZCashAsset || usdPrice == null || usdPrice == BigDecimal.ZERO
                    }
                }.toList()

        assets.update { it.copy(isLoading = true, error = null) }
        try {
            val tokens = swapDataSource.getSupportedTokens()
            val filtered = filterSwapAssets(tokens)
            val zecAsset = findZecSwapAsset(tokens)
            try {
                // Persist only assets that the live path can actually offer. Prices themselves are
                // stripped by the cache provider, but a cached selection will still exist in the
                // next live catalog instead of becoming a permanently disabled orphan.
                swapAssetCacheProvider.store(tokens.filter { it.isZCashAsset || it in filtered })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GlobalCrashReporter.reportCaughtException(e)
            }
            assets.update {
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
            assets.update { assets ->
                assets.copy(
                    isLoading = false,
                    // Cached metadata deliberately has no prices. Without an error here the CTA is
                    // disabled, loading has stopped, and there is no way for the user to retry.
                    error = e.takeUnless { assets.hasUsableLivePrices }
                )
            }
        }
    }

    private suspend fun hydrateAssetsFromCache() {
        if (assets.value.data != null) return
        val cachedAssets = swapAssetCacheProvider.get()
        if (cachedAssets.isEmpty()) return
        assets.update {
            it.copy(
                data = cachedAssets.filterNot(SwapAsset::isZCashAsset),
                zecAsset = cachedAssets.find(SwapAsset::isZCashAsset),
                error = null,
                isLoading = true,
            )
        }
    }

    override fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        requestSwapFromZecQuote(
            amount = amount,
            address = address,
            mode = EXACT_INPUT,
            refundAddress = refundAddress,
            destinationAsset = destinationAsset,
            slippage = slippage
        )
    }

    override fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        requestSwapFromZecQuote(
            amount = amount,
            address = address,
            mode = EXACT_OUTPUT,
            refundAddress = refundAddress,
            destinationAsset = destinationAsset,
            slippage = slippage
        )
    }

    @Suppress("TooGenericExceptionCaught")
    override fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: SwapZecAddressSource,
        originAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        requestQuoteJob?.cancel()
        quote.update { SwapQuoteData.Loading }
        requestQuoteJob =
            scope.launch {
                val destinationAsset = assets.value.zecAsset
                if (destinationAsset == null) {
                    quote.update { SwapQuoteData.Error(FLEX_INPUT, SwapAssetsUnavailableException()) }
                    return@launch
                }
                var receivedQuote: SwapQuote? = null
                try {
                    val zecAddress = destinationAddress(provider)
                    val result =
                        swapDataSource.requestQuote(
                            swapMode = FLEX_INPUT,
                            amount = amount,
                            refundAddress = refundAddress,
                            originAsset = originAsset,
                            destinationAddress = zecAddress,
                            destinationAsset = destinationAsset,
                            slippage = slippage,
                            affiliateAddress = AFFILIATE_ADDRESS
                        )
                    receivedQuote = result
                    requireQuoteMatchesUserAmount(
                        quoted = result.amountInFormatted,
                        requested = amount,
                        decimals = result.originAsset.decimals
                    )
                    requireSupportedSelectedAsset(
                        name = "originAsset",
                        type = SwapQuoteMismatchType.ORIGIN_ASSET,
                        supportedAssets = assets.value.data,
                        selectedAsset = originAsset,
                        actual = result.originAsset
                    )
                    requireExpectedAsset(
                        name = "destinationAsset",
                        type = SwapQuoteMismatchType.DESTINATION_ASSET,
                        expected = destinationAsset,
                        actual = result.destinationAsset
                    )
                    requireMatchingAddress(
                        name = "refundAddress",
                        type = SwapQuoteMismatchType.REFUND_ADDRESS,
                        expected = refundAddress,
                        actual = result.refundAddress.address
                    )
                    requireMatchingAddress(
                        name = "destinationAddress",
                        type = SwapQuoteMismatchType.RECIPIENT_ADDRESS,
                        expected = zecAddress,
                        actual = result.destinationAddress.address
                    )
                    quote.update { SwapQuoteData.Success(quote = result) }
                } catch (e: SwapQuoteMismatchException) {
                    GlobalCrashReporter.reportCaughtException(swapQuoteMismatchSignal(e))
                    quote.update {
                        SwapQuoteData.Error(
                            mode = FLEX_INPUT,
                            exception = e.withQuoteReportContext(provider, receivedQuote, originAsset, destinationAsset)
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    quote.update { SwapQuoteData.Error(FLEX_INPUT, e) }
                }
            }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun requestSwapFromZecQuote(
        amount: BigDecimal,
        address: String,
        mode: SwapMode,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        requestQuoteJob?.cancel()
        quote.update { SwapQuoteData.Loading }
        requestQuoteJob =
            scope.launch {
                val originAsset = assets.value.zecAsset
                if (originAsset == null) {
                    quote.update { SwapQuoteData.Error(mode, SwapAssetsUnavailableException()) }
                    return@launch
                }
                var receivedQuote: SwapQuote? = null
                try {
                    val zecAddress = refundAddress(provider)
                    val result =
                        swapDataSource.requestQuote(
                            swapMode = mode,
                            amount = amount,
                            refundAddress = zecAddress,
                            originAsset = originAsset,
                            destinationAddress = address,
                            destinationAsset = destinationAsset,
                            slippage = slippage,
                            affiliateAddress = AFFILIATE_ADDRESS
                        )
                    receivedQuote = result
                    when (mode) {
                        EXACT_INPUT,
                        FLEX_INPUT -> {
                            requireQuoteMatchesUserAmount(
                                quoted = result.amountInFormatted,
                                requested = amount,
                                decimals = result.originAsset.decimals
                            )
                        }

                        EXACT_OUTPUT -> {
                            requireQuoteMatchesUserAmount(
                                quoted = result.amountOutFormatted,
                                requested = amount,
                                decimals = result.destinationAsset.decimals
                            )
                        }
                    }
                    requireExpectedAsset(
                        name = "originAsset",
                        type = SwapQuoteMismatchType.ORIGIN_ASSET,
                        expected = originAsset,
                        actual = result.originAsset
                    )
                    requireSupportedSelectedAsset(
                        name = "destinationAsset",
                        type = SwapQuoteMismatchType.DESTINATION_ASSET,
                        supportedAssets = assets.value.data,
                        selectedAsset = destinationAsset,
                        actual = result.destinationAsset
                    )
                    requireMatchingAddress(
                        name = "destinationAddress",
                        type = SwapQuoteMismatchType.RECIPIENT_ADDRESS,
                        expected = address,
                        actual = result.destinationAddress.address
                    )
                    requireMatchingAddress(
                        name = "refundAddress",
                        type = SwapQuoteMismatchType.REFUND_ADDRESS,
                        expected = zecAddress,
                        actual = result.refundAddress.address
                    )
                    quote.update { SwapQuoteData.Success(quote = result) }
                } catch (e: SwapQuoteMismatchException) {
                    GlobalCrashReporter.reportCaughtException(swapQuoteMismatchSignal(e))
                    quote.update {
                        SwapQuoteData.Error(
                            mode = mode,
                            exception = e.withQuoteReportContext(provider, receivedQuote, originAsset, destinationAsset)
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    quote.update { SwapQuoteData.Error(mode, e) }
                }
            }
    }

    override suspend fun submitDepositTransaction(txId: String, transactionProposal: SwapTransactionProposal) {
        swapDataSource.submitDepositTransaction(
            txHash = txId,
            depositAddress = transactionProposal.destination.address
        )
    }

    override suspend fun checkSwapStatus(swapMetadata: TransactionSwapMetadata): SwapQuoteStatus {
        val result =
            swapDataSource.checkSwapStatus(
                swapMetadata = swapMetadata,
                supportedTokens = getSupportedTokensForStatus()
            )
        requireMatchingAsset(
            name = "origin",
            type = SwapQuoteMismatchType.ORIGIN_ASSET,
            expectedTokenTicker = swapMetadata.origin.tokenTicker,
            expectedChainTicker = swapMetadata.origin.chainTicker,
            actual = result.originAsset
        )
        requireMatchingAsset(
            name = "destination",
            type = SwapQuoteMismatchType.DESTINATION_ASSET,
            expectedTokenTicker = swapMetadata.destination.tokenTicker,
            expectedChainTicker = swapMetadata.destination.chainTicker,
            actual = result.destinationAsset
        )
        return result
    }

    /**
     * Resolves the supported-token list the status lookup needs to map asset ids back to [SwapAsset]s.
     * Uses the already-loaded [assets] when present, otherwise refreshes once on demand. The ZEC asset
     * (kept separately in [SwapAssetsData.zecAsset], filtered out of [SwapAssetsData.data]) is appended
     * so both sides of a swap resolve.
     */
    private suspend fun getSupportedTokensForStatus(): List<SwapAsset> {
        val loaded = assets.value
        if (loaded.data != null && loaded.zecAsset != null) {
            return loaded.data + loaded.zecAsset
        }
        requestRefreshAssetsOnce()
        val refreshed = assets.firstOrNull { !it.isLoading }
        if (refreshed?.data != null && refreshed.zecAsset != null) {
            return refreshed.data + refreshed.zecAsset
        }
        refreshed?.error?.let { throw it }
        throw SwapAssetsUnavailableException()
    }

    override fun clear() {
        synchronized(this) {
            refreshSession?.job?.cancel()
            refreshSession = null
        }
        assets.update {
            if (it.data == null) SwapAssetsData() else it.copy(isLoading = false, error = null)
        }
        clearQuote()
    }

    override fun clearQuote() {
        requestQuoteJob?.cancel()
        requestQuoteJob = null
        quote.update { null }
    }
}

val DEFAULT_SLIPPAGE = BigDecimal("2")

private val ASSET_REFRESH_INTERVAL = 30.seconds

/**
 * Asserts the quote's ZEC-side asset matches `expected` — an independent snapshot of the repository's
 * ZEC asset — a cross-check that the right ZEC asset was used. The user-selected side is validated more
 * strictly by [requireSupportedSelectedAsset].
 */
private fun requireExpectedAsset(
    name: String,
    type: SwapQuoteMismatchType,
    expected: SwapAsset?,
    actual: SwapAsset
) {
    if (expected == null) return
    requireMatchingAsset(
        name = name,
        type = type,
        expectedTokenTicker = expected.tokenTicker,
        expectedChainTicker = expected.chainTicker,
        actual = actual
    )
}

/**
 * Looks the user-selected asset up in the currently-supported assets by id (requiring it to still be
 * supported) and matches the quote against that canonical record — catching a stale/unknown selection
 * and a selection whose ticker/chain disagrees with the supported record.
 *
 * A selection missing from the loaded list is a client-side staleness, not a request-vs-response
 * disagreement, so it stays a plain rejection; only the echo comparison reports a typed mismatch.
 */
private fun requireSupportedSelectedAsset(
    name: String,
    type: SwapQuoteMismatchType,
    supportedAssets: List<SwapAsset>?,
    selectedAsset: SwapAsset,
    actual: SwapAsset
) {
    val supported = supportedAssets?.firstOrNull { it.assetId == selectedAsset.assetId }
    requireNotNull(supported) {
        "Swap quote asset mismatch: $name=${selectedAsset.assetId} is not a currently-supported swap asset"
    }
    requireMatchingAsset(
        name = name,
        type = type,
        expectedTokenTicker = supported.tokenTicker,
        expectedChainTicker = supported.chainTicker,
        actual = actual
    )
}

private fun requireMatchingAddress(
    name: String,
    type: SwapQuoteMismatchType,
    expected: String,
    actual: String
) {
    if (expected != actual) {
        throw SwapQuoteMismatchException.Rejected(
            type = type,
            message = "Swap quote address mismatch: expected $name=$expected but quote returned $actual"
        )
    }
}

/**
 * The same rejection in its reported form, carrying what the mismatch report needs — the quote id support
 * can hand the swap provider, the provider itself and both assets of the request — attached as a new
 * immutable rejection, leaving the thrown one untouched. This is the only place a
 * [SwapQuoteMismatchException.Reported] is built, so every rejection the mismatch sheet sees has all
 * three non-null. The quote only exists once the data source returned it, and whatever the data source
 * already resolved wins; a rejection that never saw a quote is reported against [repositoryProvider], the
 * provider the request went to.
 */
private fun SwapQuoteMismatchException.withQuoteReportContext(
    repositoryProvider: SwapProvider,
    receivedQuote: SwapQuote?,
    originAsset: SwapAsset,
    destinationAsset: SwapAsset
): SwapQuoteMismatchException.Reported =
    withReportContext(
        depositAddress = depositAddress ?: receivedQuote?.depositAddress?.address,
        provider = provider ?: receivedQuote?.provider?.value ?: repositoryProvider.value,
        originAsset = originAsset,
        destinationAsset = destinationAsset
    )
