package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.GiftCardAddressNotAllowedException
import co.electriccoin.zcash.ui.common.datasource.SwapPairUnsupportedException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.subAssetFor
import co.electriccoin.zcash.ui.common.model.swapMergeKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.math.BigDecimal

/**
 * Aggregates several provider-specific [SwapRepository]s (NEAR + Maya) behind the same interface. Assets that
 * resolve to the same (chain, ticker) across providers are merged into a single [CompositeSwapAsset]; a quote
 * request fans out to every provider whose composite has a sub-asset for the pair; the better "You get" is
 * auto-selected and [selectProvider] lets the UI override it. See `docs/SwapKit Spec (Maya DEX).md`.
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
        combine(swapRepositories.values.map { it.quote } + roundError) { quotes ->
            quotes.filterNotNull().ifEmpty { null }
        }.distinctUntilChanged()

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
        refundAddress: String,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        startRound()
        val requested =
            forEachProvider(destinationAsset) { repository, subAsset ->
                repository.requestExactInputQuote(amount, address, refundAddress, subAsset, slippage)
            }
        if (!requested) roundError.update { SwapQuoteData.Error(SwapMode.EXACT_INPUT, SwapPairUnsupportedException()) }
    }

    /**
     * Only NEAR quotes exact-output payments, so EXACT_OUTPUT routes to NEAR exclusively. Every other provider is
     * cleared first so a stale sub-quote from a prior round cannot leak into this round's aggregate.
     */
    override fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: String,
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
        destinationAddress: String,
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
        selectedProvider.update { null }
        roundError.update { null }
        swapRepositories.values.forEach { it.clear() }
    }

    override fun clearQuote() {
        selectedProvider.update { null }
        roundError.update { null }
        swapRepositories.values.forEach { it.clearQuote() }
    }

    private fun startRound() {
        selectedProvider.update { null }
        roundError.update { null }
    }

    /**
     * Fans a quote request out to every provider that supports [asset]. Each `request` is a non-suspending
     * dispatch that marks its provider [SwapQuoteData.Loading] before returning, so every participant is
     * Loading by the time this returns. Providers that don't support [asset] are cleared rather than left
     * alone, so a stale sub-quote from a previous round can't be mistaken for part of this round once it
     * settles (see [quote]). Returns whether any provider was asked.
     */
    private fun forEachProvider(asset: SwapAsset, request: (SwapRepository, SwapAsset) -> Unit): Boolean {
        var requested = false
        swapRepositories.forEach { (provider, repository) ->
            val subAsset = asset.subAssetFor(provider)
            if (subAsset != null) {
                request(repository, subAsset)
                requested = true
            } else {
                repository.clearQuote()
            }
        }
        return requested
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
    private fun mergeAssets(snapshots: List<SwapAssetsData?>): SwapAssetsData {
        val active = snapshots.filterNotNull()
        val withData = active.filter { it.data != null }
        val merged =
            if (withData.isEmpty()) {
                null
            } else {
                withData
                    .flatMap { it.data.orEmpty() }
                    .groupBy { it.swapMergeKey }
                    .map { (_, group) -> CompositeSwapAsset(group) }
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
}
