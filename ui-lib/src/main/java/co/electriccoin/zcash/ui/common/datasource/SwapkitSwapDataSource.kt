package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.model.Memo
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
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
 *   deposit target and memo. A shielded-memo provider sells ZEC with an exact input only: the deposit is a
 *   shielded send to the provider's unified address carrying the swap memo, checked against the request by
 *   [requireSwapkitMemoMatchesRequest] before the quote is offered.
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
) : SwapDataSource {
    override suspend fun getSupportedTokens(): List<SwapAsset> =
        withContext(Dispatchers.Default) {
            val tokens =
                swapkitApiProvider
                    .getSupportedTokens(config.tokensNamespace)
                    .tokens
                    .filterNot { token -> config.excludedIdentifierPrefixes.any { token.identifier.startsWith(it) } }
                    .distinctBy { it.identifier }
            val prices = loadPrices(tokens.map { it.identifier })
            tokens.map { buildSwapAsset(it, prices[it.identifier]) }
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
        require(swapMode == SwapMode.EXACT_INPUT || (config.supportsExactOutput && swapMode == SwapMode.EXACT_OUTPUT)) {
            "${config.provider} does not support $swapMode swaps"
        }
        require(!config.isSellZecOnly || originAsset.isZCashAsset) { "${config.provider} only sells ZEC" }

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
     * The address and memo the deposit pays. A shielded-memo provider must name a deposit unified address and a
     * memo that fits a shielded output, with the `transferWithMemo` hint; anything else fails closed.
     */
    @Suppress("ThrowsCount")
    private fun requireDepositTarget(response: SwapkitSwapResponseDto): DepositTarget {
        if (!config.requiresShieldedMemoDeposit) {
            val address =
                response.targetAddress?.takeIf { it.isNotBlank() }
                    ?: throw SwapQuoteUnusableException("no deposit address")
            return DepositTarget(address = address, memo = response.memo.orEmpty())
        }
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
        if (config.requiresShieldedMemoDeposit) {
            requireSwapkitMemoMatchesRequest(
                memo = depositTarget.memo,
                config = config,
                buyAssetId = destinationAsset.assetId,
                destinationAddress = destinationAddress,
                refundAddress = refundAddress,
                minAmountOutFormatted = minAmountOutFormatted
            )
        }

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
        val now = Clock.System.now()
        return SwapkitSwapQuote(
            originUsdPrice = originUsdPrice,
            destinationUsdPrice = destinationUsdPrice,
            providerFeesUsd = fees.sumOfUsd(prices),
            affiliateFeeUsd = fees.filter { it.type.equals(FEE_TYPE_AFFILIATE, ignoreCase = true) }.sumOfUsd(prices),
            provider = config.provider,
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            depositAddress = depositAddress(depositTarget.address, originAsset),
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

    private suspend fun depositAddress(address: String, originAsset: SwapAsset) =
        if (config.requiresShieldedMemoDeposit) {
            addressResolver.requireUnifiedAddress(address)
        } else {
            addressResolver.depositAddress(address, originAsset)
        }

    private fun List<SwapkitFeeDto>.sumOfUsd(prices: Map<String, BigDecimal>): BigDecimal =
        fold(BigDecimal.ZERO) { total, fee ->
            val amount = fee.amount ?: return@fold total
            val price = fee.asset?.let { prices[it.uppercase()] } ?: return@fold total
            total + amount.multiply(price, MathContext.DECIMAL128)
        }

    /** No-op: the provider detects the deposit on-chain; the transaction id is kept with the swap metadata. */
    override suspend fun submitDepositTransaction(txHash: String, depositAddress: String) = Unit

    /**
     * Tracks the deposit by its transaction id. `/track` echoes neither the quote nor its USD prices, so the
     * slippage, the deadline and the affiliate fee come from [swapMetadata] and the USD values from the loaded
     * asset prices.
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
        val originAsset = supportedTokens.requireAsset(response.fromAsset)
        val destinationAsset = supportedTokens.requireAsset(response.toAsset)
        val status = mapStatus(response.status)
        val amountIn = response.fromAmount ?: BigDecimal.ZERO
        val amountOut = response.toAmount ?: swapMetadata.amountOutFormatted

        return SwapkitSwapQuoteStatus(
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            depositAddress = addressResolver.depositAddress(swapMetadata.depositAddress, originAsset),
            destinationAddress =
                response.toAddress
                    ?.let { addressResolver.destinationAddress(it, originAsset) }
                    ?: DynamicSwapAddress(swapMetadata.depositAddress),
            status = status,
            amountInFormatted = amountIn,
            amountInUsd = amountIn.toUsd(originAsset),
            amountOutFormatted = amountOut,
            amountOutUsd = amountOut.toUsd(destinationAsset),
            amountInFee = swapMetadata.affiliateFee ?: BigDecimal.ZERO,
            maxSlippage = swapMetadata.slippage ?: BigDecimal.ZERO,
            depositedAmountFormatted = response.fromAmount,
            refundedFormatted = response.toAmount.takeIf { status == SwapStatus.REFUNDED },
            timestamp = swapMetadata.lastUpdated,
            deadline = swapMetadata.statusDeadline(),
        )
    }

    private fun List<SwapAsset>.requireAsset(assetId: String?): SwapAsset =
        find { it.assetId.equals(assetId, ignoreCase = true) } ?: throw AssetNotFoundException(assetId ?: "unknown")

    private fun BigDecimal.toUsd(asset: SwapAsset): BigDecimal =
        multiply(asset.usdPrice ?: BigDecimal.ZERO, MathContext.DECIMAL128)

    private fun TransactionSwapMetadata.statusDeadline(): Instant =
        (deadline ?: lastUpdated.plusSeconds(DEFAULT_QUOTE_TTL_SECONDS)).toKotlinInstant()

    private fun mapStatus(status: String?): SwapStatus =
        when (status?.lowercase()) {
            "completed" -> SwapStatus.SUCCESS
            "refunded" -> SwapStatus.REFUNDED
            "failed" -> SwapStatus.FAILED
            "swapping" -> SwapStatus.PROCESSING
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

private val AMOUNT_TOO_SMALL_ERRORS = setOf("sellAssetAmountTooSmall", "sellAmountTooSmall", "amountTooSmall")

private val NO_ROUTE_ERRORS = setOf("noRoutesFound", "noQuotesFound", "invalidRoute")

private val ADDRESS_ERRORS = setOf("invalidSourceAddress", "invalidDestinationAddress", "invalidAddress")

/** The deadline when `/v3/swap` echoes no expiration: the live-measured route lifetime. */
private val DEFAULT_QUOTE_TTL = 75.minutes

private val DEFAULT_QUOTE_TTL_SECONDS = DEFAULT_QUOTE_TTL.inWholeSeconds
