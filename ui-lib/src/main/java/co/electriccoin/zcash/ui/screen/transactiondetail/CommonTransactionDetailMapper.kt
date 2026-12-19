package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.FiatCurrency
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SimpleSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapBlockchain
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.ZcashShieldedSwapAddress
import co.electriccoin.zcash.ui.common.model.isZCashAsset
import co.electriccoin.zcash.ui.common.model.swapkit.ZEC_DECIMALS
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.ReloadHandle
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.component.SwapTokenAmountState
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDateTime
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.design.util.stringResByNumber
import co.electriccoin.zcash.ui.util.isServiceUnavailableError
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId

class CommonTransactionDetailMapper {
    fun createTransactionDetailTimestamp(timestamp: Instant?) =
        timestamp
            ?.atZone(ZoneId.systemDefault())
            ?.let {
                stringResByDateTime(
                    zonedDateTime = it,
                    useFullFormat = true
                )
            } ?: stringRes(R.string.transactionHistory_pending)

    fun createTransactionDetailErrorFooter(error: Exception?): ErrorFooter? {
        if (error == null) return null

        val isServiceUnavailableError = error.isServiceUnavailableError()

        return ErrorFooter(
            title =
                if (isServiceUnavailableError) {
                    stringRes(co.electriccoin.zcash.ui.design.R.string.swapAndPay_failure_laterTitle)
                } else {
                    stringRes(co.electriccoin.zcash.ui.design.R.string.swapAndPay_failure_retryTitle)
                },
            subtitle =
                if (isServiceUnavailableError) {
                    stringRes(co.electriccoin.zcash.ui.design.R.string.swapAndPay_failure_laterDesc)
                } else {
                    stringRes(co.electriccoin.zcash.ui.design.R.string.swapAndPay_failure_retryDesc)
                }
        )
    }

    fun createTransactionDetailErrorButtonState(error: Exception?, reloadHandle: ReloadHandle): ButtonState? =
        if (error.isServiceUnavailableError()) {
            null
        } else {
            ButtonState(
                text = stringRes(co.electriccoin.zcash.ui.design.R.string.disconnectHWWallet_tryAgain),
                onClick = { reloadHandle.requestReload() },
                style = ButtonStyle.DESTRUCTIVE1
            )
        }

    /** The origin side stays unset, as while loading, when the status knows no amount sent. */
    fun createTransactionDetailQuoteHeaderState(
        swap: SwapQuoteStatus?,
        originAsset: SwapAsset?,
        destinationAsset: SwapAsset?
    ): SwapQuoteHeaderState {
        if (swap == null || originAsset == null || destinationAsset == null) {
            return SwapQuoteHeaderState(null, null)
        }
        val amountIn = swap.amountInFormatted
        val amountInUsd = swap.amountInUsd
        return SwapQuoteHeaderState(
            from =
                if (amountIn != null && amountInUsd != null) {
                    createSwapTokenAmountState(
                        asset = originAsset,
                        isShielded = true,
                        amount = amountIn,
                        amountUsd = amountInUsd
                    )
                } else {
                    null
                },
            to =
                createSwapTokenAmountState(
                    asset = destinationAsset,
                    isShielded = swap.destinationAddress is ZcashShieldedSwapAddress,
                    amount = swap.amountOutFormatted,
                    amountUsd = swap.amountOutUsd
                )
        )
    }

    /**
     * The quote header of a swap whose status is never looked up, such as a Maya swap while SwapKit is switched off:
     * both sides as [swapMetadata] saved them, with assets built from the record alone (see [savedSwapAsset]), so
     * nothing is asked over the network. A side without a saved USD value shows its amount alone; the origin side
     * stays unset, as while loading, only when no amount sent was saved. The recipient's address type is not saved,
     * so a ZEC destination shows the transparent chain icon, as a looked-up status without a recipient does.
     */
    fun createSavedSwapQuoteHeaderState(swapMetadata: TransactionSwapMetadata): SwapQuoteHeaderState =
        SwapQuoteHeaderState(
            from =
                swapMetadata.amountInFormatted?.let { amountIn ->
                    createSwapTokenAmountState(
                        asset = savedSwapAsset(swapMetadata.origin, swapMetadata.originAssetId),
                        isShielded = true,
                        amount = amountIn,
                        amountUsd = swapMetadata.amountInUsd
                    )
                },
            to =
                createSwapTokenAmountState(
                    asset = savedSwapAsset(swapMetadata.destination, swapMetadata.destinationAssetId),
                    isShielded = false,
                    amount = swapMetadata.amountOutFormatted,
                    amountUsd = swapMetadata.amountOutUsd
                )
        )

    private fun createSwapTokenAmountState(
        asset: SwapAsset,
        isShielded: Boolean,
        amount: BigDecimal,
        amountUsd: BigDecimal?
    ) = SwapTokenAmountState(
        bigIcon = asset.swapQuoteTokenIcon(),
        smallIcon = asset.swapQuoteChainIcon(isShielded = isShielded),
        amount = stringResByNumber(amount),
        fiatAmount = amountUsd?.let { stringResByDynamicCurrencyNumber(it, FiatCurrency.USD.symbol) },
        token = stringRes(asset.tokenTicker),
        chain = asset.chainName
    )
}

/**
 * The asset a swap record saved as [asset], built on the device from the record alone for a swap whose status is
 * never looked up: no source is asked, as the header reads only its ticker, name, chain and icons. It has no price;
 * its identifier is the saved [assetId], else the saved `CHAIN.TICKER`.
 */
private fun savedSwapAsset(asset: SimpleSwapAsset, assetId: String?): SwapAsset =
    SavedSwapAsset(
        tokenTicker = asset.tokenTicker,
        tokenName = asset.tokenName,
        tokenIcon = asset.tokenIcon,
        blockchain = asset.blockchain,
        assetId = assetId ?: "${asset.chainTicker}.${asset.tokenTicker}".uppercase(),
    )

/** See [savedSwapAsset]. The header never scales an amount by the asset's decimals, so ZEC's stand in. */
private data class SavedSwapAsset(
    override val tokenTicker: String,
    override val tokenName: StringResource,
    override val tokenIcon: ImageResource,
    override val blockchain: SwapBlockchain,
    override val assetId: String,
) : SwapAsset {
    override val usdPrice: BigDecimal? = null
    override val contractAddress: String? = null
    override val decimals: Int = ZEC_DECIMALS
}

/**
 * The "big" token icon for a swap quote row: ZEC assets use the dedicated round ZEC artwork; every
 * other asset uses its own [SwapAsset.tokenIcon].
 */
internal fun SwapAsset.swapQuoteTokenIcon(): ImageResource =
    if (isZCashAsset) imageRes(R.drawable.ic_zec_round_full) else tokenIcon

/**
 * The "small" chain icon for a swap quote row: ZEC assets use the shielded vs transparent ZEC chain
 * artwork depending on [isShielded]; every other asset uses its own [SwapAsset.chainIcon].
 */
internal fun SwapAsset.swapQuoteChainIcon(isShielded: Boolean): ImageResource =
    if (isZCashAsset) {
        imageRes(
            if (isShielded) {
                co.electriccoin.zcash.ui.design.R.drawable.ic_zec_shielded
            } else {
                co.electriccoin.zcash.ui.design.R.drawable.ic_zec_unshielded
            }
        )
    } else {
        chainIcon
    }
