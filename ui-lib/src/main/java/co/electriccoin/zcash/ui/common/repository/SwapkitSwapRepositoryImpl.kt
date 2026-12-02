package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.crash.android.GlobalCrashReporter
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.SwapPairUnsupportedException
import co.electriccoin.zcash.ui.common.datasource.SwapRouteNotFoundException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapkitQuotePair
import co.electriccoin.zcash.ui.common.datasource.SwapkitSwapDataSource
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.subAssetFor
import co.electriccoin.zcash.ui.common.model.swapQuoteMismatchSignal
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

/**
 * The SwapKit quote source: the quotes and assets of every liquidity provider SwapKit routes. A request asks all
 * of them at once — one `/v3/quote` per pair of SwapKit identifiers, normally one (see
 * [SwapkitSwapDataSource.requestQuotes]) — with one ZEC address resolved for the request, and [quotes] then holds
 * one result per provider that answered; [quote] is the selected one. Each result is checked against the request on
 * its own, and a rejection reports the provider it came from.
 *
 * Every provider keeps its own asset catalog and cache; [assets] lists their assets side by side, each naming its
 * provider, so the aggregator merges them with the other source's into composites. The catalogs refresh every
 * [SWAPKIT_ASSET_REFRESH_INTERVAL_SECONDS] rather than NEAR's 30 s, because every install shares one SwapKit API key
 * and its rate limit: each refresh reuses a provider's `/tokens` list for ten minutes and the providers refreshing
 * together share one `/price` call (see [SwapkitSwapDataSource.getSupportedTokens]), so the steady load is about one
 * `/price` call a minute and one `/tokens` call per provider every ten minutes. Every SwapKit-routed provider
 * sells ZEC with an exact input only, so exact-output payments and swaps into ZEC are unsupported here.
 */
@Suppress("TooManyFunctions")
class SwapkitSwapRepositoryImpl(
    private val swapDataSource: SwapkitSwapDataSource,
    swapAssetCacheProviders: Map<SwapProvider, SwapAssetCacheProvider>,
    /**
     * Runs the refresh/quote jobs and backs [assets]' `stateIn` sharing. A constructor parameter so unit tests can
     * inject a test dispatcher before the `stateIn` call during property initialization.
     */
    internal val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
) : SwapRepository {
    override val providers: List<SwapProvider> = swapDataSource.providers

    private val catalogs: Map<SwapProvider, SwapAssetCatalog> =
        providers.associateWith { provider ->
            SwapAssetCatalog(
                loadTokens = { swapDataSource.getSupportedTokens(provider) },
                swapAssetCacheProvider = swapAssetCacheProviders.getValue(provider),
                scope = { scope },
                refreshInterval = SWAPKIT_ASSET_REFRESH_INTERVAL_SECONDS.seconds
            )
        }

    override val assets: StateFlow<SwapAssetsData> =
        combine(catalogs.values.map { it.assets }) { snapshots -> mergeProviderAssets(snapshots.toList()) }
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = mergeProviderAssets(catalogs.values.map { it.assets.value })
            )

    private val results = MutableStateFlow<List<SwapQuoteData>?>(null)

    override val quotes: Flow<List<SwapQuoteData>?> = results

    override val quote: Flow<SwapQuoteData?> = results.map { selectSwapQuote(it, null) }.distinctUntilChanged()

    private var requestQuoteJob: Job? = null

    /**
     * Identifies the current request; [startRequest] bumps it under [requestLock], so a job of an earlier request
     * that is already past its last suspension point when cancelled cannot write its result over this one.
     */
    private var requestId = 0L

    private val requestLock = Any()

    /** Nothing to choose: the aggregator, which selects across its sources itself, never asks a source to. */
    override fun selectProvider(provider: SwapProvider) = Unit

    override fun requestRefreshAssets() = catalogs.values.forEach { it.requestRefresh() }

    override suspend fun requestRefreshAssetsOnce() =
        coroutineScope {
            catalogs.values.map { async { it.requestRefreshOnce() } }.awaitAll()
            Unit
        }

    override fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        val id = startRequest()
        results.update { listOf(SwapQuoteData.Loading) }
        requestQuoteJob =
            scope.launch {
                val settled = requestSellQuotes(amount, address, refundAddress, destinationAsset, slippage)
                synchronized(requestLock) { if (requestId == id) results.update { settled } }
            }
    }

    override fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) = settleUnsupported(SwapMode.EXACT_OUTPUT)

    override fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: SwapZecAddressSource,
        originAsset: SwapAsset,
        slippage: BigDecimal
    ) = settleUnsupported(SwapMode.FLEX_INPUT)

    /** Not reached through the aggregator, which routes these modes to NEAR alone; settles a direct call. */
    private fun settleUnsupported(mode: SwapMode) {
        startRequest()
        results.update { listOf(SwapQuoteData.Error(mode, SwapPairUnsupportedException())) }
    }

    /** Cancels the current request and starts a new one, returning its id. */
    private fun startRequest(): Long =
        synchronized(requestLock) {
            val id = ++requestId
            requestQuoteJob?.cancel()
            requestQuoteJob = null
            id
        }

    /**
     * Asks every provider whose catalog has both ZEC and a sub-asset of [destinationAsset], and checks each quote
     * returned against the request. A request no provider can be asked settles as one error: the assets are
     * unavailable when a provider lists the asset but has no ZEC loaded, the pair is unsupported otherwise. The
     * aggregator only asks this source for an asset one of its providers lists, so the unsupported case is reached
     * only by a direct call.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun requestSellQuotes(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ): List<SwapQuoteData> {
        val pairs =
            providers
                .mapNotNull { provider ->
                    val originAsset =
                        catalogs
                            .getValue(provider)
                            .assets.value.zecAsset
                    val subAsset = destinationAsset.subAssetFor(provider)
                    if (originAsset == null || subAsset == null) {
                        null
                    } else {
                        provider to SwapkitQuotePair(originAsset, subAsset)
                    }
                }.toMap()
        if (pairs.isEmpty()) {
            val isListed = providers.any { destinationAsset.subAssetFor(it) != null }
            val exception = if (isListed) SwapAssetsUnavailableException() else SwapPairUnsupportedException()
            return listOf(SwapQuoteData.Error(EXACT_INPUT, exception))
        }
        return try {
            val zecAddress = refundAddress()
            swapDataSource
                .requestQuotes(
                    amount = amount,
                    refundAddress = zecAddress,
                    destinationAddress = address,
                    pairs = pairs,
                    slippage = slippage
                ).map { (provider, result) ->
                    checkedQuote(
                        provider = provider,
                        result = result,
                        pair = pairs.getValue(provider),
                        amount = amount,
                        address = address,
                        zecAddress = zecAddress
                    )
                }.ifEmpty { listOf(SwapQuoteData.Error(EXACT_INPUT, SwapRouteNotFoundException())) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            listOf(SwapQuoteData.Error(EXACT_INPUT, e))
        }
    }

    /** One provider's result, offered only when the quote matches the request it answered. */
    @Suppress("TooGenericExceptionCaught", "LongParameterList")
    private fun checkedQuote(
        provider: SwapProvider,
        result: Result<SwapQuote>,
        pair: SwapkitQuotePair,
        amount: BigDecimal,
        address: String,
        zecAddress: String,
    ): SwapQuoteData =
        try {
            val quote = result.getOrThrow()
            requireSwapFromZecQuoteMatchesRequest(
                quote = quote,
                mode = EXACT_INPUT,
                amount = amount,
                originAsset = pair.originAsset,
                destinationAsset = pair.destinationAsset,
                supportedAssets =
                    catalogs
                        .getValue(provider)
                        .assets.value.data,
                address = address,
                zecAddress = zecAddress
            )
            SwapQuoteData.Success(quote = quote)
        } catch (e: SwapQuoteMismatchException) {
            GlobalCrashReporter.reportCaughtException(swapQuoteMismatchSignal(e))
            SwapQuoteData.Error(
                mode = EXACT_INPUT,
                exception =
                    e.withQuoteReportContext(provider, result.getOrNull(), pair.originAsset, pair.destinationAsset)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SwapQuoteData.Error(EXACT_INPUT, e)
        }

    /** No-op: the provider detects the deposit on-chain; the transaction id is kept with the swap metadata. */
    override suspend fun submitDepositTransaction(txId: String, transactionProposal: SwapTransactionProposal) = Unit

    /**
     * The status of [swapMetadata], read from the saved record and `/track`. The provider's catalog only adds the
     * assets' prices, so a catalog that cannot be loaded leaves the status without them instead of failing it.
     */
    @Suppress("TooGenericExceptionCaught")
    override suspend fun checkSwapStatus(swapMetadata: TransactionSwapMetadata): SwapQuoteStatus {
        val provider = SwapProvider.from(swapMetadata.provider)
        val catalog =
            catalogs[provider] ?: throw IllegalArgumentException("$provider is not routed through SwapKit")
        val supportedTokens =
            try {
                catalog.supportedTokensForStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Twig.warn { "$provider assets are unavailable for a status lookup: ${e.javaClass.simpleName}" }
                emptyList()
            }
        val result = swapDataSource.checkSwapStatus(swapMetadata = swapMetadata, supportedTokens = supportedTokens)
        requireStatusMatchesMetadata(result, swapMetadata)
        return result
    }

    override fun clear() {
        catalogs.values.forEach { it.clear() }
        clearQuote()
    }

    override fun clearQuote() {
        startRequest()
        results.update { null }
    }
}

/**
 * Lists the catalogs of several providers side by side: a provider still loading or without data never holds the
 * others back, and the result is loading while any provider is. ZEC is one asset per provider, kept together as a
 * [CompositeSwapAsset] when there are several. A provider whose catalog stopped loading without live prices lists
 * only its priced assets while another provider's are live (see [withoutStaleUnpricedAssets]). Once nothing is
 * loading, an error is kept only when no usable live prices loaded (the MOB-1923 rule each catalog applies on its
 * own). A single catalog is returned as it is.
 */
private fun mergeProviderAssets(providerSnapshots: List<SwapAssetsData>): SwapAssetsData {
    providerSnapshots.singleOrNull()?.let { return it }
    val snapshots = providerSnapshots.withoutStaleUnpricedAssets()
    val withData = snapshots.mapNotNull { it.data }
    val zecAssets = snapshots.mapNotNull { it.zecAsset }
    return SwapAssetsData(
        data = if (withData.isEmpty()) null else withData.flatten(),
        zecAsset = zecAssets.singleOrNull() ?: zecAssets.takeIf { it.isNotEmpty() }?.let(::CompositeSwapAsset),
        isLoading = snapshots.any { it.isLoading },
    ).withErrorOf(snapshots)
}

/** The pause between two periodic refreshes of a SwapKit provider's catalog, which keeps its prices current. */
private const val SWAPKIT_ASSET_REFRESH_INTERVAL_SECONDS = 60
