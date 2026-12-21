package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitErrorDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitFeeDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitMetaDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitRouteDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitShieldedMemoDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokenDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTokensResponseDto
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.mockk
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Instant

/** Test-only builders for [SwapkitSwapDataSource] tests: a Maya ZEC to BTC route, its deposit and the catalog. */
internal object SwapkitTestFixture {
    const val QUOTE_URL = "https://swapkit.zodl.com/v3/quote"
    const val MAYA_VAULT = "t1mayavault"
    const val MAYA_UA = "u1mayamemo"
    const val REFUND = "u1refund"
    const val DESTINATION = "bc1qdestination"
    const val MEMO = "=:b:$DESTINATION/$REFUND:714956/3/0:_/nc:15/0"
    const val EXPIRATION = 1_800_000_000L
    const val NOW_EPOCH_SECONDS = 1_700_000_000L

    /** A wallet that reads [transparentAddress] as transparent and every other address as unified. */
    fun walletSynchronizer(transparentAddress: String = MAYA_VAULT): Synchronizer =
        mockk {
            coEvery { validateAddress(any()) } returns AddressType.Unified
            coEvery { validateAddress(transparentAddress) } returns AddressType.Transparent
            coEvery { isTPQAddress(any()) } returns false
        }

    fun dataSource(
        swapkitApiProvider: SwapkitApiProvider,
        walletSynchronizer: Synchronizer,
        configs: List<SwapkitProviderConfig> = listOf(SwapkitProviderConfig.MAYA),
        currentTime: () -> Instant = { Instant.fromEpochSeconds(NOW_EPOCH_SECONDS) },
    ) = SwapkitSwapDataSource(
        configs = configs,
        swapkitApiProvider = swapkitApiProvider,
        tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
        tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
        blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
        addressResolver =
            SwapAddressResolver(
                mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer }
            ),
        clock =
            object : Clock {
                override fun now() = currentTime()
            }
    )

    fun route(
        routeId: String = "route-id",
        providers: List<String> = listOf("MAYACHAIN_STREAMING"),
        fees: List<SwapkitFeeDto> = emptyList(),
        meta: SwapkitMetaDto? = null,
    ) = SwapkitRouteDto(
        routeId = routeId,
        providers = providers,
        sellAsset = "ZEC.ZEC",
        buyAsset = "BTC.BTC",
        sellAmount = BigDecimal("0.1"),
        expectedBuyAmount = BigDecimal("0.00724"),
        expectedBuyAmountMaxSlippage = BigDecimal("0.00714956"),
        fees = fees,
        meta = meta,
    )

    fun swapResponse(
        shieldedMemo: SwapkitShieldedMemoDto? = SwapkitShieldedMemoDto(unifiedAddress = MAYA_UA),
        txHint: String = "transferWithMemo",
        memo: String = MEMO,
        inboundAddress: String? = MAYA_VAULT,
        targetAddress: String = MAYA_VAULT,
    ) = SwapkitSwapResponseDto(
        swapId = "swap-id",
        targetAddress = targetAddress,
        inboundAddress = inboundAddress,
        memo = memo,
        shieldedMemo = shieldedMemo,
        txHint = txHint,
        expiration = BigDecimal(EXPIRATION),
    )

    fun swapkitError(
        code: String,
        status: Int = 400,
        url: String = QUOTE_URL,
    ) = OhttpSwapkitErrorException(status = status, error = SwapkitErrorDto(error = code), url = url)

    fun tokens(catalog: List<String> = listOf("ZEC.ZEC", "BTC.BTC")) =
        SwapkitTokensResponseDto(
            tokens =
                catalog.map { identifier ->
                    SwapkitTokenDto(chain = identifier.substringBefore('.'), identifier = identifier, decimals = 8)
                }
        )

    fun swapkitAsset(
        tokenTicker: String,
        assetId: String,
        provider: SwapProvider = SwapProvider.MAYA,
        usdPrice: String = "30",
        chainTicker: String = tokenTicker,
    ) = SwapkitSwapAsset(
        provider = provider,
        tokenTicker = tokenTicker,
        tokenName = stringRes(tokenTicker.uppercase()),
        tokenIcon = imageRes(0),
        blockchain = SwapAssetTestFixture.blockchain(chainTicker),
        usdPrice = BigDecimal(usdPrice),
        assetId = assetId,
        decimals = 8,
    )
}
