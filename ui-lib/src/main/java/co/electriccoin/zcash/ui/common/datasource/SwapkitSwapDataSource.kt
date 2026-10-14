package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.model.Memo
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.model.SimpleSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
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
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.ResponseWithSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.MathContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/**
 * The [SwapDataSource] of a liquidity provider routed through SwapKit, driven by its [config]. Bound under the
 * provider's qualifier.
 *
 * - [getSupportedTokens] = `/tokens?provider=<namespace>` + `POST /price`, fetched fresh on every call.
 * - [requestQuote] = `/v3/quote` for the provider's routes, then `/v3/swap` with `disableBuildTx` for the
 *   deposit target and memo. The provider sells ZEC with an exact input only: the deposit is a shielded send to
 *   the provider's unified address carrying the swap memo, checked against the request by
 *   [requireSwapkitMemoMatchesRequest] before the quote is offered. The shared transparent vault `/v3/swap`
 *   also names (`targetAddress`) is never deposited to.
 * - [submitDepositTransaction] = no-op: the provider detects the deposit on-chain and there is no submit
 *   endpoint. The deposit transaction id is persisted with the swap metadata instead.
 * - [checkSwapStatus] = `POST /track` keyed by the deposit transaction hash and [SwapkitProviderConfig.trackChainId].
 */
@Suppress("TooManyFunctions")
class SwapkitSwapDataSource(
    private val config: SwapkitProviderConfig,
    private val swapkitApiProvider: SwapkitApiProvider,
    private val tokenIconProvider: TokenIconProvider,
    private val tokenNameProvider: TokenNameProvider,
    private val blockchainProvider: BlockchainProvider,
    private val addressResolver: SwapAddressResolver,
    private val clock: Clock = Clock.System,
) : SwapDataSource {
    /**
     * The identifiers of every asset the last [getSupportedTokens] listed, which tell the memo guard whether a
     * memo naming a token by its bare `CHAIN.TICKER` names exactly one asset. Empty until the list loaded; a quote
     * with such a memo requested before then loads it itself (see [catalogAssetIdsFor]).
     */
    @Volatile
    private var catalogAssetIds: Set<String> = emptySet()

    /** Serialises the `/tokens` loads, so concurrent quotes load a missing catalog once. */
    private val catalogMutex = Mutex()

    override suspend fun getSupportedTokens(): List<SwapAsset> =
        withContext(Dispatchers.Default) {
            val listed = loadCatalog()
            val tokens =
                listed
                    .filterNot { token -> config.excludedIdentifierPrefixes.any { token.identifier.startsWith(it) } }
                    .distinctBy { it.identifier }
            val prices = loadPrices(tokens.map { it.identifier })
            tokens.map { buildSwapAsset(it, prices[it.identifier]) }
        }

    private suspend fun loadCatalog(): List<SwapkitTokenDto> = catalogMutex.withLock { fetchCatalog() }

    private suspend fun fetchCatalog(): List<SwapkitTokenDto> {
        val listed = swapkitApiProvider.getSupportedTokens(config.tokensNamespace).tokens
        catalogAssetIds = listed.mapTo(mutableSetOf()) { it.identifier.uppercase() }
        return listed
    }

    /**
     * The catalog the memo guard checks [memo] against. Only a memo naming its token by a bare `CHAIN.TICKER` needs
     * it: `/tokens` is then loaded when no list has loaded yet, and without a catalog such a memo cannot be
     * verified, so the quote is unusable rather than reported as a mismatch. Any other memo is checked without the
     * catalog, so it never waits for `/tokens`.
     */
    private suspend fun catalogAssetIdsFor(memo: String, buyAssetId: String): Set<String> {
        if (!swapkitMemoNamesBareChainTicker(memo, buyAssetId, config)) return catalogAssetIds
        if (catalogAssetIds.isEmpty()) {
            catalogMutex.withLock { if (catalogAssetIds.isEmpty()) fetchCatalog() }
        }
        return catalogAssetIds.ifEmpty { throw SwapQuoteUnusableException("the asset catalog is empty") }
    }

    private suspend fun loadPrices(identifiers: List<String>): Map<String, BigDecimal> =
        if (identifiers.isEmpty()) {
            emptyMap()
        } else {
            swapkitApiProvider
                .getPrices(identifiers)
                .mapNotNull { dto -> dto.priceUsd?.let { dto.identifier to it } }
                .toMap()
        }

    private fun buildSwapAsset(dto: SwapkitTokenDto, price: BigDecimal?): SwapAsset {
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

    override suspend fun requestQuote(
        swapMode: SwapMode,
        amount: BigDecimal,
        refundAddress: String,
        originAsset: SwapAsset,
        destinationAddress: String,
        destinationAsset: SwapAsset,
        slippage: BigDecimal,
        affiliateAddress: String
    ): SwapQuote {
        addressResolver.requireNoGiftCardSecret(destinationAddress = destinationAddress, refundAddress = refundAddress)
        require(swapMode == SwapMode.EXACT_INPUT) { "${config.provider} does not support $swapMode swaps" }
        require(originAsset.isZCashAsset) { "${config.provider} only sells ZEC" }

        val route =
            requestRoute(
                originAsset = originAsset,
                destinationAsset = destinationAsset,
                amount = amount,
                slippage = slippage,
                refundAddress = refundAddress,
                destinationAddress = destinationAddress
            )
        val swapResponse =
            callSwapkit(originAsset) {
                swapkitApiProvider.buildSwap(
                    SwapkitSwapRequestDto(
                        routeId = route.routeId,
                        sourceAddress = refundAddress,
                        destinationAddress = destinationAddress,
                    )
                )
            }

        val depositTarget = requireDepositTarget(swapResponse)
        return try {
            buildQuote(
                route = route,
                swapResponse = swapResponse,
                depositTarget = depositTarget,
                originAsset = originAsset,
                destinationAsset = destinationAsset,
                refundAddress = refundAddress,
                destinationAddress = destinationAddress,
                slippage = slippage
            )
        } catch (e: SwapQuoteMismatchException) {
            throw e.withQuoteContext(depositAddress = swapResponse.swapId, provider = config.provider.value)
        }
    }

    @Suppress("LongParameterList", "ThrowsCount")
    private suspend fun requestRoute(
        originAsset: SwapAsset,
        destinationAsset: SwapAsset,
        amount: BigDecimal,
        slippage: BigDecimal,
        refundAddress: String,
        destinationAddress: String,
    ): SwapkitRouteDto {
        val quoteResponse =
            callSwapkit(originAsset) {
                swapkitApiProvider.requestQuote(
                    SwapkitQuoteRequestDto(
                        sellAsset = originAsset.assetId,
                        buyAsset = destinationAsset.assetId,
                        sellAmount = amount.toPlainString(),
                        slippage = slippage.toDouble(),
                        providers = config.quoteProviders,
                        sourceAddress = refundAddress,
                        destinationAddress = destinationAddress,
                    )
                )
            }
        val route =
            quoteResponse.routes.firstOrNull { route -> route.providers.any { it in config.quoteProviders } }
                ?: throw quoteResponse.error?.let { errorCodeToException(it, originAsset, cause = null) }
                    ?: SwapRouteNotFoundException()
        if (!route.sellAsset.equals(originAsset.assetId, ignoreCase = true)) {
            throw SwapQuoteMismatchException.Rejected(
                type = SwapQuoteMismatchType.ORIGIN_ASSET,
                message = "Swap route sells ${route.sellAsset} instead of ${originAsset.assetId}"
            )
        }
        if (!route.buyAsset.equals(destinationAsset.assetId, ignoreCase = true)) {
            throw SwapQuoteMismatchException.Rejected(
                type = SwapQuoteMismatchType.DESTINATION_ASSET,
                message = "Swap route buys ${route.buyAsset} instead of ${destinationAsset.assetId}"
            )
        }
        return route
    }

    /**
     * The address and memo the deposit pays: the deposit unified address of `shieldedMemo` and a memo that fits a
     * shielded output, with the `transferWithMemo` hint. Anything else fails closed; the shared vault of
     * `targetAddress` is never a fallback.
     */
    @Suppress("ThrowsCount")
    private fun requireDepositTarget(response: SwapkitSwapResponseDto): DepositTarget {
        if (response.txHint != TX_HINT_TRANSFER_WITH_MEMO) {
            throw SwapQuoteUnusableException("unsupported deposit hint ${response.txHint}")
        }
        val address =
            response.shieldedMemo
                ?.unifiedAddress
                ?.takeIf { it.isNotBlank() }
                ?: throw SwapQuoteUnusableException("no shielded deposit address")
        val memo = response.memo?.takeIf { it.isNotBlank() } ?: throw SwapQuoteUnusableException("no deposit memo")
        if (!Memo.isWithinMaxLength(memo)) {
            throw SwapQuoteUnusableException("the deposit memo exceeds ${Memo.MAX_MEMO_LENGTH_BYTES} bytes")
        }
        return DepositTarget(address = address, memo = memo)
    }

    @Suppress("LongParameterList")
    private suspend fun buildQuote(
        route: SwapkitRouteDto,
        swapResponse: SwapkitSwapResponseDto,
        depositTarget: DepositTarget,
        originAsset: SwapAsset,
        destinationAsset: SwapAsset,
        refundAddress: String,
        destinationAddress: String,
        slippage: BigDecimal,
    ): SwapQuote {
        val minAmountOutFormatted =
            swapResponse.expectedBuyAmountMaxSlippage
                ?: route.expectedBuyAmountMaxSlippage
                ?: throw SwapQuoteUnusableException("no slippage floor")
        requireSwapkitMemoMatchesRequest(
            memo = depositTarget.memo,
            config = config,
            buyAssetId = destinationAsset.assetId,
            destinationAddress = destinationAddress,
            refundAddress = refundAddress,
            minAmountOutFormatted = minAmountOutFormatted,
            catalogAssetIds = catalogAssetIdsFor(depositTarget.memo, destinationAsset.assetId)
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
                fees.filterNot { it.type.equals(FEE_TYPE_INBOUND, ignoreCase = true) }.sumOfUsd(prices),
            affiliateFeeUsd = fees.filter { it.type.equals(FEE_TYPE_AFFILIATE, ignoreCase = true) }.sumOfUsd(prices),
            provider = config.provider,
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            depositAddress = addressResolver.requireUnifiedAddress(depositTarget.address),
            destinationAddress = addressResolver.destinationAddress(destinationAddress, originAsset),
            refundAddress = addressResolver.refundAddress(refundAddress, originAsset),
            amountInFormatted = swapResponse.sellAmount ?: route.sellAmount,
            amountOutFormatted = swapResponse.expectedBuyAmount ?: route.expectedBuyAmount,
            slippage = slippage,
            timestamp = now,
            deadline = deadlineFrom(swapResponse.expiration) ?: (now + DEFAULT_QUOTE_TTL),
            depositMemo = depositTarget.memo,
            swapId = swapResponse.swapId,
            trackingChainId = config.trackChainId,
            minAmountOutFormatted = minAmountOutFormatted,
        )
    }

    /**
     * The USD sum of these fees, priced from [prices], which hold the quote's `meta.assets` prices as well as both
     * sides of the swap. A fee no price is known for cannot be summed; it is logged and left out.
     */
    private fun List<SwapkitFeeDto>.sumOfUsd(prices: Map<String, BigDecimal>): BigDecimal =
        fold(BigDecimal.ZERO) { total, fee ->
            val amount = fee.amount ?: return@fold total
            val price = fee.asset?.let { prices[it.uppercase()] }
            if (price == null) {
                Twig.warn { "${config.provider} fee ${fee.type} in ${fee.asset} has no USD price and is left out" }
                return@fold total
            }
            total + amount.multiply(price, MathContext.DECIMAL128)
        }

    /** No-op: the provider detects the deposit on-chain; the transaction id is kept with the swap metadata. */
    override suspend fun submitDepositTransaction(txHash: String, depositAddress: String) = Unit

    /**
     * Tracks the deposit by its transaction id. `/track` echoes neither the quote nor its USD prices, so the
     * slippage, the deadline and the affiliate fee come from [swapMetadata] and the USD values from the loaded
     * asset prices. A deposit `/track` has not seen yet answers `not_started` with blank assets and a zero amount:
     * the status is then built from [swapMetadata], and every missing field keeps the saved value, or stays unset
     * when none was saved. A deposit still unseen once the persisted deadline plus [UNSEEN_DEPOSIT_GRACE] has
     * passed is reported as expired rather than failed: the memo carries no expiry, so the provider may still
     * execute it. Expired is terminal, so background polling stops, but the transaction detail screen checks the
     * status again whenever it is opened and saves what `/track` reports then, so a late swap still ends up shown
     * as completed or refunded.
     */
    override suspend fun checkSwapStatus(
        swapMetadata: TransactionSwapMetadata,
        supportedTokens: List<SwapAsset>
    ): SwapQuoteStatus {
        val depositTxId = checkNotNull(swapMetadata.depositTxId) { "The swap has no deposit transaction to track" }
        val response =
            swapkitApiProvider.track(
                SwapkitTrackRequestDto(
                    hash = depositTxId,
                    chainId = swapMetadata.chainId ?: config.trackChainId
                )
            )
        val originAsset =
            response.fromAsset.nonBlank()?.let { supportedTokens.requireAsset(it) }
                ?: supportedTokens.requireAsset(swapMetadata.origin)
        val destinationAsset =
            response.toAsset.nonBlank()?.let { supportedTokens.requireAsset(it) }
                ?: supportedTokens.requireAsset(swapMetadata.destination)
        val deadline = swapMetadata.statusDeadline()
        val status = mapStatus(response.status, deadline)
        val depositedAmount = response.fromAmount.positive()
        val amountIn = depositedAmount ?: swapMetadata.amountInFormatted
        val amountOut = response.toAmount.positive() ?: swapMetadata.amountOutFormatted

        return SwapkitSwapQuoteStatus(
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            depositAddress = addressResolver.depositAddress(swapMetadata.depositAddress, originAsset),
            destinationAddress =
                (response.toAddress.nonBlank() ?: swapMetadata.destinationAddress)
                    ?.let { addressResolver.destinationAddress(it, originAsset) },
            status = status,
            amountInFormatted = amountIn,
            amountInUsd = amountIn?.toUsd(originAsset),
            amountOutFormatted = amountOut,
            amountOutUsd = amountOut.toUsd(destinationAsset),
            amountInFee = swapMetadata.affiliateFee ?: BigDecimal.ZERO,
            maxSlippage = swapMetadata.slippage ?: BigDecimal.ZERO,
            depositedAmountFormatted = depositedAmount,
            refundedFormatted = response.toAmount.positive().takeIf { status == SwapStatus.REFUNDED },
            timestamp = swapMetadata.lastUpdated,
            deadline = deadline,
        )
    }

    private fun List<SwapAsset>.requireAsset(assetId: String): SwapAsset =
        find { it.assetId.equals(assetId, ignoreCase = true) } ?: throw AssetNotFoundException(assetId)

    private fun List<SwapAsset>.requireAsset(asset: SimpleSwapAsset): SwapAsset =
        find { it.isSame(token = asset.tokenTicker, chain = asset.chainTicker) }
            ?: throw AssetNotFoundException("${asset.chainTicker}.${asset.tokenTicker}")

    private fun String?.nonBlank(): String? = this?.takeIf { it.isNotBlank() }

    private fun BigDecimal?.positive(): BigDecimal? = this?.takeIf { it.signum() > 0 }

    private fun BigDecimal.toUsd(asset: SwapAsset): BigDecimal =
        multiply(asset.usdPrice ?: BigDecimal.ZERO, MathContext.DECIMAL128)

    private fun TransactionSwapMetadata.statusDeadline(): Instant =
        (deadline ?: lastUpdated.plusSeconds(DEFAULT_QUOTE_TTL_SECONDS)).toKotlinInstant()

    private fun mapStatus(status: String?, deadline: Instant): SwapStatus =
        when (status?.lowercase()) {
            "completed" -> SwapStatus.SUCCESS
            "refunded" -> SwapStatus.REFUNDED
            "failed" -> SwapStatus.FAILED
            "swapping" -> SwapStatus.PROCESSING
            STATUS_NOT_STARTED if clock.now() > deadline + UNSEEN_DEPOSIT_GRACE -> SwapStatus.EXPIRED
            else -> SwapStatus.PENDING
        }

    /**
     * Runs a SwapKit call of a quote request, mapping the error codes SwapKit answers with to the exceptions the
     * quote error screen tells apart.
     */
    private suspend fun <T> callSwapkit(originAsset: SwapAsset, block: suspend () -> T): T =
        try {
            block()
        } catch (e: ResponseWithSwapkitErrorException) {
            throw e.error.error?.let { errorCodeToException(it, originAsset, e) } ?: e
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

    private data class DepositTarget(
        val address: String,
        val memo: String,
    )
}

private const val TX_HINT_TRANSFER_WITH_MEMO = "transferWithMemo"

private const val FEE_TYPE_AFFILIATE = "affiliate"

/** The fee of the deposit transaction on the sell chain, which the wallet already pays as the proposal fee. */
private const val FEE_TYPE_INBOUND = "inbound"

private const val STATUS_NOT_STARTED = "not_started"

private const val ERROR_SWAP_SIZE_EXCEEDED = "swapSizeExceeded"

private const val ERROR_RATE_LIMIT_EXCEEDED = "rateLimitExceeded"

private val AMOUNT_TOO_SMALL_ERRORS = setOf("sellAssetAmountTooSmall", "sellAmountTooSmall", "amountTooSmall")

private val NO_ROUTE_ERRORS = setOf("noRoutesFound", "noQuotesFound", "invalidRoute")

private val ADDRESS_ERRORS = setOf("invalidSourceAddress", "invalidDestinationAddress", "invalidAddress")

/** The deadline when `/v3/swap` echoes no expiration: the live-measured route lifetime. */
private val DEFAULT_QUOTE_TTL = 75.minutes

private val DEFAULT_QUOTE_TTL_SECONDS = DEFAULT_QUOTE_TTL.inWholeSeconds

/**
 * How long past its deadline a deposit `/track` has not seen is still awaited: a shielded deposit can sit in the
 * mempool until it is mined or expires, and the provider observes it a few blocks later.
 */
private val UNSEEN_DEPOSIT_GRACE = 60.minutes
