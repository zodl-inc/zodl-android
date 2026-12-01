package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.Memo
import co.electriccoin.lightwallet.client.health.OhttpHealthCenter
import co.electriccoin.lightwallet.client.health.runOhttpOperation
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.model.SimpleSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.isSame
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitFeeDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitQuoteRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitRouteDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapQuote
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokenDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackStatus
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.MathContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/**
 * The data source of every liquidity provider routed through SwapKit, each driven by its [SwapkitProviderConfig] of
 * [configs]. One instance serves them all.
 *
 * - [getSupportedTokens] = `/tokens?provider=<namespace>` + `POST /price` for one provider. The provider's token
 *   list is reused for [TOKEN_LIST_TTL_MINUTES], and one `/price` batch names the offered identifiers of every
 *   provider whose list has loaded and serves them all for [PRICE_BATCH_TTL_SECONDS], so the providers' catalogs
 *   refreshing in the same cycle share one `/price` call (see [loadPrices]). A failed call is never reused.
 * - [requestQuotes] = one `/v3/quote` per pair of assets asked about (normally one), naming the `quoteProviders` of
 *   every provider asked about it, then, for each provider
 *   that answered with a route, `/v3/swap` with `disableBuildTx` for the deposit targets and memo of its route.
 *   Every such provider sells ZEC with an exact input only: the deposit is one transaction paying the exact input
 *   to the provider's shared transparent vault (`inboundAddress`) without a memo, plus a zero-valued shielded note
 *   to the provider's unified address (`shieldedMemo.unifiedAddress`) carrying the swap memo, which is checked
 *   against the request by [requireSwapkitMemoMatchesRequest] with that provider's config before the quote is
 *   offered.
 * - There is no deposit submission: the provider detects the deposit on-chain and there is no submit endpoint. The
 *   deposit transaction id is persisted with the swap metadata instead.
 * - [checkSwapStatus] = `POST /track` keyed by the deposit transaction hash and the provider's
 *   [SwapkitProviderConfig.trackChainId].
 */
@Suppress("TooManyFunctions")
class SwapkitSwapDataSource(
    private val configs: List<SwapkitProviderConfig>,
    private val swapkitApiProvider: SwapkitApiProvider,
    private val tokenIconProvider: TokenIconProvider,
    private val tokenNameProvider: TokenNameProvider,
    private val blockchainProvider: BlockchainProvider,
    private val addressResolver: SwapAddressResolver,
    private val clock: Clock = Clock.System,
) {
    /** The providers this data source quotes, in the order of [configs]. */
    val providers: List<SwapProvider> = configs.map { it.provider }

    private val catalogs: Map<SwapProvider, ProviderCatalog> = configs.associate { it.provider to ProviderCatalog() }

    /** The last `/price` batch, read and written under [priceBatchMutex]. */
    private var priceBatch: PriceBatch? = null

    private val priceBatchMutex = Mutex()

    @Throws(OhttpSwapkitErrorException::class)
    suspend fun getSupportedTokens(provider: SwapProvider): List<SwapAsset> =
        withContext(Dispatchers.Default) {
            val config = configFor(provider)
            val tokens = loadOfferedTokens(config)
            val prices = loadPrices(tokens.map { it.identifier })
            tokens.map { buildSwapAsset(config, it, prices[it.identifier]) }
        }

    /**
     * The provider's offered tokens: its last `/tokens` list while younger than [TOKEN_LIST_TTL_MINUTES], else a new
     * one.
     */
    private suspend fun loadOfferedTokens(config: SwapkitProviderConfig): List<SwapkitTokenDto> {
        val catalog = catalogOf(config)
        return catalog.mutex.withLock {
            val listing = catalog.listing
            if (listing != null && clock.now() - listing.loadedAt < TOKEN_LIST_TTL_MINUTES.minutes) {
                listing.offeredTokens
            } else {
                fetchCatalog(config)
            }
        }
    }

    private suspend fun fetchCatalog(config: SwapkitProviderConfig): List<SwapkitTokenDto> {
        val listed = swapkitApiProvider.getSupportedTokens(config.tokensNamespace).tokens
        val offered =
            listed
                .filter { token -> config.offers(token.identifier) }
                .distinctBy { it.identifier }
        catalogOf(config).listing =
            TokenListing(
                assetIds = listed.mapTo(mutableSetOf()) { it.identifier.uppercase() },
                offeredTokens = offered,
                loadedAt = clock.now()
            )
        return offered
    }

    /**
     * The catalog the memo guard checks [memo] against. Only a memo naming its token by a bare `CHAIN.TICKER` needs
     * it: the provider's `/tokens` is then loaded when no list has loaded yet, and without a catalog such a memo
     * cannot be verified, so the quote is unusable rather than reported as a mismatch. Any other memo is checked
     * without the catalog, so it never waits for `/tokens`.
     */
    private suspend fun catalogAssetIdsFor(
        config: SwapkitProviderConfig,
        memo: String,
        buyAssetId: String
    ): Set<String> {
        val catalog = catalogOf(config)
        if (!swapkitMemoNamesBareChainTicker(memo, buyAssetId, config)) return catalog.assetIds
        if (catalog.assetIds.isEmpty()) {
            catalog.mutex.withLock { if (catalog.assetIds.isEmpty()) fetchCatalog(config) }
        }
        return catalog.assetIds.ifEmpty { throw SwapQuoteUnusableException("the asset catalog is empty") }
    }

    /**
     * The USD prices of [identifiers]. The last `/price` batch answers while it is younger than
     * [PRICE_BATCH_TTL_SECONDS] and named every one of them; otherwise one `/price` call asks for [identifiers]
     * together with the offered identifiers of every other provider whose token list has loaded, so the next provider
     * refreshing in the same cycle is served from that batch. [priceBatchMutex] serialises the calls, so providers
     * refreshing at once wait for one batch rather than each sending their own.
     */
    private suspend fun loadPrices(identifiers: List<String>): Map<String, BigDecimal> {
        if (identifiers.isEmpty()) return emptyMap()
        return priceBatchMutex.withLock {
            val last = priceBatch
            if (last != null &&
                clock.now() - last.loadedAt < PRICE_BATCH_TTL_SECONDS.seconds &&
                last.identifiers.containsAll(identifiers)
            ) {
                return@withLock last.prices
            }
            val batch =
                (identifiers + catalogs.values.flatMap { catalog -> catalog.offeredTokens.map { it.identifier } })
                    .distinct()
            val prices =
                swapkitApiProvider
                    .getPrices(batch)
                    .mapNotNull { dto -> dto.priceUsd?.let { dto.identifier to it } }
                    .toMap()
            priceBatch = PriceBatch(identifiers = batch.toSet(), prices = prices, loadedAt = clock.now())
            prices
        }
    }

    private fun buildSwapAsset(config: SwapkitProviderConfig, dto: SwapkitTokenDto, price: BigDecimal?): SwapAsset {
        val chainTicker = dto.identifier.substringBefore('.')
        val tokenTicker = dto.ticker ?: dto.symbol ?: dto.identifier.substringAfter('.').substringBefore('-')
        return SwapkitSwapAsset(
            provider = config.provider,
            tokenTicker = tokenTicker,
            tokenName = tokenNameProvider.getName(tokenTicker),
            tokenIcon = tokenIconProvider.getIcon(tokenTicker),
            blockchain = blockchainProvider.getBlockchain(chainTicker),
            usdPrice = price,
            assetId = dto.identifier,
            decimals = dto.decimals,
        )
    }

    /**
     * Quotes selling [amount] ZEC with every provider of [pairs]. SwapKit identifies assets the same way for every
     * provider, so the providers asked about the same two identifiers share one `/v3/quote` naming every one of their
     * `quoteProviders`; providers whose catalogs name the asset by different identifiers (different contracts) get a
     * `/v3/quote` per pair, run concurrently. Each route returned is assigned to a provider of its request by
     * `route.providers` (see [assignRoutes]).
     *
     * Returns the result of every provider that answered with a route: its quote, or why that quote cannot be
     * offered. A provider without a route has no entry. A request whose providers got no route at all fails with a
     * mapped SwapKit error code, else [SwapRouteNotFoundException]: when another request answered, each of its
     * providers' entries is that failure; when none did, the first failure is thrown instead.
     *
     * Throws [GiftCardAddressNotAllowedException], before anything is sent to SwapKit, when [refundAddress] or
     * [destinationAddress] is a gift card link.
     *
     * A quote is an explicit user request: its OHTTP calls are attributed to it (see [runOhttpOperation]), and it
     * counts as failed when it throws or when no provider's quote could be offered, such as when every `/v3/swap`
     * failed.
     */
    @Throws(
        OhttpSwapkitErrorException::class,
        QuoteLowAmountException::class,
        GiftCardAddressNotAllowedException::class
    )
    suspend fun requestQuotes(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: String,
        pairs: Map<SwapProvider, SwapkitQuotePair>,
        slippage: BigDecimal,
    ): Map<SwapProvider, Result<SwapQuote>> =
        OhttpHealthCenter.shared.runOhttpOperation(isFailure = { results -> results.values.none { it.isSuccess } }) {
            requestQuotesAttributed(
                amount = amount,
                refundAddress = refundAddress,
                destinationAddress = destinationAddress,
                pairs = pairs,
                slippage = slippage
            )
        }

    private suspend fun requestQuotesAttributed(
        amount: BigDecimal,
        refundAddress: String,
        destinationAddress: String,
        pairs: Map<SwapProvider, SwapkitQuotePair>,
        slippage: BigDecimal,
    ): Map<SwapProvider, Result<SwapQuote>> {
        addressResolver.requireNoGiftCardSecret(destinationAddress = destinationAddress, refundAddress = refundAddress)
        requireZecSellingPairs(pairs)
        val request =
            QuotesRequest(
                amount = amount,
                refundAddress = refundAddress,
                destinationAddress = destinationAddress,
                slippage = slippage
            )
        val groups =
            pairs.entries
                .groupBy({ (_, pair) -> pair.assetIds }, { (provider, pair) -> provider to pair })
                .values
                .map { it.toMap() }
        val outcomes =
            coroutineScope {
                groups.map { group -> async { catching { requestGroupQuotes(group, request) } } }.awaitAll()
            }
        if (outcomes.none { it.isSuccess }) throw outcomes.firstNotNullOf { it.exceptionOrNull() }
        return groups
            .zip(outcomes)
            .flatMap { (group, outcome) ->
                outcome.fold(
                    onSuccess = { it.toList() },
                    onFailure = { failure -> group.keys.map { provider -> provider to Result.failure(failure) } }
                )
            }.toMap()
    }

    /** Every provider of [pairs] must be routed through SwapKit and sell ZEC. */
    private fun requireZecSellingPairs(pairs: Map<SwapProvider, SwapkitQuotePair>) {
        require(pairs.isNotEmpty()) { "No SwapKit provider was asked for a quote" }
        pairs.forEach { (provider, pair) ->
            configFor(provider)
            require(pair.originAsset.isZCashAsset) { "$provider only sells ZEC" }
        }
    }

    /**
     * The quotes of one `/v3/quote` asking every provider of [group], which all name the same two SwapKit
     * identifiers. Fails when none of them got a route.
     */
    private suspend fun requestGroupQuotes(
        group: Map<SwapProvider, SwapkitQuotePair>,
        request: QuotesRequest,
    ): Map<SwapProvider, Result<SwapQuote>> {
        val pair = group.values.first()
        val quoteProviders = group.keys.flatMap { configFor(it).quoteProviders }.distinct()
        val quoteResponse =
            callSwapkit(pair.originAsset) {
                swapkitApiProvider.requestQuote(
                    SwapkitQuoteRequestDto(
                        sellAsset = pair.originAsset.assetId,
                        buyAsset = pair.destinationAsset.assetId,
                        sellAmount = request.amount.toPlainString(),
                        slippage = request.slippage.toDouble(),
                        providers = quoteProviders,
                        sourceAddress = request.refundAddress,
                        destinationAddress = request.destinationAddress,
                    )
                )
            }
        val routes = assignRoutes(quoteResponse.routes).filter { (config, _) -> config.provider in group }
        if (routes.isEmpty()) {
            throw quoteResponse.error?.let { errorCodeToException(it, pair.originAsset, cause = null) }
                ?: SwapRouteNotFoundException()
        }
        return coroutineScope {
            routes
                .map { (config, route) ->
                    async {
                        config.provider to
                            catching { requestProviderQuote(config, route, group.getValue(config.provider), request) }
                    }
                }.awaitAll()
                .toMap()
        }
    }

    /**
     * The route each provider is quoted with: only a route whose `providers` name exactly one configured provider is
     * used, so no route is ever claimed by two providers, and each provider takes the first such route naming it.
     */
    private fun assignRoutes(routes: List<SwapkitRouteDto>): List<Pair<SwapkitProviderConfig, SwapkitRouteDto>> =
        routes
            .mapNotNull { route ->
                configs
                    .singleOrNull { config -> route.providers.any { it in config.quoteProviders } }
                    ?.let { config -> config to route }
            }.distinctBy { (config, _) -> config.provider }

    /** The quote of the [route] SwapKit returned for [config]'s provider: `/v3/swap`, then the memo guard. */
    private suspend fun requestProviderQuote(
        config: SwapkitProviderConfig,
        route: SwapkitRouteDto,
        pair: SwapkitQuotePair,
        request: QuotesRequest,
    ): SwapQuote {
        requireRouteMatchesPair(route, pair)
        val swapResponse =
            callSwapkit(pair.originAsset) {
                swapkitApiProvider.buildSwap(
                    SwapkitSwapRequestDto(
                        routeId = route.routeId,
                        sourceAddress = request.refundAddress,
                        destinationAddress = request.destinationAddress,
                    )
                )
            }

        val depositTarget = requireDepositTarget(swapResponse)
        return try {
            buildQuote(
                config = config,
                route = route,
                swapResponse = swapResponse,
                depositTarget = depositTarget,
                pair = pair,
                request = request
            )
        } catch (e: SwapQuoteMismatchException) {
            throw e.withQuoteContext(depositAddress = swapResponse.swapId, provider = config.provider.value)
        }
    }

    private fun requireRouteMatchesPair(route: SwapkitRouteDto, pair: SwapkitQuotePair) {
        if (!route.sellAsset.equals(pair.originAsset.assetId, ignoreCase = true)) {
            throw SwapQuoteMismatchException.Rejected(
                type = SwapQuoteMismatchType.ORIGIN_ASSET,
                message = "Swap route sells ${route.sellAsset} instead of ${pair.originAsset.assetId}"
            )
        }
        if (!route.buyAsset.equals(pair.destinationAsset.assetId, ignoreCase = true)) {
            throw SwapQuoteMismatchException.Rejected(
                type = SwapQuoteMismatchType.DESTINATION_ASSET,
                message = "Swap route buys ${route.buyAsset} instead of ${pair.destinationAsset.assetId}"
            )
        }
    }

    /**
     * The addresses and memo the deposit pays, with the `transferWithMemo` hint: the vault of `inboundAddress` the
     * value is paid to, the unified address of `shieldedMemo` the zero-valued memo note is paid to, and a memo that
     * fits a shielded output. Anything missing fails closed: a deposit without the vault output is ignored by the
     * provider, so no quote is offered without `inboundAddress`, and `targetAddress` is never a fallback for it.
     */
    @Suppress("ThrowsCount")
    private fun requireDepositTarget(response: SwapkitSwapResponseDto): DepositTarget {
        if (response.txHint != TX_HINT_TRANSFER_WITH_MEMO) {
            throw SwapQuoteUnusableException("unsupported deposit hint ${response.txHint}")
        }
        val vaultAddress =
            response.inboundAddress?.takeIf { it.isNotBlank() }
                ?: throw SwapQuoteUnusableException("no deposit vault address")
        val memoAddress =
            response.shieldedMemo
                ?.unifiedAddress
                ?.takeIf { it.isNotBlank() }
                ?: throw SwapQuoteUnusableException("no shielded memo note address")
        val memo = response.memo?.takeIf { it.isNotBlank() } ?: throw SwapQuoteUnusableException("no deposit memo")
        if (!Memo.isWithinMaxLength(memo)) {
            throw SwapQuoteUnusableException("the deposit memo exceeds ${Memo.MAX_MEMO_LENGTH_BYTES} bytes")
        }
        return DepositTarget(vaultAddress = vaultAddress, memoAddress = memoAddress, memo = memo)
    }

    private suspend fun buildQuote(
        config: SwapkitProviderConfig,
        route: SwapkitRouteDto,
        swapResponse: SwapkitSwapResponseDto,
        depositTarget: DepositTarget,
        pair: SwapkitQuotePair,
        request: QuotesRequest,
    ): SwapQuote {
        val originAsset = pair.originAsset
        val destinationAsset = pair.destinationAsset
        val minAmountOutFormatted =
            swapResponse.expectedBuyAmountMaxSlippage
                ?: route.expectedBuyAmountMaxSlippage
                ?: throw SwapQuoteUnusableException("no slippage floor")
        requireSwapkitMemoMatchesRequest(
            memo = depositTarget.memo,
            config = config,
            buyAssetId = destinationAsset.assetId,
            destinationAddress = request.destinationAddress,
            refundAddress = request.refundAddress,
            minAmountOutFormatted = minAmountOutFormatted,
            catalogAssetIds = catalogAssetIdsFor(config, depositTarget.memo, destinationAsset.assetId)
        )

        val metaPrices =
            (swapResponse.meta ?: route.meta)
                ?.assets
                ?.mapNotNull { asset -> asset.price?.let { asset.asset.uppercase() to it } }
                ?.toMap()
                .orEmpty()
        val originUsdPrice = metaPrices[originAsset.assetId.uppercase()] ?: originAsset.usdPrice ?: BigDecimal.ZERO
        val destinationUsdPrice =
            metaPrices[destinationAsset.assetId.uppercase()] ?: destinationAsset.usdPrice ?: BigDecimal.ZERO
        val prices =
            metaPrices +
                mapOf(
                    originAsset.assetId.uppercase() to originUsdPrice,
                    destinationAsset.assetId.uppercase() to destinationUsdPrice
                )
        val fees = swapResponse.fees ?: route.fees
        val now = clock.now()
        return SwapkitSwapQuote(
            originUsdPrice = originUsdPrice,
            destinationUsdPrice = destinationUsdPrice,
            providerFeesUsd =
                fees.filterNot { it.type.equals(FEE_TYPE_INBOUND, ignoreCase = true) }.sumOfUsd(config, prices),
            affiliateFeeUsd =
                fees.filter { it.type.equals(FEE_TYPE_AFFILIATE, ignoreCase = true) }.sumOfUsd(config, prices),
            provider = config.provider,
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            depositAddress = addressResolver.requireTransparentAddress(depositTarget.vaultAddress),
            destinationAddress = addressResolver.destinationAddress(request.destinationAddress, originAsset),
            refundAddress = addressResolver.refundAddress(request.refundAddress, originAsset),
            amountInFormatted = swapResponse.sellAmount ?: route.sellAmount,
            amountOutFormatted = swapResponse.expectedBuyAmount ?: route.expectedBuyAmount,
            slippage = request.slippage,
            timestamp = now,
            deadline = deadlineFrom(swapResponse.expiration) ?: (now + DEFAULT_QUOTE_TTL_MINUTES.minutes),
            depositMemo = depositTarget.memo,
            depositMemoAddress = addressResolver.requireUnifiedAddress(depositTarget.memoAddress),
            swapId = swapResponse.swapId,
            trackingChainId = config.trackChainId,
            minAmountOutFormatted = minAmountOutFormatted,
        )
    }

    /**
     * The USD sum of these fees, priced from [prices], which hold the quote's `meta.assets` prices as well as both
     * sides of the swap. A fee no price is known for cannot be summed; it is logged and left out.
     */
    private fun List<SwapkitFeeDto>.sumOfUsd(
        config: SwapkitProviderConfig,
        prices: Map<String, BigDecimal>
    ): BigDecimal =
        fold(BigDecimal.ZERO) { total, fee ->
            val amount = fee.amount ?: return@fold total
            val price = fee.asset?.let { prices[it.uppercase()] }
            if (price == null) {
                Twig.warn { "${config.provider} fee ${fee.type} in ${fee.asset} has no USD price and is left out" }
                return@fold total
            }
            total + amount.multiply(price, MathContext.DECIMAL128)
        }

    /**
     * Tracks the deposit by its transaction id, with the chain id of the provider [swapMetadata] names. The status
     * is built from [swapMetadata] alone until `/track` describes the swap: the assets, the addresses, the amounts
     * and their USD values at the quote's prices are the ones saved when the deposit was sent, and every value
     * not saved stays unset. `/track` answers with the deposit transaction alone until the provider observes it
     * (see [describedSwap]), and reports a hash it has not indexed as `txNotFound` (see [trackDeposit]); either
     * answer, whatever its status, leaves the swap pending, or expired once the persisted deadline plus
     * [UNSEEN_DEPOSIT_GRACE_MINUTES] has passed: the memo carries no expiry, so the provider may still execute it.
     * Expired is terminal, so background polling stops, but the transaction detail screen checks the status again
     * whenever it is opened and saves what `/track` reports then, so a late swap still ends up shown as completed or
     * refunded.
     *
     * A swap saved with an outcome (completed, refunded or failed, see [hasOutcome]) never moves back: an answer
     * that does not report an outcome, whether it describes no swap (an indexer outage or a pruned hash answers
     * `txNotFound`) or describes one still in progress, is ignored, and the status is the saved one with the saved
     * assets and amounts, the refunded amount included. An answer reporting an outcome is still used, so a swap may
     * move between outcomes.
     *
     * Once `/track` describes the swap to the destination asset, its status, the asset sold and the amounts it
     * reports are used, every missing one keeping the saved value. `/track` echoes neither the quote nor its USD
     * prices, so the slippage, the deadline and the fees always come from [swapMetadata]; the USD value received is
     * the saved quote-time value scaled to the amount actually received, and the USD values fall back to the loaded
     * asset prices only on a record saved without them. Both assets are resolved by the identifiers the record
     * saved, by ticker and chain on a record saved without them. The fees are the swap's total fees saved at
     * submit, the network fee and every itemised provider fee the review screen showed, else the affiliate fee of
     * a record saved without them.
     */
    @Throws(OhttpSwapkitErrorException::class, AssetNotFoundException::class)
    suspend fun checkSwapStatus(
        swapMetadata: TransactionSwapMetadata,
        supportedTokens: List<SwapAsset>
    ): SwapQuoteStatus {
        val config = configFor(SwapProvider.from(swapMetadata.provider))
        val depositTxId = checkNotNull(swapMetadata.depositTxId) { "The swap has no deposit transaction to track" }
        val response =
            trackDeposit(
                SwapkitTrackRequestDto(
                    hash = depositTxId,
                    chainId = swapMetadata.chainId ?: config.trackChainId
                )
            )
        val destinationAsset = supportedTokens.requireAsset(swapMetadata.destinationAssetId, swapMetadata.destination)
        val deadline = swapMetadata.statusDeadline()
        val swap =
            response
                ?.describedSwap(destinationAsset.assetId)
                ?.takeUnless { it.isRegressionOf(swapMetadata.status, deadline) }
        val originAsset =
            swap?.fromAsset?.let { supportedTokens.requireAsset(it) }
                ?: supportedTokens.requireAsset(swapMetadata.originAssetId, swapMetadata.origin)
        val status = swap?.let { mapStatus(it.status, deadline) } ?: unreportedStatus(swapMetadata.status, deadline)
        val isRefunded = status == SwapStatus.REFUNDED
        val amountIn = swap?.depositedAmount ?: swapMetadata.amountInFormatted
        val amountOut = swap?.receivedAmount?.takeUnless { isRefunded } ?: swapMetadata.amountOutFormatted

        return SwapkitSwapQuoteStatus(
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            depositAddress = addressResolver.depositAddress(swapMetadata.depositAddress, originAsset),
            destinationAddress =
                (swap?.toAddress?.takeUnless { isRefunded } ?: swapMetadata.destinationAddress)
                    ?.let { addressResolver.destinationAddress(it, originAsset) },
            status = status,
            amountInFormatted = amountIn,
            amountInUsd = swapMetadata.amountInUsd ?: amountIn?.toUsd(originAsset),
            amountOutFormatted = amountOut,
            amountOutUsd = swapMetadata.amountOutUsdOf(amountOut) ?: amountOut.toUsd(destinationAsset),
            amountInFee = swapMetadata.feesInOriginAsset(),
            maxSlippage = swapMetadata.slippage ?: BigDecimal.ZERO,
            depositedAmountFormatted = swap?.depositedAmount,
            refundedFormatted = swapMetadata.refundedAmountOf(swap, status),
            timestamp = swapMetadata.lastUpdated,
            deadline = deadline,
        )
    }

    /**
     * The `/track` answer for the deposit, or null when SwapKit answers [ERROR_TX_NOT_FOUND]: it has not indexed
     * the hash, as for a deposit saved although its submission failed, a deposit that expired unmined, or one just
     * broadcast. Such a deposit is read like a deposit-only answer, so it still expires once the deadline plus
     * [UNSEEN_DEPOSIT_GRACE_MINUTES] has passed. The answer is logged as a warning with the hash and the chain id, as
     * it is also what a hash sent in the wrong form gets. Every other error is rethrown, a gateway rejection logged
     * first (see [warnIfGatewayRejection]).
     */
    @Throws(OhttpSwapkitErrorException::class)
    private suspend fun trackDeposit(request: SwapkitTrackRequestDto): SwapkitTrackResponseDto? =
        try {
            swapkitApiProvider.track(request)
        } catch (e: OhttpSwapkitErrorException) {
            if (e.error?.error != ERROR_TX_NOT_FOUND) throw e.warnIfGatewayRejection()
            Twig.warn { "SwapKit has not indexed deposit ${request.hash} on chain ${request.chainId} (txNotFound)" }
            null
        }

    private fun List<SwapAsset>.requireAsset(assetId: String): SwapAsset =
        find { it.assetId.equals(assetId, ignoreCase = true) } ?: throw AssetNotFoundException(assetId)

    /**
     * The asset a swap record saved: by the provider's [assetId] when the record has one and the list holds it, as
     * two assets may share a ticker and a chain, else the first asset of the saved ticker and chain, which is all a
     * record written before the identifiers were saved has.
     */
    private fun List<SwapAsset>.requireAsset(assetId: String?, asset: SimpleSwapAsset): SwapAsset =
        assetId?.let { id -> find { it.assetId.equals(id, ignoreCase = true) } }
            ?: find { it.isSame(token = asset.tokenTicker, chain = asset.chainTicker) }
            ?: throw AssetNotFoundException("${asset.chainTicker}.${asset.tokenTicker}")

    /**
     * The saved quote-time USD value of the amount received, scaled to [amountOut] by its ratio to the quoted
     * amount, so a swap paying out more or less than quoted shows the value of what it paid at the quote's price.
     * Without a saved quoted amount (records written before it existed) the saved value is used as it is.
     */
    private fun TransactionSwapMetadata.amountOutUsdOf(amountOut: BigDecimal): BigDecimal? {
        val savedUsd = amountOutUsd ?: return null
        val quoted = quotedAmountOutFormatted?.takeIf { it.signum() > 0 }
        return if (quoted == null || amountOut.compareTo(quoted) == 0) {
            savedUsd
        } else {
            savedUsd.multiply(amountOut, MathContext.DECIMAL128).divide(quoted, MathContext.DECIMAL128)
        }
    }

    /**
     * The amount a swap with [status] refunded: the one [swap] reports, else the one saved with a swap saved as
     * refunded, which an answer that no longer reports the refund keeps; null for every other status.
     */
    private fun TransactionSwapMetadata.refundedAmountOf(swap: SwapkitTrackedSwap?, status: SwapStatus): BigDecimal? =
        if (status == SwapStatus.REFUNDED) swap?.receivedAmount ?: refundedAmountFormatted else null

    private fun BigDecimal.toUsd(asset: SwapAsset): BigDecimal =
        multiply(asset.usdPrice ?: BigDecimal.ZERO, MathContext.DECIMAL128)

    private fun TransactionSwapMetadata.statusDeadline(): Instant =
        (deadline ?: lastUpdated.plusSeconds(DEFAULT_QUOTE_TTL_MINUTES.minutes.inWholeSeconds)).toKotlinInstant()

    /** The total fees saved with the swap in ZEC, else the saved affiliate fee, else zero. */
    private fun TransactionSwapMetadata.feesInOriginAsset(): BigDecimal =
        totalFees.takeIf { it.value > 0 }?.convertZatoshiToZec() ?: affiliateFee ?: BigDecimal.ZERO

    /** A `/track` answer describing only the deposit: the swap waits for the provider until the deadline passes. */
    private fun depositOnlyStatus(deadline: Instant): SwapStatus =
        if (isUnseenPastDeadline(deadline)) SwapStatus.EXPIRED else SwapStatus.PENDING

    /** Whether this answer reports no outcome for a swap saved with [savedStatus], an outcome it would take back. */
    private fun SwapkitTrackedSwap.isRegressionOf(savedStatus: SwapStatus, deadline: Instant): Boolean =
        savedStatus.hasOutcome && !mapStatus(status, deadline).hasOutcome

    /**
     * The status of a swap no answer describes: the saved one when it is an outcome (see [hasOutcome]), else the
     * status of a deposit the provider has not reported on (see [depositOnlyStatus]).
     */
    private fun unreportedStatus(savedStatus: SwapStatus, deadline: Instant): SwapStatus =
        if (savedStatus.hasOutcome) savedStatus else depositOnlyStatus(deadline)

    /** Whether the swap ended with an outcome the provider reported, which a later answer never takes back. */
    private val SwapStatus.hasOutcome: Boolean
        get() = this == SwapStatus.SUCCESS || this == SwapStatus.REFUNDED || this == SwapStatus.FAILED

    private fun isUnseenPastDeadline(deadline: Instant): Boolean =
        clock.now() > deadline + UNSEEN_DEPOSIT_GRACE_MINUTES.minutes

    private fun mapStatus(status: SwapkitTrackStatus?, deadline: Instant): SwapStatus =
        when (status) {
            SwapkitTrackStatus.COMPLETED -> SwapStatus.SUCCESS

            SwapkitTrackStatus.REFUNDED -> SwapStatus.REFUNDED

            SwapkitTrackStatus.FAILED -> SwapStatus.FAILED

            SwapkitTrackStatus.SWAPPING -> SwapStatus.PROCESSING

            SwapkitTrackStatus.NOT_STARTED -> depositOnlyStatus(deadline)

            SwapkitTrackStatus.PENDING,
            SwapkitTrackStatus.UNKNOWN,
            null -> SwapStatus.PENDING
        }

    /**
     * Runs a SwapKit call of a quote request, mapping the error codes SwapKit answers with to typed exceptions. The
     * quote error screen shows its own copy only for [QuoteLowAmountException]; the others share the generic quote
     * error copy and only tell the failure apart in logs, tests and the error priority of the quote selection.
     *
     * The gateway's own `429` (its abuse fuse, without a SwapKit body) is a [SwapRateLimitedException] like
     * SwapKit's `rateLimitExceeded`. A gateway rejection (see [isGatewayRejection]) is a gateway or key problem, not
     * the user's: it is logged and rethrown as it is, so the quote screen shows its generic copy.
     */
    private suspend fun <T> callSwapkit(originAsset: SwapAsset, block: suspend () -> T): T =
        try {
            block()
        } catch (e: OhttpSwapkitErrorException) {
            throw if (e.isGatewayRejection) {
                e.warnIfGatewayRejection()
            } else {
                e.error?.error?.let { errorCodeToException(it, originAsset, e) } ?: e.rateLimitedOrSelf()
            }
        }

    private fun OhttpSwapkitErrorException.rateLimitedOrSelf(): Exception =
        if (status == HTTP_TOO_MANY_REQUESTS) SwapRateLimitedException(this) else this

    /**
     * [this], logged as a warning first when it is a gateway rejection: the gateway, which injects the API key,
     * refused the call or SwapKit refused the key, so Maya stays unavailable until the gateway is fixed.
     */
    private fun OhttpSwapkitErrorException.warnIfGatewayRejection(): OhttpSwapkitErrorException =
        also {
            if (isGatewayRejection) {
                Twig.warn(this) { "SwapKit gateway rejected $url with HTTP $status (gateway or API key problem)" }
            }
        }

    private fun errorCodeToException(code: String, originAsset: SwapAsset, cause: Throwable?): Exception? =
        when (code) {
            in AMOUNT_TOO_SMALL_ERRORS -> {
                QuoteLowAmountException(asset = originAsset, amount = null, amountFormatted = null)
            }

            in NO_ROUTE_ERRORS -> {
                SwapRouteNotFoundException(cause)
            }

            in ADDRESS_ERRORS -> {
                SwapAddressRejectedException(code, cause)
            }

            ERROR_SWAP_SIZE_EXCEEDED -> {
                SwapSizeExceededException(cause)
            }

            ERROR_RATE_LIMIT_EXCEEDED -> {
                SwapRateLimitedException(cause)
            }

            else -> {
                null
            }
        }

    /**
     * The provider's "do not deposit after" time from `/v3/swap`, or null when absent so the caller falls back
     * to the measured route lifetime. Epoch values above 1e12 are read as milliseconds, else as seconds.
     */
    @Suppress("MagicNumber")
    private fun deadlineFrom(expiration: BigDecimal?): Instant? {
        val epoch = expiration?.toLong() ?: return null
        return if (epoch > 1_000_000_000_000L) Instant.fromEpochMilliseconds(epoch) else Instant.fromEpochSeconds(epoch)
    }

    private fun configFor(provider: SwapProvider): SwapkitProviderConfig =
        configs.firstOrNull { it.provider == provider }
            ?: throw IllegalArgumentException("$provider is not routed through SwapKit")

    private fun catalogOf(config: SwapkitProviderConfig): ProviderCatalog = catalogs.getValue(config.provider)

    /**
     * One provider's `/tokens` state: its last [listing], replaced as a whole so a reader never sees parts of two
     * lists. Its [assetIds] are empty until the list loaded; a quote with a bare `CHAIN.TICKER` memo requested before
     * then loads it itself (see [catalogAssetIdsFor]). [mutex] serialises the provider's `/tokens` loads, so concurrent
     * callers load a missing catalog once.
     */
    private class ProviderCatalog {
        @Volatile
        var listing: TokenListing? = null

        val mutex = Mutex()

        val assetIds: Set<String>
            get() = listing?.assetIds.orEmpty()

        val offeredTokens: List<SwapkitTokenDto>
            get() = listing?.offeredTokens.orEmpty()
    }

    /**
     * A provider's `/tokens` list loaded at [loadedAt] and reused for [TOKEN_LIST_TTL_MINUTES]. [assetIds] are the
     * identifiers of every asset it listed, which tell the memo guard whether a memo naming a token by its bare
     * `CHAIN.TICKER` names exactly one asset; [offeredTokens] are the tokens the wallet offers of it.
     */
    private class TokenListing(
        val assetIds: Set<String>,
        val offeredTokens: List<SwapkitTokenDto>,
        val loadedAt: Instant,
    )

    /** A `/price` batch: the [prices] of [identifiers] loaded at [loadedAt]. */
    private class PriceBatch(
        val identifiers: Set<String>,
        val prices: Map<String, BigDecimal>,
        val loadedAt: Instant,
    )

    private data class QuotesRequest(
        val amount: BigDecimal,
        val refundAddress: String,
        val destinationAddress: String,
        val slippage: BigDecimal,
    )

    private data class DepositTarget(
        val vaultAddress: String,
        val memoAddress: String,
        val memo: String,
    )
}

private const val TX_HINT_TRANSFER_WITH_MEMO = "transferWithMemo"

private const val FEE_TYPE_AFFILIATE = "affiliate"

/** The fee of the deposit transaction on the sell chain, which the wallet already pays as the proposal fee. */
private const val FEE_TYPE_INBOUND = "inbound"

private const val ERROR_SWAP_SIZE_EXCEEDED = "swapSizeExceeded"

private const val ERROR_RATE_LIMIT_EXCEEDED = "rateLimitExceeded"

/** SwapKit's error for a missing or revoked API key, which only the gateway sends. */
private const val ERROR_API_KEY_INVALID = "apiKeyInvalid"

private const val HTTP_UNAUTHORIZED = 401

private const val HTTP_FORBIDDEN = 403

/** The status of SwapKit's `rateLimitExceeded` and of the gateway's abuse fuse, which has no SwapKit body. */
private const val HTTP_TOO_MANY_REQUESTS = 429

/**
 * Whether the gateway or SwapKit refused the call itself rather than the request: a `401`, a `403` (the gateway's
 * answer outside its allowlist), or SwapKit's [ERROR_API_KEY_INVALID]. The app sends no key, so none of these is the
 * user's to fix.
 */
private val OhttpSwapkitErrorException.isGatewayRejection: Boolean
    get() = status == HTTP_UNAUTHORIZED || status == HTTP_FORBIDDEN || error?.error == ERROR_API_KEY_INVALID

/** The `/track` error for a transaction hash SwapKit has not indexed. */
private const val ERROR_TX_NOT_FOUND = "txNotFound"

private val AMOUNT_TOO_SMALL_ERRORS = setOf("sellAssetAmountTooSmall", "sellAmountTooSmall", "amountTooSmall")

private val NO_ROUTE_ERRORS = setOf("noRoutesFound", "noQuotesFound", "invalidRoute")

private val ADDRESS_ERRORS = setOf("invalidSourceAddress", "invalidDestinationAddress", "invalidAddress")

/**
 * How long a provider's `/tokens` list is reused. The list changes rarely; the prices are what the periodic asset
 * refresh keeps current.
 */
private const val TOKEN_LIST_TTL_MINUTES = 10

/**
 * How long a `/price` batch serves the providers it named. Shorter than the SwapKit asset refresh interval, so each
 * refresh cycle asks once and the providers refreshing in the same cycle share that call.
 */
private const val PRICE_BATCH_TTL_SECONDS = 30

/** The deadline when `/v3/swap` echoes no expiration: the live-measured route lifetime. */
private const val DEFAULT_QUOTE_TTL_MINUTES = 75

/**
 * How long past its deadline a deposit `/track` has not seen is still awaited: a shielded deposit can sit in the
 * mempool until it is mined or expires, and the provider observes it a few blocks later.
 */
private const val UNSEEN_DEPOSIT_GRACE_MINUTES = 60

/** The assets one SwapKit-routed provider is asked to quote a swap between. */
data class SwapkitQuotePair(
    val originAsset: SwapAsset,
    val destinationAsset: SwapAsset,
)

/** The SwapKit identifiers of the pair: the providers whose pairs share them are asked by one `/v3/quote`. */
private val SwapkitQuotePair.assetIds: Pair<String, String>
    get() = originAsset.assetId.uppercase() to destinationAsset.assetId.uppercase()

/** The outcome of [block] as a [Result]; a cancellation is rethrown rather than captured. */
@Suppress("TooGenericExceptionCaught")
private suspend fun <T> catching(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
