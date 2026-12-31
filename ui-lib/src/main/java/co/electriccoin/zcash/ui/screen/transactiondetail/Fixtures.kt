package co.electriccoin.zcash.ui.screen.transactiondetail

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.TickerLocation.HIDDEN
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.util.stringResByDateTime
import co.electriccoin.zcash.ui.screen.transactiondetail.info.ReceiveShieldedState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.ReceiveTransparentState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendShieldedState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendSwapState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.SendTransparentState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.ShieldingState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.TransactionDetailMemoState
import co.electriccoin.zcash.ui.screen.transactiondetail.info.TransactionDetailMemosState
import java.time.ZonedDateTime

object SendShieldStateFixture {
    @Suppress("MagicNumber")
    fun new(
        contact: StringResource? = stringRes("Contact"),
        address: StyledStringResource? = stringResByAddress(value = "Address"),
    ) = SendShieldedState(
        contact = contact,
        address = address,
        transactionId = stringRes("Transaction ID"),
        onTransactionIdClick = {},
        onTransactionAddressClick = address?.let { {} },
        fee = stringRes(Zatoshi(1011), HIDDEN),
        completedTimestamp = stringResByDateTime(ZonedDateTime.now(), true),
        memo =
            TransactionDetailMemosState(
                listOf(
                    TransactionDetailMemoState(content = stringRes("Long message ".repeat(20)), onClick = {}),
                    TransactionDetailMemoState(content = stringRes("Short message"), onClick = {}),
                )
            ),
        note = stringRes("None"),
        isPending = false
    )
}

object SendSwapStateFixture {
    fun new(
        memo: TransactionDetailMemosState =
            TransactionDetailMemosState(
                listOf(
                    TransactionDetailMemoState(
                        content = stringRes("=:b:bc1qrecipient/u1refund:714956/3/0"),
                        onClick = {}
                    )
                )
            )
    ) = SendSwapState(
        status = SwapStatus.PENDING,
        message = null,
        quoteHeader = SwapQuoteHeaderState(from = null, to = null),
        depositAddress = stringResByAddress(value = "Address"),
        totalFees = stringRes("0.0015 ZEC"),
        recipientAddress = stringResByAddress(value = "Recipient"),
        transactionId = stringRes("Transaction ID"),
        refundedAmount = null,
        onTransactionIdClick = {},
        onDepositAddressClick = {},
        onRecipientAddressClick = {},
        maxSlippage = stringRes("2%"),
        note = null,
        isSlippageRealized = false,
        isPending = true,
        completedTimestamp = stringResByDateTime(ZonedDateTime.now(), true),
        memo = memo,
    )
}

object SendTransparentStateFixture {
    @Suppress("MagicNumber")
    fun new(contact: StringResource? = stringRes("Contact")) =
        SendTransparentState(
            contact = contact,
            address = stringRes(value = "Address"),
            addressAbbreviated = stringResByAddress(value = "Address"),
            transactionId = stringRes("Transaction ID"),
            onTransactionIdClick = {},
            onTransactionAddressClick = {},
            fee = stringRes(Zatoshi(1011), HIDDEN),
            completedTimestamp = stringResByDateTime(ZonedDateTime.now(), true),
            note = stringRes("None"),
            isPending = false
        )
}

object ReceiveShieldedStateFixture {
    @Suppress("MagicNumber")
    fun new(
        memo: TransactionDetailMemosState =
            TransactionDetailMemosState(
                listOf(
                    TransactionDetailMemoState(content = stringRes("Long message ".repeat(20)), onClick = {}),
                    TransactionDetailMemoState(content = stringRes("Short message"), onClick = {}),
                )
            )
    ) = ReceiveShieldedState(
        memo = memo,
        transactionId = stringRes("Transaction ID"),
        onTransactionIdClick = {},
        completedTimestamp = stringResByDateTime(ZonedDateTime.now(), true),
        note = stringRes("None"),
        isPending = false
    )
}

object ReceiveTransparentStateFixture {
    @Suppress("MagicNumber")
    fun new() =
        ReceiveTransparentState(
            transactionId = stringRes("Transaction ID"),
            onTransactionIdClick = {},
            completedTimestamp = stringResByDateTime(ZonedDateTime.now(), true),
            note = stringRes("None"),
            isPending = false
        )
}

object ShieldingStateFixture {
    @Suppress("MagicNumber")
    fun new() =
        ShieldingState(
            transactionId = stringRes("Transaction ID"),
            onTransactionIdClick = {},
            completedTimestamp = stringResByDateTime(ZonedDateTime.now(), true),
            fee = stringRes(Zatoshi(1011), HIDDEN),
            note = stringRes("None"),
            isPending = false
        )
}
