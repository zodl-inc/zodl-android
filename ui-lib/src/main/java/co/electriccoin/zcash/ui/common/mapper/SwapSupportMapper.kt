package co.electriccoin.zcash.ui.common.mapper

import androidx.annotation.StringRes
import androidx.compose.ui.text.font.FontWeight
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.usecase.SwapQuoteStatusData
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ZashiMessageState
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDateTime
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.design.util.styledStringResource
import co.electriccoin.zcash.ui.design.util.withStyle
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.time.toJavaInstant

class SwapSupportMapper {
    /**
     * The message the swap screens show for the status of [swap], the saved status of a swap that is never looked
     * up included (see [SwapQuoteStatusData.swapStatus]).
     */
    fun getMessage(swap: SwapQuoteStatusData?): ZashiMessageState? {
        val quoteStatus = swap?.status
        return when (swap?.swapStatus) {
            SwapStatus.REFUNDED -> {
                ZashiMessageState(
                    title = stringRes(R.string.swapAndPay_refundTitle),
                    text = styledStringResource(R.string.swapAndPay_refundInfo),
                    type = ZashiMessageState.Type.WARNING,
                )
            }

            SwapStatus.FAILED -> {
                ZashiMessageState(
                    title = stringRes(R.string.swapAndPay_failedTitle),
                    text = styledStringResource(R.string.swapAndPay_failedMsg),
                    type = ZashiMessageState.Type.ERROR,
                )
            }

            SwapStatus.EXPIRED -> {
                ZashiMessageState(
                    title = stringRes(R.string.swapAndPay_expiredTitle),
                    text = styledStringResource(expiredMessage(swap.metadata?.provider, quoteStatus)),
                    type = ZashiMessageState.Type.ERROR,
                )
            }

            SwapStatus.INCOMPLETE_DEPOSIT -> {
                quoteStatus?.let { status ->
                    status.amountInFormatted?.let { createIncompleteDepositMessage(status, it) }
                }
            }

            SwapStatus.PROCESSING -> {
                if (quoteStatus != null && isProcessingLongEnough(quoteStatus)) {
                    ZashiMessageState(
                        title = stringRes(R.string.swapToZec_swapProcessing),
                        text = styledStringResource(R.string.swapAndPay_processingMsg),
                        type = ZashiMessageState.Type.INFO,
                    )
                } else {
                    null
                }
            }

            SwapStatus.PENDING,
            SwapStatus.SUCCESS,
            null -> {
                null
            }
        }
    }

    /**
     * The Contact support button of [swap], or null while its status needs none. A click passes
     * [onSupportClicked] the [co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata.swapKey] the swap
     * is looked up by: the deposit address of a NEAR swap, the deposit transaction id of a swap to a shared
     * deposit address.
     */
    fun getButton(swap: SwapQuoteStatusData?, onSupportClicked: (String) -> Unit): ButtonState? {
        val quoteStatus = swap?.status
        return if (when (swap?.swapStatus) {
                SwapStatus.REFUNDED,
                SwapStatus.FAILED,
                SwapStatus.EXPIRED -> true

                SwapStatus.PROCESSING -> quoteStatus != null && isProcessingLongEnough(quoteStatus)

                SwapStatus.INCOMPLETE_DEPOSIT,
                SwapStatus.PENDING,
                SwapStatus.SUCCESS,
                null -> false
            }
        ) {
            ButtonState(
                text = stringRes(R.string.errorPage_action_contactSupport),
                style = ButtonStyle.TERTIARY,
                onClick = {
                    swap?.metadata?.swapKey?.let {
                        onSupportClicked(it)
                    }
                }
            )
        } else {
            null
        }
    }

    /**
     * NEAR quotes are valid for 24 hours. A provider with a memo deposit has no such window: its swap expires when its
     * deposit was not seen before the quote expired, which [quoteStatus] tells by reporting no deposited amount, as
     * iOS does; an expired swap whose deposit the provider did report gets NEAR's message.
     */
    @StringRes
    private fun expiredMessage(provider: String?, quoteStatus: SwapQuoteStatus?): Int =
        when (provider?.let { SwapProvider.from(it) }) {
            SwapProvider.MAYA,
            SwapProvider.FLASHNET -> {
                if (quoteStatus?.depositedAmountFormatted == null) {
                    R.string.swapAndPay_expiredMsg_unseenDeposit
                } else {
                    R.string.swapAndPay_expiredMsg
                }
            }

            SwapProvider.NEAR,
            null -> {
                R.string.swapAndPay_expiredMsg
            }
        }

    private fun createIncompleteDepositMessage(
        quoteStatus: SwapQuoteStatus,
        amountInFormatted: BigDecimal
    ): ZashiMessageState {
        val missingAmount =
            (amountInFormatted - (quoteStatus.depositedAmountFormatted ?: BigDecimal.ZERO))
                .coerceAtLeast(BigDecimal.ZERO)

        val deadline =
            quoteStatus.deadline
                .toJavaInstant()
                .atZone(ZoneId.systemDefault())
        val style =
            StyledStringStyle(
                color = StringResourceColor.WARNING,
                fontWeight = FontWeight.Bold
            )
        return ZashiMessageState(
            stringRes(R.string.swapAndPay_status_incompleteDeposit),
            styledStringResource(
                R.string.transaction_detail_info_incomplete_deposit_message,
                StyledStringStyle(StringResourceColor.WARNING),
                stringResByDynamicCurrencyNumber(missingAmount, quoteStatus.originAsset.tokenTicker)
                    .withStyle(style),
                stringResByDateTime(deadline, true).withStyle(style),
            ),
            type = ZashiMessageState.Type.WARNING,
        )
    }

    private fun isProcessingLongEnough(quoteStatus: SwapQuoteStatus): Boolean {
        val now = Instant.now()
        val timestamp = quoteStatus.timestamp
        val duration = Duration.between(timestamp, now)
        return duration.toMinutes() >= PROCESSING_SUPPORT_DELAY
    }

    companion object {
        const val PROCESSING_SUPPORT_DELAY = 60
    }
}
