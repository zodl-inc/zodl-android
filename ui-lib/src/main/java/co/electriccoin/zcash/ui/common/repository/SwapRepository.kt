package co.electriccoin.zcash.ui.common.repository

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.crash.android.GlobalCrashReporter
import co.electriccoin.zcash.ui.common.datasource.AFFILIATE_ADDRESS
import co.electriccoin.zcash.ui.common.datasource.AssetNotFoundException
import co.electriccoin.zcash.ui.common.datasource.GiftCardAddressNotAllowedException
import co.electriccoin.zcash.ui.common.datasource.QuoteLowAmountException
import co.electriccoin.zcash.ui.common.datasource.SwapAddressRejectedException
import co.electriccoin.zcash.ui.common.datasource.SwapDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteTimeoutException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.BEST_SWAP_QUOTE_FIRST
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
import co.electriccoin.zcash.ui.common.model.hasUsdPrice
import co.electriccoin.zcash.ui.common.model.near.requireMatchingAsset
import co.electriccoin.zcash.ui.common.model.near.requireQuoteMatchesUserAmount
import co.electriccoin.zcash.ui.common.model.swapQuoteMismatchSignal
import co.electriccoin.zcash.ui.common.provider.NEAR_GENERIC_QUOTE_ERROR
import co.electriccoin.zcash.ui.common.provider.OhttpNearErrorException
import co.electriccoin.zcash.ui.common.provider.ResponseWithNearErrorException
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

/**
 * The wallet's own ZEC address of a quote request: the refund address of a swap from ZEC, the destination of a swap
 * into ZEC. Each quote source asked (NEAR, SwapKit) resolves it once per request for itself, so two sources never
 * see the same address; the providers one SwapKit request routes share the address of that request.
 */
typealias SwapZecAddressSource = suspend () -> String

interface SwapRepository {
    /** The providers whose quotes this repository offers; every quote and asset it holds names one of them. */
    val providers: List<SwapProvider>

    val assets: StateFlow<SwapAssetsData>

    /**
     * The results of the current request, one per provider that answered it. `null` means no request is in flight;
     * a list holds [SwapQuoteData.Loading] while the request is in progress, then a [SwapQuoteData.Success] or
     * [SwapQuoteData.Error] per provider. A provider that cannot serve the request has no entry.
     */
    val quotes: Flow<List<SwapQuoteData>?>

    /**
     * The selected one of [quotes]: `null` without a request, [SwapQuoteData.Loading] while any result still is,
     * then the provider chosen by [selectProvider] when it offered a quote, else the best "You get" (see
     * [selectSwapQuote]). Declared as [Flow] (not [StateFlow]) so implementations that aggregate several sources
     * ([SwapAggregatorRepository]) cannot be read synchronously via `.value` before their combined result has
     * settled — always collect via [Flow] operators.
     */
    val quote: Flow<SwapQuoteData?>

    /** Overrides the auto-selection of [quote] with the quote [provider] offered in the current request. */
    fun selectProvider(provider: SwapProvider)

    fun requestRefreshAssets()

    suspend fun requestRefreshAssetsOnce()

    /**
     * Requests a quote of a swap from ZEC. The request is [SwapQuoteData.Loading] once this returns; it resolves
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

    /**
     * This merge of [snapshots] with the first of their errors once nothing is loading and no usable live prices
     * loaded (the MOB-1923 rule each catalog applies on its own), else without one.
     */
    internal fun withErrorOf(snapshots: List<SwapAssetsData>): SwapAssetsData =
        copy(error = snapshots.firstNotNullOfOrNull { it.error }.takeIf { !isLoading && !hasUsableLivePrices })
}

/**
 * These catalog snapshots, to be listed side by side, without the unpriced assets of a snapshot that stopped loading
 * without usable live prices while another snapshot has them. Such a catalog failed its live load and holds only
 * cached metadata, so its unpriced assets could be picked but never quoted, and its error is not shown next to the
 * live catalog (the MOB-1923 rule): an asset only it listed disappears, and a composite keeps its other providers'
 * sub-assets. Without any live snapshot everything is kept, so the error and its retry show over the cached metadata.
 */
internal fun List<SwapAssetsData>.withoutStaleUnpricedAssets(): List<SwapAssetsData> {
    if (none { it.hasUsableLivePrices }) return this
    return map { snapshot ->
        if (snapshot.isLoading || snapshot.hasUsableLivePrices) {
            snapshot
        } else {
            snapshot.copy(data = snapshot.data?.filter { it.hasUsdPrice })
        }
    }
}

/** Thrown by [SwapRepository.checkSwapStatus] when the supported-asset list could not be loaded. */
class SwapAssetsUnavailableException : Exception("Swap assets are unavailable")

/**
 * The quote [quotes] settle to: `null` without a request, [SwapQuoteData.Loading] while any result still is —
 * never a winner while a sibling provider is loading — and otherwise the user's [selected] provider when it offered
 * a quote, else the first in [BEST_SWAP_QUOTE_FIRST] order: the higher "You get" (received) amount, NEAR's on a tie.
 *
 * A [GiftCardAddressNotAllowedException] wins over every success: the address is rejected as such, so another
 * provider's quote for it must never be selected. Without a success, an error the user can act on
 * ([isActionableQuoteError]) is reported first, as iOS does, so a mismatch never hides what the user can change; then
 * a quote rejected as a [SwapQuoteMismatchException], so the mismatch sheet shows ahead of a generic error; then a
 * source's own error ahead of a [SwapQuoteTimeoutException] the aggregator settled a slow source with, whatever the
 * order the sources answered in.
 */
internal fun selectSwapQuote(quotes: List<SwapQuoteData>?, selected: SwapProvider?): SwapQuoteData? =
    when {
        quotes == null -> null
        quotes.any { it is SwapQuoteData.Loading } -> SwapQuoteData.Loading
        else -> selectSettledSwapQuote(quotes, selected)
    }

private fun selectSettledSwapQuote(quotes: List<SwapQuoteData>, selected: SwapProvider?): SwapQuoteData? {
    val giftCardError =
        quotes.firstOrNull { it is SwapQuoteData.Error && it.exception is GiftCardAddressNotAllowedException }
    val successes = quotes.filterIsInstance<SwapQuoteData.Success>()
    val errors = quotes.filterIsInstance<SwapQuoteData.Error>()
    return when {
        giftCardError != null -> {
            giftCardError
        }

        successes.isNotEmpty() -> {
            selected?.let { provider -> successes.firstOrNull { it.quote.provider == provider } }
                ?: successes.minWithOrNull(compareBy(BEST_SWAP_QUOTE_FIRST) { it.quote })
        }

        else -> {
            errors.firstOrNull { it.exception.isActionableQuoteError() }
                ?: errors.firstOrNull { it.exception is SwapQuoteMismatchException }
                ?: errors.firstOrNull { it.exception !is SwapQuoteTimeoutException }
                ?: errors.firstOrNull()
        }
    }
}

/**
 * Whether this quote failure tells the user what to change, rather than only that no quote is available: an amount
 * too low, a rejected address, or a NEAR error whose message the quote screen shows as it is (every one but the
 * generic [NEAR_GENERIC_QUOTE_ERROR]). A rejected gift card link never gets here: [selectSettledSwapQuote] reports
 * it ahead of every other answer.
 */
private fun Exception.isActionableQuoteError(): Boolean =
    when (this) {
        is QuoteLowAmountException,
        is SwapAddressRejectedException -> true

        is ResponseWithNearErrorException -> !error.message.contains(NEAR_GENERIC_QUOTE_ERROR, ignoreCase = true)

        is OhttpNearErrorException -> !error.message.contains(NEAR_GENERIC_QUOTE_ERROR, ignoreCase = true)

        else -> false
    }

/**
 * The quotes and assets of one [provider], served by one [SwapDataSource]. Its request has a single result, so
 * [quotes] holds at most one entry and [quote] is that entry. Every quote rejection it reports names [provider]
 * when the data source had not attached one already.
 */
@Suppress("TooManyFunctions")
class SwapRepositoryImpl(
    private val provider: SwapProvider,
    private val swapDataSource: SwapDataSource,
    swapAssetCacheProvider: SwapAssetCacheProvider,
) : SwapRepository {
    /**
     * Scope the background refresh/quote jobs run on. A test seam: unit tests replace it with a
     * test dispatcher before invoking any method, so the fire-and-forget jobs run deterministically.
     */
    @set:RestrictTo(RestrictTo.Scope.TESTS)
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val catalog =
        SwapAssetCatalog(
            loadTokens = swapDataSource::getSupportedTokens,
            swapAssetCacheProvider = swapAssetCacheProvider,
            scope = { scope }
        )

    override val providers: List<SwapProvider> = listOf(provider)

    override val assets: StateFlow<SwapAssetsData> = catalog.assets

    override val quote = MutableStateFlow<SwapQuoteData?>(null)

    override val quotes: Flow<List<SwapQuoteData>?> = quote.map { it?.let(::listOf) }

    private var requestQuoteJob: Job? = null

    /**
     * Identifies the current request; [startRequest] bumps it under [requestLock], so a job of an earlier request
     * that is already past its last suspension point when cancelled cannot write its result over this one.
     */
    private var requestId = 0L

    private val requestLock = Any()

    /** Nothing to choose: the one provider's quote is always the selected one, and the aggregator selects itself. */
    override fun selectProvider(provider: SwapProvider) = Unit

    override fun requestRefreshAssets() = catalog.requestRefresh()

    override suspend fun requestRefreshAssetsOnce() = catalog.requestRefreshOnce()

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
        val id = startRequest()
        quote.update { SwapQuoteData.Loading }
        requestQuoteJob =
            scope.launch {
                val destinationAsset = assets.value.zecAsset
                if (destinationAsset == null) {
                    settle(id, SwapQuoteData.Error(FLEX_INPUT, SwapAssetsUnavailableException()))
                    return@launch
                }
                var receivedQuote: SwapQuote? = null
                try {
                    val zecAddress = destinationAddress()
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
                    settle(id, SwapQuoteData.Success(quote = result))
                } catch (e: SwapQuoteMismatchException) {
                    GlobalCrashReporter.reportCaughtException(swapQuoteMismatchSignal(e))
                    settle(
                        id,
                        SwapQuoteData.Error(
                            mode = FLEX_INPUT,
                            exception = e.withQuoteReportContext(provider, receivedQuote, originAsset, destinationAsset)
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    settle(id, SwapQuoteData.Error(FLEX_INPUT, e))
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
        val id = startRequest()
        quote.update { SwapQuoteData.Loading }
        requestQuoteJob =
            scope.launch {
                val originAsset = assets.value.zecAsset
                if (originAsset == null) {
                    settle(id, SwapQuoteData.Error(mode, SwapAssetsUnavailableException()))
                    return@launch
                }
                var receivedQuote: SwapQuote? = null
                try {
                    val zecAddress = refundAddress()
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
                    requireSwapFromZecQuoteMatchesRequest(
                        quote = result,
                        mode = mode,
                        amount = amount,
                        originAsset = originAsset,
                        destinationAsset = destinationAsset,
                        supportedAssets = assets.value.data,
                        address = address,
                        zecAddress = zecAddress
                    )
                    settle(id, SwapQuoteData.Success(quote = result))
                } catch (e: SwapQuoteMismatchException) {
                    GlobalCrashReporter.reportCaughtException(swapQuoteMismatchSignal(e))
                    settle(
                        id,
                        SwapQuoteData.Error(
                            mode = mode,
                            exception = e.withQuoteReportContext(provider, receivedQuote, originAsset, destinationAsset)
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    settle(id, SwapQuoteData.Error(mode, e))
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
                supportedTokens = catalog.supportedTokensForStatus()
            )
        requireStatusMatchesMetadata(result, swapMetadata)
        return result
    }

    override fun clear() {
        catalog.clear()
        clearQuote()
    }

    override fun clearQuote() {
        startRequest()
        quote.update { null }
    }

    /** Cancels the current request and starts a new one, returning its id. */
    private fun startRequest(): Long =
        synchronized(requestLock) {
            val id = ++requestId
            requestQuoteJob?.cancel()
            requestQuoteJob = null
            id
        }

    /** Settles request [id] as [result], unless a newer request has started since. */
    private fun settle(id: Long, result: SwapQuoteData) =
        synchronized(requestLock) { if (requestId == id) quote.update { result } }
}

val DEFAULT_SLIPPAGE = BigDecimal("2")

/**
 * Checks a quote of a swap from ZEC against its request: the amount the user fixed ([amount] in for an exact
 * input, out for an exact output), the ZEC origin, the selected [destinationAsset] as listed in [supportedAssets],
 * the recipient [address] and the refund [zecAddress]. Throws a [SwapQuoteMismatchException] on a disagreement.
 */
@Suppress("LongParameterList")
internal fun requireSwapFromZecQuoteMatchesRequest(
    quote: SwapQuote,
    mode: SwapMode,
    amount: BigDecimal,
    originAsset: SwapAsset,
    destinationAsset: SwapAsset,
    supportedAssets: List<SwapAsset>?,
    address: String,
    zecAddress: String,
) {
    when (mode) {
        EXACT_INPUT,
        FLEX_INPUT -> {
            requireQuoteMatchesUserAmount(
                quoted = quote.amountInFormatted,
                requested = amount,
                decimals = quote.originAsset.decimals
            )
        }

        EXACT_OUTPUT -> {
            requireQuoteMatchesUserAmount(
                quoted = quote.amountOutFormatted,
                requested = amount,
                decimals = quote.destinationAsset.decimals
            )
        }
    }
    requireExpectedAsset(
        name = "originAsset",
        type = SwapQuoteMismatchType.ORIGIN_ASSET,
        expected = originAsset,
        actual = quote.originAsset
    )
    requireSupportedSelectedAsset(
        name = "destinationAsset",
        type = SwapQuoteMismatchType.DESTINATION_ASSET,
        supportedAssets = supportedAssets,
        selectedAsset = destinationAsset,
        actual = quote.destinationAsset
    )
    requireMatchingAddress(
        name = "destinationAddress",
        type = SwapQuoteMismatchType.RECIPIENT_ADDRESS,
        expected = address,
        actual = quote.destinationAddress.address
    )
    requireMatchingAddress(
        name = "refundAddress",
        type = SwapQuoteMismatchType.REFUND_ADDRESS,
        expected = zecAddress,
        actual = quote.refundAddress.address
    )
}

/**
 * Checks that a status lookup reports the two assets [swapMetadata] saved for the swap. A SwapKit status built
 * from a `/track` answer that describes only the deposit takes both assets from [swapMetadata], so it always passes.
 */
internal fun requireStatusMatchesMetadata(status: SwapQuoteStatus, swapMetadata: TransactionSwapMetadata) {
    requireMatchingAsset(
        name = "origin",
        type = SwapQuoteMismatchType.ORIGIN_ASSET,
        expectedTokenTicker = swapMetadata.origin.tokenTicker,
        expectedChainTicker = swapMetadata.origin.chainTicker,
        actual = status.originAsset
    )
    requireMatchingAsset(
        name = "destination",
        type = SwapQuoteMismatchType.DESTINATION_ASSET,
        expectedTokenTicker = swapMetadata.destination.tokenTicker,
        expectedChainTicker = swapMetadata.destination.chainTicker,
        actual = status.destinationAsset
    )
}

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
internal fun SwapQuoteMismatchException.withQuoteReportContext(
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
