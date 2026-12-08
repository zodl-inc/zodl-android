package co.electriccoin.zcash.ui.screen.transactiondetail.info

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.design.component.BlankSurface
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.component.ZashiHorizontalDivider
import co.electriccoin.zcash.ui.design.component.ZashiMessage
import co.electriccoin.zcash.ui.design.component.ZashiMessageState
import co.electriccoin.zcash.ui.design.component.ZashiSwapQuoteHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.balances.LocalBalancesAvailable
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.transactiondetail.SendSwapStateFixture
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailInfoColumn
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailInfoColumnState
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailInfoContainer
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailInfoHeaderState
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailInfoRow
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailInfoRowState
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailMemo
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailRowHeader
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailSwapStatusRow
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailSwapStatusRowState
import co.electriccoin.zcash.ui.screen.transactiondetail.infoitems.TransactionDetailTitleHeader

@Composable
fun SendSwap(state: SendSwapState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
    ) {
        var isExpanded by rememberSaveable { mutableStateOf(false) }
        ZashiSwapQuoteHeader(
            state = state.quoteHeader
        )
        Spacer(20.dp)
        TransactionDetailRowHeader(
            title = stringRes(R.string.transactionHistory_details),
            isExpanded = isExpanded,
            onButtonClick = { isExpanded = !isExpanded }
        )
        Spacer(8.dp)
        TransactionDetailInfoContainer {
            TransactionDetailSwapStatusRow(
                modifier = Modifier.fillMaxWidth(),
                state =
                    TransactionDetailSwapStatusRowState(
                        title = stringRes(R.string.swapAndPay_status),
                        status = state.status
                    )
            )
            ZashiHorizontalDivider(thickness = 2.dp)
            TransactionDetailInfoRow(
                modifier = Modifier.fillMaxWidth(),
                state =
                    TransactionDetailInfoRowState(
                        title = stringRes(R.string.transactionHistory_sentTo),
                        message = state.depositAddress,
                        trailingIcon = R.drawable.ic_transaction_detail_info_copy,
                        onClick = state.onDepositAddressClick
                    ),
            )
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(expandFrom = Alignment.Top),
                exit = shrinkVertically(shrinkTowards = Alignment.Top)
            ) {
                Column {
                    if (state.status == SwapStatus.REFUNDED && state.refundedAmount != null) {
                        ZashiHorizontalDivider(thickness = 2.dp)
                        TransactionDetailInfoRow(
                            modifier = Modifier.fillMaxWidth(),
                            state =
                                TransactionDetailInfoRowState(
                                    title = stringRes(R.string.swapAndPay_refundedAmount),
                                    message = state.refundedAmount.withStyle(),
                                )
                        )
                    }
                    if (state.status != SwapStatus.REFUNDED) {
                        ZashiHorizontalDivider(thickness = 2.dp)
                        TransactionDetailInfoRow(
                            modifier = Modifier.fillMaxWidth(),
                            state =
                                TransactionDetailInfoRowState(
                                    title = stringRes(R.string.swapAndPay_recipient),
                                    message = state.recipientAddress,
                                    trailingIcon = R.drawable.ic_transaction_detail_info_copy,
                                    onClick = state.onRecipientAddressClick
                                )
                        )
                    }
                    ZashiHorizontalDivider(thickness = 2.dp)
                    TransactionDetailInfoRow(
                        modifier = Modifier.fillMaxWidth(),
                        state =
                            TransactionDetailInfoRowState(
                                title = stringRes(R.string.transactionList_transactionId),
                                message = state.transactionId.withStyle(),
                                trailingIcon = R.drawable.ic_transaction_detail_info_copy,
                                onClick = state.onTransactionIdClick
                            )
                    )
                    ZashiHorizontalDivider(thickness = 2.dp)
                    TransactionDetailInfoRow(
                        modifier = Modifier.fillMaxWidth(),
                        state =
                            TransactionDetailInfoRowState(
                                title = stringRes(R.string.swapAndPay_totalFees),
                                message = state.totalFees?.withStyle(),
                            )
                    )
                    ZashiHorizontalDivider(thickness = 2.dp)
                    CompositionLocalProvider(LocalBalancesAvailable provides true) {
                        TransactionDetailInfoRow(
                            modifier = Modifier.fillMaxWidth(),
                            state =
                                TransactionDetailInfoRowState(
                                    title =
                                        if (state.isSlippageRealized) {
                                            stringRes(R.string.swapAndPay_executedSlippage)
                                        } else {
                                            stringRes(R.string.swapAndPay_maxSlippageTitle)
                                        },
                                    message = state.maxSlippage?.withStyle(),
                                )
                        )
                    }
                    ZashiHorizontalDivider(thickness = 2.dp)
                    TransactionDetailInfoRow(
                        modifier = Modifier.fillMaxWidth(),
                        state =
                            TransactionDetailInfoRowState(
                                title = stringRes(R.string.transactionHistory_timestamp),
                                message = state.completedTimestamp.withStyle(),
                            )
                    )
                }
            }
            if (state.note != null) {
                ZashiHorizontalDivider(thickness = 2.dp)
                TransactionDetailInfoColumn(
                    modifier = Modifier.fillMaxWidth(),
                    state =
                        TransactionDetailInfoColumnState(
                            title = stringRes(R.string.annotation_title),
                            message = state.note,
                            onClick = null
                        )
                )
            }
        }
        if (!state.memo.memos.isNullOrEmpty()) {
            Spacer(20.dp)
            TransactionDetailTitleHeader(
                state =
                    TransactionDetailInfoHeaderState(
                        title = stringRes(R.string.send_message)
                    )
            )
            Spacer(8.dp)
            TransactionDetailMemo(
                modifier = Modifier.fillMaxWidth(),
                state = state.memo
            )
        }
        state.message?.let {
            Spacer(8.dp)
            ZashiMessage(it)
        }
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        BlankSurface {
            SendSwap(
                state =
                    SendSwapState(
                        status = SwapStatus.REFUNDED,
                        message = ZashiMessageState.preview,
                        quoteHeader = SwapQuoteHeaderState(from = null, to = null),
                        depositAddress = stringResByAddress(value = "Address"),
                        totalFees = null,
                        recipientAddress = null,
                        transactionId = stringRes("Transaction ID"),
                        refundedAmount = stringRes("Refunded amount"),
                        onTransactionIdClick = {},
                        onDepositAddressClick = {},
                        onRecipientAddressClick = {},
                        maxSlippage = null,
                        note = stringRes("None"),
                        isSlippageRealized = false,
                        isPending = false,
                        completedTimestamp = stringRes("Completed"),
                        memo = TransactionDetailMemosState(emptyList()),
                    ),
            )
        }
    }

@PreviewScreens
@Composable
private fun PreviewWithMemo() =
    ZcashTheme {
        BlankSurface {
            SendSwap(state = SendSwapStateFixture.new())
        }
    }
