package co.electriccoin.zcash.ui.common.datasource

import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.common.repository.GiftCardSecretFixture
import io.mockk.Called
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * [SwapkitSwapDataSource.requestQuote] must reject a gift card link given as the recipient or the refund address,
 * in any disguise of [GiftCardSecretFixture], before anything reaches the SwapKit API, just like
 * [NearSwapDataSource].
 */
class SwapkitSwapDataSourceGiftCardLinkTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val synchronizerProvider = mockk<SynchronizerProvider>()
    private val dataSource =
        SwapkitSwapDataSource(
            config = SwapkitProviderConfig.MAYA,
            swapkitApiProvider = swapkitApiProvider,
            tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
            tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
            blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
            addressResolver = SwapAddressResolver(synchronizerProvider)
        )

    private val origin = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")
    private val zec = SwapAssetTestFixture.zecAsset()

    @Test
    fun giftCardLinkAsRecipientIsRejectedBeforeAnyCall() =
        runBlocking {
            GiftCardSecretFixture.all.forEach { (name, link) ->
                assertFailsWith<GiftCardAddressNotAllowedException>(name) {
                    requestQuote(refundAddress = ORDINARY_ADDRESS, destinationAddress = link)
                }
            }

            verify { swapkitApiProvider wasNot Called }
            verify { synchronizerProvider wasNot Called }
        }

    @Test
    fun giftCardLinkAsRefundAddressIsRejectedBeforeAnyCall() =
        runBlocking {
            GiftCardSecretFixture.all.forEach { (name, link) ->
                assertFailsWith<GiftCardAddressNotAllowedException>(name) {
                    requestQuote(
                        swapMode = SwapMode.FLEX_INPUT,
                        refundAddress = link,
                        destinationAddress = ORDINARY_ADDRESS
                    )
                }
            }

            verify { swapkitApiProvider wasNot Called }
            verify { synchronizerProvider wasNot Called }
        }

    private suspend fun requestQuote(
        refundAddress: String,
        destinationAddress: String,
        swapMode: SwapMode = SwapMode.EXACT_INPUT,
    ) = dataSource.requestQuote(
        swapMode = swapMode,
        amount = BigDecimal("1"),
        refundAddress = refundAddress,
        originAsset = origin,
        destinationAddress = destinationAddress,
        destinationAsset = zec,
        slippage = BigDecimal("2"),
        affiliateAddress = "affiliate"
    )

    private companion object {
        const val ORDINARY_ADDRESS = "u1ordinaryrefundaddress"
    }
}
