package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.GiftCardAddressNotAllowedException
import co.electriccoin.zcash.ui.common.datasource.SwapPairUnsupportedException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteTimeoutException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.subAssetFor
import co.electriccoin.zcash.ui.common.model.swapMergeKey
import co.electriccoin.zcash.ui.common.model.swapProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

/**
 * Aggregates several provider-specific [SwapRepository]s (NEAR + Maya) behind the same interface. Assets that
 * resolve to the same (chain, ticker) across providers are merged into a single [CompositeSwapAsset]; a quote
 * request fans out to every provider whose composite has a sub-asset for the pair, each resolving its own ZEC
 * address; the better "You get" is auto-selected and [selectProvider] lets the UI override it. A provider still
 * loading [SLOW_PROVIDER_TIMEOUT] into a round, once another one offered a quote, is settled as a
 * [SwapQuoteTimeoutException] so it cannot hold the offered quote back. See `docs/SwapKit Spec (Maya DEX).md`.
 *
 * Only NEAR swaps into ZEC and quotes exact-output payments; every other provider sells ZEC with an exact
 * input.
 */
interface SwapAggregatorRepository : SwapRepository {
    /** Per-provider quote results, one entry per provider that was queried; null until the first request. */
    val quotes: Flow<List<SwapQuoteData>?>

    /** Override the auto-selection, switching [quote] to the result produced by [provider]. */
    fun selectProvider(provider: SwapProvider)
}

@Suppress("TooManyFunctions")
class SwapAggregatorRepositoryImpl(
    private val swapRepositories: Map<SwapProvider, SwapRepository>,
    /**
     * Backs [assets]' `stateIn` sharing. Overridable only so unit tests can inject an eager test dispatcher at
     * *construction* time — the `stateIn` call below runs during property initialization, so mutating this
     * after construction (the [SwapRepositoryImpl] pattern) would be too late to affect it.
     */
    internal val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
) : SwapAggregatorRepository {
    private val selectedProvider = MutableStateFlow<SwapProvider?>(null)

    /**
     * The aggregate's own result of the current round, set when no provider can serve the request at all so
     * the round still settles instead of leaving every provider idle.
     */
    private val roundError = MutableStateFlow<SwapQuoteData.Error?>(null)

    /** The providers of the current round settled as a [SwapQuoteTimeoutException], in place of their own result. */
    private val timedOut = MutableStateFlow<Map<SwapProvider, SwapQuoteData.Error>>(emptyMap())

    private var slowProviderJob: Job? = null

    /**
     * Identifies the current round; [startRound] bumps it under [roundLock], so a slow-provider watcher of an
     * earlier round that is already past its last suspension point cannot apply its timeout to this one.
     */
    private var round = 0L

    private val roundLock = Any()

    override val assets: StateFlow<SwapAssetsData> =
        combine(swapRepositories.values.map { it.assets }) { snapshots -> mergeAssets(snapshots.toList()) }
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = mergeAssets(swapRepositories.values.map { it.assets.value })
            )

    /**
     * Per-provider results for providers participating in the current round; `null` if none are. A cold
     * combine over the providers' state, so a new collector always reads the current round and never a
     * value replayed from an earlier one.
     */
    override val quotes: Flow<List<SwapQuoteData>?> =
        combine(
            combine(swapRepositories.map { (provider, repository) -> repository.quote.providerResult(provider) }) {
                it.toList()
            },
            roundError
        ) { quotes, error ->
            (quotes + error).filterNotNull().ifEmpty { null }
        }.distinctUntilChanged()

    private fun Flow<SwapQuoteData?>.providerResult(provider: SwapProvider): Flow<SwapQuoteData?> =
        combine(this, timedOut) { quote, timeouts -> timeouts[provider] ?: quote }

    /**
     * Settles only once every participating provider is terminal (Success or Error) — never picks a
     * winner while a sibling provider is still [SwapQuoteData.Loading]. See [selectQuote].
     */
    override val quote: Flow<SwapQuoteData?> =
        combine(quotes, selectedProvider) { active, selected ->
            when {
                active == null -> null
                active.any { it is SwapQuoteData.Loading } -> SwapQuoteData.Loading
                else -> selectQuote(active, selected)
            }
        }.distinctUntilChanged()

    override fun selectProvider(provider: SwapProvider) = selectedProvider.update { provider }

    override fun requestRefreshAssets() = swapRepositories.values.forEach { it.requestRefreshAssets() }

    override suspend fun requestRefreshAssetsOnce() =
        coroutineScope {
            swapRepositories.values.map { async { it.requestRefreshAssetsOnce() } }.awaitAll()
            Unit
        }

    override fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        startRound()
        val requested =
            forEachProvider(destinationAsset) { repository, subAsset ->
                repository.requestExactInputQuote(amount, address, refundAddress, subAsset, slippage)
            }
        if (requested.isEmpty()) {
            roundError.update { SwapQuoteData.Error(SwapMode.EXACT_INPUT, SwapPairUnsupportedException()) }
        } else {
            watchSlowProviders(SwapMode.EXACT_INPUT, requested)
        }
    }

    /**
     * Only NEAR quotes exact-output payments, so EXACT_OUTPUT routes to NEAR exclusively. Every other provider is
     * cleared first so a stale sub-quote from a prior round cannot leak into this round's aggregate.
     */
    override fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        startRound()
        val requested =
            requestFromNearOnly(destinationAsset) { repository, subAsset ->
                repository.requestExactOutputQuote(amount, address, refundAddress, subAsset, slippage)
            }
        if (!requested) roundError.update { SwapQuoteData.Error(SwapMode.EXACT_OUTPUT, SwapPairUnsupportedException()) }
    }

    /** Only NEAR swaps into ZEC; every other provider is cleared, as for [requestExactOutputQuote]. */
    override fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: SwapZecAddressSource,
        originAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        startRound()
        val requested =
            requestFromNearOnly(originAsset) { repository, subAsset ->
                repository.requestFlexInputIntoZec(amount, refundAddress, destinationAddress, subAsset, slippage)
            }
        if (!requested) roundError.update { SwapQuoteData.Error(SwapMode.FLEX_INPUT, SwapPairUnsupportedException()) }
    }

    override suspend fun submitDepositTransaction(txId: String, transactionProposal: SwapTransactionProposal) {
        val repository =
            swapRepositories[transactionProposal.quote.provider]
                ?: throw IllegalArgumentException("No repository for provider ${transactionProposal.quote.provider}")
        repository.submitDepositTransaction(txId, transactionProposal)
    }

    override suspend fun checkSwapStatus(swapMetadata: TransactionSwapMetadata): SwapQuoteStatus {
        val provider = SwapProvider.from(swapMetadata.provider)
        val repository =
            swapRepositories[provider]
                ?: throw IllegalArgumentException("No repository for provider $provider")
        return repository.checkSwapStatus(swapMetadata)
    }

    override fun clear() {
        startRound()
        swapRepositories.values.forEach { it.clear() }
    }

    override fun clearQuote() {
        startRound()
        swapRepositories.values.forEach { it.clearQuote() }
    }

    private fun startRound() {
        synchronized(roundLock) {
            round++
            slowProviderJob?.cancel()
            slowProviderJob = null
            selectedProvider.update { null }
            roundError.update { null }
            timedOut.update { emptyMap() }
        }
    }

    /**
     * Once [SLOW_PROVIDER_TIMEOUT] has passed and one of the [providers] asked offered a quote, settles each one
     * still loading as a [SwapQuoteTimeoutException] and cancels its request. Without an offered quote the round
     * keeps waiting for whichever provider answers first, and the watcher ends once no provider is loading. The
     * timeout is applied only while the round it was started for is still current.
     */
    private fun watchSlowProviders(mode: SwapMode, providers: List<SwapProvider>) {
        if (providers.size < 2) return
        val watchedRound = synchronized(roundLock) { round }
        slowProviderJob =
            scope.launch {
                delay(SLOW_PROVIDER_TIMEOUT)
                val repositories =
                    providers.mapNotNull { provider -> swapRepositories[provider]?.let { provider to it } }
                val results =
                    combine(repositories.map { (_, repository) -> repository.quote }) { it.toList() }
                        .first { results ->
                            results.any { it is SwapQuoteData.Success } || results.none { it == SwapQuoteData.Loading }
                        }
                if (results.none { it is SwapQuoteData.Success }) return@launch
                synchronized(roundLock) {
                    if (round != watchedRound) return@launch
                    results.forEachIndexed { index, result ->
                        if (result == SwapQuoteData.Loading) {
                            val (provider, repository) = repositories[index]
                            val timeout = SwapQuoteData.Error(mode, SwapQuoteTimeoutException())
                            timedOut.update { it + (provider to timeout) }
                            repository.clearQuote()
                        }
                    }
                }
            }
    }

    /**
     * Fans a quote request out to every provider that supports [asset]. Each `request` is a non-suspending
     * dispatch that marks its provider [SwapQuoteData.Loading] before returning, so every participant is
     * Loading by the time this returns. Providers that don't support [asset] are cleared rather than left
     * alone, so a stale sub-quote from a previous round can't be mistaken for part of this round once it
     * settles (see [quote]). Returns the providers asked.
     */
    private fun forEachProvider(
        asset: SwapAsset,
        request: (SwapRepository, SwapAsset) -> Unit
    ): List<SwapProvider> =
        swapRepositories.mapNotNull { (provider, repository) ->
            val subAsset = asset.subAssetFor(provider)
            if (subAsset != null) {
                request(repository, subAsset)
                provider
            } else {
                repository.clearQuote()
                null
            }
        }

    /** Asks NEAR alone, clearing every other provider. Returns whether NEAR was asked. */
    private fun requestFromNearOnly(asset: SwapAsset, request: (SwapRepository, SwapAsset) -> Unit): Boolean {
        swapRepositories.forEach { (provider, repository) ->
            if (provider != SwapProvider.NEAR) repository.clearQuote()
        }
        val repository = swapRepositories[SwapProvider.NEAR]
        val subAsset = asset.subAssetFor(SwapProvider.NEAR)
        if (repository == null || subAsset == null) {
            repository?.clearQuote()
            return false
        }
        request(repository, subAsset)
        return true
    }

    /**
     * Picks a winner among fully-settled (non-[SwapQuoteData.Loading]) per-provider results: the user's
     * [selected] provider when it succeeded, otherwise the higher "You get" (received) amount.
     *
     * A [GiftCardAddressNotAllowedException] from any provider wins over every success: the address is
     * rejected as such, so another provider's quote for it must never be auto-selected. Without a success, a
     * quote rejected as a [SwapQuoteMismatchException] is reported ahead of any other error so the mismatch
     * sheet shows.
     */
    private fun selectQuote(quotes: List<SwapQuoteData>, selected: SwapProvider?): SwapQuoteData? {
        val giftCardError =
            quotes.firstOrNull { it is SwapQuoteData.Error && it.exception is GiftCardAddressNotAllowedException }
        if (giftCardError != null) return giftCardError
        val successes = quotes.filterIsInstance<SwapQuoteData.Success>()
        return if (successes.isNotEmpty()) {
            selected?.let { provider -> successes.firstOrNull { it.quote.provider == provider } }
                ?: successes.maxByOrNull { it.quote.amountOutFormatted }
        } else {
            val errors = quotes.filterIsInstance<SwapQuoteData.Error>()
            errors.firstOrNull { it.exception is SwapQuoteMismatchException } ?: errors.firstOrNull()
        }
    }

    /**
     * Merges whatever every provider has loaded so far: a provider still loading or without data never holds
     * the others back, and the merged snapshot is loading while any provider is. Once none is, an error is kept
     * only when the merged data has no usable live prices (the MOB-1923 rule each provider repository applies on
     * its own), so a failed provider never hides another provider's live catalog but the user can still retry
     * when nothing usable loaded.
     */
    private fun mergeAssets(active: List<SwapAssetsData>): SwapAssetsData {
        val withData = active.filter { it.data != null }
        val merged =
            if (withData.isEmpty()) {
                null
            } else {
                withData
                    .flatMap { it.data.orEmpty() }
                    .groupBy { it.swapMergeKey }
                    .flatMap { (_, group) -> mergeGroup(group) }
            }
        val zecAssets = active.mapNotNull { it.zecAsset }
        val result =
            SwapAssetsData(
                data = merged,
                zecAsset = if (zecAssets.isEmpty()) null else CompositeSwapAsset(zecAssets),
                isLoading = active.any { it.isLoading },
            )
        val isErrorShown = !result.isLoading && !result.hasUsableLivePrices
        return result.copy(error = active.firstNotNullOfOrNull { it.error }.takeIf { isErrorShown })
    }

    /**
     * Merges the assets of one (chain, ticker) across providers only. A provider listing several assets under it
     * (such as two USDC tokens of one chain) makes the match ambiguous, so the group is then kept apart, one entry
     * per asset, in catalog order.
     */
    private fun mergeGroup(group: List<SwapAsset>): List<CompositeSwapAsset> {
        val isUnambiguous =
            group
                .groupingBy { it.swapProvider }
                .eachCount()
                .values
                .all { it == 1 }
        return if (isUnambiguous) listOf(CompositeSwapAsset(group)) else group.map { CompositeSwapAsset(listOf(it)) }
    }
}

/** How long a round waits for a slow provider once another provider offered a quote. */
private val SLOW_PROVIDER_TIMEOUT = 15.seconds
