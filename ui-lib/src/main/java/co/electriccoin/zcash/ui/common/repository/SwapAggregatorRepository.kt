package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.SwapPairUnsupportedException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteTimeoutException
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.CompositeSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.subAssetFor
import co.electriccoin.zcash.ui.common.model.swapContract
import co.electriccoin.zcash.ui.common.model.swapIdentifier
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
 * Aggregates the quote sources — NEAR and SwapKit, which routes several providers (Maya) — behind the same
 * interface. Assets that stand for the same token across providers — the same SwapKit identifier, or the same
 * (chain, ticker) where an identifier is not exposed (see [mergeGroup]) — are merged into a single
 * [CompositeSwapAsset]; a quote request goes to every source with a provider whose sub-asset the composite has, each
 * source resolving its own ZEC address; [quotes] concatenates the sources' results, one per provider that answered,
 * the better "You get" across all of them is auto-selected and [selectProvider] lets the UI override it. A source
 * still loading [SLOW_PROVIDER_TIMEOUT_SECONDS] into a round, once another source offered a quote, is settled as a
 * [SwapQuoteTimeoutException] so it cannot hold the offered quote back. Submission, status and support requests of
 * a swap go to the source that owns its provider. See `docs/SwapKit Spec (Maya DEX).md`.
 *
 * Only NEAR swaps into ZEC and quotes exact-output payments; every other provider sells ZEC with an exact
 * input.
 */
interface SwapAggregatorRepository : SwapRepository {
    /**
     * Identifies the current quote round. Every quote request, [clear] and [clearQuote] starts a new one, so work
     * started for a round, such as building the deposit of its quote, can tell whether its result still belongs to
     * the round on screen.
     */
    val round: Long

    /**
     * Drops [provider]'s quote from [round] while that round is current, because its deposit could not be built:
     * [quotes] no longer lists it, [quote] selects the best remaining one, and a selection of [provider] is reset.
     * Returns whether the quote was dropped: false once another round started, when [provider] has no quote in the
     * round (it never answered with one, or it was dropped already), so a fallback chain ends instead of trying the
     * failing provider again, and when no other provider has a quote in the round, so the last quote is never dropped
     * and [quote] never falls back to another provider's error while the failure is shown.
     */
    suspend fun dropQuote(provider: SwapProvider, round: Long): Boolean
}

@Suppress("TooManyFunctions")
class SwapAggregatorRepositoryImpl(
    private val sources: List<SwapRepository>,
    /**
     * Backs [assets]' `stateIn` sharing. Overridable only so unit tests can inject an eager test dispatcher at
     * *construction* time — the `stateIn` call below runs during property initialization, so mutating this
     * after construction (the [SwapRepositoryImpl] pattern) would be too late to affect it.
     */
    internal val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
) : SwapAggregatorRepository {
    override val providers: List<SwapProvider> = sources.flatMap { it.providers }

    private val selectedProvider = MutableStateFlow<SwapProvider?>(null)

    /**
     * The aggregate's own result of the current round, set when no source can serve the request at all so the
     * round still settles instead of leaving every source idle.
     */
    private val roundError = MutableStateFlow<SwapQuoteData.Error?>(null)

    /**
     * The sources of the current round settled as a [SwapQuoteTimeoutException] in place of their own results, by
     * their index in [sources].
     */
    private val timedOut = MutableStateFlow<Map<Int, SwapQuoteData.Error>>(emptyMap())

    private var slowSourceJob: Job? = null

    /**
     * Whether the current round was started by [clear] or [clearQuote], or by a request still being dispatched: the
     * sources are cleared or asked one after another, so while it is set [quotes] is `null` whatever they hold, and
     * no source's leftover result from the round before is ever shown on its own. A request lifts it once every
     * source it asked is loading.
     */
    private val isRoundHidden = MutableStateFlow(false)

    /** The providers whose quotes [dropQuote] dropped from the current round. */
    private val droppedProviders = MutableStateFlow<Set<SwapProvider>>(emptySet())

    /**
     * Identifies the current round; [startRound] bumps it under [roundLock], so a slow-source watcher of an
     * earlier round that is already past its last suspension point cannot apply its timeout to this one.
     */
    private var currentRound = 0L

    override val round: Long
        get() = synchronized(roundLock) { currentRound }

    private val roundLock = Any()

    override val assets: StateFlow<SwapAssetsData> =
        combine(sources.map { it.assets }) { snapshots -> mergeAssets(snapshots.toList()) }
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = mergeAssets(sources.map { it.assets.value })
            )

    /**
     * The results of every source participating in the current round, concatenated: one per provider that
     * answered, without the quotes [dropQuote] dropped; `null` if no source participates or the round is hidden
     * (see [isRoundHidden]). A cold combine over the
     * sources' state, so a new collector always reads the current round and never a value replayed from an earlier
     * one.
     */
    override val quotes: Flow<List<SwapQuoteData>?> =
        combine(
            combine(sources.mapIndexed { index, source -> source.quotes.sourceResults(index) }) { it.toList() },
            roundError,
            droppedProviders,
            isRoundHidden
        ) { results, error, dropped, isHidden ->
            val kept = results.filterNotNull().flatten().filterNot { it.isQuoteOfAny(dropped) }
            (kept + listOfNotNull(error)).ifEmpty { null }.takeUnless { isHidden }
        }.distinctUntilChanged()

    private fun SwapQuoteData.isQuoteOfAny(providers: Set<SwapProvider>): Boolean =
        this is SwapQuoteData.Success && quote.provider in providers

    private fun Flow<List<SwapQuoteData>?>.sourceResults(index: Int): Flow<List<SwapQuoteData>?> =
        combine(this, timedOut) { results, timeouts -> timeouts[index]?.let(::listOf) ?: results }

    /**
     * Settles only once every participating source is terminal (Success or Error) — never picks a winner while a
     * sibling is still [SwapQuoteData.Loading]. See [selectSwapQuote].
     */
    override val quote: Flow<SwapQuoteData?> =
        combine(quotes, selectedProvider) { all, selected -> selectSwapQuote(all, selected) }.distinctUntilChanged()

    override fun selectProvider(provider: SwapProvider) = selectedProvider.update { provider }

    /**
     * Reads the round's quotes first, which suspends, so the round is checked again under [roundLock]: a quote read
     * from an earlier round is never dropped from a later one.
     */
    override suspend fun dropQuote(provider: SwapProvider, round: Long): Boolean {
        val quoted =
            quotes
                .first()
                .orEmpty()
                .filterIsInstance<SwapQuoteData.Success>()
                .map { it.quote.provider }
        val hasNextQuote = provider in quoted && quoted.any { it != provider }
        return synchronized(roundLock) {
            val isDropped = hasNextQuote && round == currentRound && provider !in droppedProviders.value
            if (isDropped) {
                droppedProviders.update { it + provider }
                selectedProvider.update { selected -> selected.takeUnless { it == provider } }
            }
            isDropped
        }
    }

    override fun requestRefreshAssets() = sources.forEach { it.requestRefreshAssets() }

    override suspend fun requestRefreshAssetsOnce() =
        coroutineScope {
            sources.map { async { it.requestRefreshAssetsOnce() } }.awaitAll()
            Unit
        }

    override fun requestExactInputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        val round = startRound()
        val requested =
            forEachSource(destinationAsset) { source, sourceAsset ->
                source.requestExactInputQuote(amount, address, refundAddress, sourceAsset, slippage)
            }
        if (requested.isEmpty()) {
            roundError.update { SwapQuoteData.Error(SwapMode.EXACT_INPUT, SwapPairUnsupportedException()) }
        } else {
            watchSlowSources(SwapMode.EXACT_INPUT, requested)
        }
        showRound(round)
    }

    /**
     * Only NEAR quotes exact-output payments, so EXACT_OUTPUT routes to NEAR's source exclusively. Every other source
     * is cleared first so a stale sub-quote from a prior round cannot leak into this round's aggregate.
     */
    override fun requestExactOutputQuote(
        amount: BigDecimal,
        address: String,
        refundAddress: SwapZecAddressSource,
        destinationAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        val round = startRound()
        val requested =
            requestFromNearOnly(destinationAsset) { source, subAsset ->
                source.requestExactOutputQuote(amount, address, refundAddress, subAsset, slippage)
            }
        if (!requested) roundError.update { SwapQuoteData.Error(SwapMode.EXACT_OUTPUT, SwapPairUnsupportedException()) }
        showRound(round)
    }

    /** Only NEAR swaps into ZEC; every other source is cleared, as for [requestExactOutputQuote]. */
    override fun requestFlexInputIntoZec(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: SwapZecAddressSource,
        originAsset: SwapAsset,
        slippage: BigDecimal
    ) {
        val round = startRound()
        val requested =
            requestFromNearOnly(originAsset) { source, subAsset ->
                source.requestFlexInputIntoZec(amount, refundAddress, destinationAddress, subAsset, slippage)
            }
        if (!requested) roundError.update { SwapQuoteData.Error(SwapMode.FLEX_INPUT, SwapPairUnsupportedException()) }
        showRound(round)
    }

    override suspend fun submitDepositTransaction(txId: String, transactionProposal: SwapTransactionProposal) =
        sourceOf(transactionProposal.quote.provider).submitDepositTransaction(txId, transactionProposal)

    override suspend fun checkSwapStatus(swapMetadata: TransactionSwapMetadata): SwapQuoteStatus =
        sourceOf(SwapProvider.from(swapMetadata.provider)).checkSwapStatus(swapMetadata)

    /** The source that quotes [provider], which also submits and tracks its swaps. */
    private fun sourceOf(provider: SwapProvider): SwapRepository =
        sources.firstOrNull { provider in it.providers }
            ?: throw IllegalArgumentException("No repository for provider $provider")

    override fun clear() {
        startRound()
        sources.forEach { it.clear() }
    }

    override fun clearQuote() {
        startRound()
        sources.forEach { it.clearQuote() }
    }

    /** Starts a new round, hidden (see [isRoundHidden]) until a request shows it, and returns its id. */
    private fun startRound(): Long =
        synchronized(roundLock) {
            isRoundHidden.update { true }
            currentRound++
            slowSourceJob?.cancel()
            slowSourceJob = null
            selectedProvider.update { null }
            roundError.update { null }
            timedOut.update { emptyMap() }
            droppedProviders.update { emptySet() }
            currentRound
        }

    /** Shows round [round], once its request asked every source, unless another round started meanwhile. */
    private fun showRound(round: Long) =
        synchronized(roundLock) {
            if (round == currentRound) isRoundHidden.update { false }
        }

    /**
     * Once [SLOW_PROVIDER_TIMEOUT_SECONDS] has passed and either one of the [requested] sources offered a quote or
     * NEAR's source settled with an error, settles each one still loading as a [SwapQuoteTimeoutException] and
     * cancels its request: neither a quote nor NEAR's error waits on a hung source. Another source's error alone
     * never cuts NEAR short, so a slow NEAR quote still arrives as it did without the other sources, and the watcher
     * ends once no source is loading. The timeout is applied only while the round it was started for is still
     * current, and only to a source still loading when re-read after the trigger: the combined snapshot can lag a
     * source that settled in the meantime, and [roundLock] cannot be held across that suspending read, so it is taken
     * right after it.
     */
    private fun watchSlowSources(mode: SwapMode, requested: List<Int>) {
        if (requested.size < 2) return
        val watchedRound = round
        val nearPosition = requested.indexOfFirst { index -> SwapProvider.NEAR in sources[index].providers }
        slowSourceJob =
            scope.launch {
                delay(SLOW_PROVIDER_TIMEOUT_SECONDS.seconds)
                val settled =
                    combine(requested.map { index -> sources[index].quote }) { it.toList() }
                        .first { results ->
                            results.any { it is SwapQuoteData.Success } ||
                                results.getOrNull(nearPosition) is SwapQuoteData.Error ||
                                results.none { it == SwapQuoteData.Loading }
                        }
                if (settled.none { it == SwapQuoteData.Loading }) return@launch
                val results = requested.map { index -> sources[index].quote.first() }
                synchronized(roundLock) {
                    if (currentRound != watchedRound) return@launch
                    results.forEachIndexed { position, result ->
                        if (result == SwapQuoteData.Loading) {
                            val index = requested[position]
                            val timeout = SwapQuoteData.Error(mode, SwapQuoteTimeoutException())
                            timedOut.update { it + (index to timeout) }
                            sources[index].clearQuote()
                        }
                    }
                }
            }
    }

    /**
     * Sends a quote request to every source with a provider that serves [asset], handing it the part of [asset] its
     * providers quote (see [assetFor]). Each `request` is a non-suspending dispatch that marks its source
     * [SwapQuoteData.Loading] before returning, so every participant is Loading by the time this returns. Sources
     * that don't serve [asset] are cleared rather than left alone, so a stale result from a previous round can't be
     * mistaken for part of this round once it settles (see [quote]). Returns the indices of the sources asked.
     */
    private fun forEachSource(
        asset: SwapAsset,
        request: (SwapRepository, SwapAsset) -> Unit
    ): List<Int> =
        sources.mapIndexedNotNull { index, source ->
            val sourceAsset = asset.assetFor(source)
            if (sourceAsset != null) {
                request(source, sourceAsset)
                index
            } else {
                source.clearQuote()
                null
            }
        }

    /**
     * The part of [this] the providers of [source] quote: the one sub-asset of a single provider, a composite of
     * several providers' sub-assets, or null when none of its providers serves it.
     */
    private fun SwapAsset.assetFor(source: SwapRepository): SwapAsset? {
        val subAssets = source.providers.mapNotNull { subAssetFor(it) }
        return subAssets.singleOrNull() ?: subAssets.takeIf { it.isNotEmpty() }?.let(::CompositeSwapAsset)
    }

    /** Asks NEAR's source alone, clearing every other source. Returns whether NEAR was asked. */
    private fun requestFromNearOnly(asset: SwapAsset, request: (SwapRepository, SwapAsset) -> Unit): Boolean {
        val nearSource = sources.firstOrNull { SwapProvider.NEAR in it.providers }
        sources.forEach { source -> if (source !== nearSource) source.clearQuote() }
        val subAsset = asset.subAssetFor(SwapProvider.NEAR)
        if (nearSource == null || subAsset == null) {
            nearSource?.clearQuote()
            return false
        }
        request(nearSource, subAsset)
        return true
    }

    /**
     * Merges whatever every source has loaded so far: a source still loading or without data never holds the
     * others back, and the merged snapshot is loading while any source is. A source's ZEC that is a composite of
     * its providers' ZEC assets is unpacked, so the merged ZEC holds one sub-asset per provider.
     *
     * NEAR's catalog keeps the behaviour it has on its own: its assets are listed as they are, and its error is
     * always carried, so the form shows it with its retry. Any other source's error is kept, once nothing is loading,
     * only when the merged data has no usable live prices (the MOB-1923 rule each provider catalog applies on its
     * own), and a source that failed that way lists only its priced assets next to a live one (see
     * [withoutStaleUnpricedAssets]), so nothing it can't quote is offered.
     */
    private fun mergeAssets(snapshots: List<SwapAssetsData>): SwapAssetsData {
        val nearIndex = sources.indexOfFirst { SwapProvider.NEAR in it.providers }
        val active =
            snapshots.withoutStaleUnpricedAssets().mapIndexed { index, snapshot ->
                if (index == nearIndex) snapshots[index] else snapshot
            }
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
        val zecAssets =
            active
                .mapNotNull { it.zecAsset }
                .flatMap { zecAsset -> (zecAsset as? CompositeSwapAsset)?.assets ?: listOf(zecAsset) }
        return SwapAssetsData(
            data = merged,
            zecAsset = if (zecAssets.isEmpty()) null else CompositeSwapAsset(zecAssets),
            isLoading = active.any { it.isLoading },
        ).withErrorOf(active).let { snapshot ->
            val nearError = snapshots.getOrNull(nearIndex)?.error
            if (nearError == null) snapshot else snapshot.copy(error = nearError)
        }
    }

    /**
     * Merges the assets of one (chain, ticker) across providers. SwapKit assets merge by their [swapIdentifier], so
     * different contracts sharing a ticker stay apart. Any other asset (NEAR's) joins the one SwapKit entry it
     * stands for: the one with its [swapContract] when it exposes one that an entry shares, else by (chain, ticker)
     * alone with an entry that does not expose a different contract. It is kept apart when that is ambiguous —
     * several entries it could join, or another asset of its provider that would join the same one — and no entry
     * ever holds two assets of one provider. Entries and their sub-assets keep catalog order.
     */
    private fun mergeGroup(group: List<SwapAsset>): List<CompositeSwapAsset> {
        val entries =
            group
                .filter { it.swapIdentifier != null }
                .groupBy { it.swapIdentifier }
                .values
                .flatMap { sameIdentifier ->
                    if (sameIdentifier.isOfDistinctProviders()) listOf(sameIdentifier) else sameIdentifier.map(::listOf)
                }.map { it.toMutableList() }
        val others = group.filter { it.swapIdentifier == null }
        val targets = others.map { asset -> entries.entryFor(asset) }
        others.forEachIndexed { index, asset ->
            val target = targets[index] ?: return@forEachIndexed
            val isContested =
                others.indices.any { other ->
                    other != index && others[other].swapProvider == asset.swapProvider && targets[other] === target
                }
            if (!isContested) target += asset
        }
        val alone = others.filter { asset -> entries.none { entry -> entry.any { it === asset } } }.map(::listOf)
        val position = group.withIndex().associate { (index, asset) -> asset to index }
        return (entries + alone)
            .map { members -> members.sortedBy { position[it] } }
            .sortedBy { members -> position[members.first()] }
            .map(::CompositeSwapAsset)
    }

    /** The one entry [asset] can join: by its contract when an entry shares it, else by (chain, ticker). */
    private fun List<MutableList<SwapAsset>>.entryFor(asset: SwapAsset): MutableList<SwapAsset>? {
        val contract = asset.swapContract
        val byContract = filter { entry -> contract != null && entry.first().swapContract.equals(contract, true) }
        val candidates =
            byContract.ifEmpty { filter { entry -> contract == null || entry.first().swapContract == null } }
        return candidates
            .singleOrNull()
            ?.takeIf { entry -> entry.none { it.swapProvider == asset.swapProvider } }
    }

    private fun List<SwapAsset>.isOfDistinctProviders(): Boolean = distinctBy { it.swapProvider }.size == size
}

/** How long a round waits for a slow source once another source offered a quote. */
private const val SLOW_PROVIDER_TIMEOUT_SECONDS = 15
