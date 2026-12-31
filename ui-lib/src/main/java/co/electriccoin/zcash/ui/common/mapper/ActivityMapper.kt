package co.electriccoin.zcash.ui.common.mapper

import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zip318Kind
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_INPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.EXACT_OUTPUT
import co.electriccoin.zcash.ui.common.model.SwapMode.FLEX_INPUT
import co.electriccoin.zcash.ui.common.model.SwapStatus.EXPIRED
import co.electriccoin.zcash.ui.common.model.SwapStatus.FAILED
import co.electriccoin.zcash.ui.common.model.SwapStatus.INCOMPLETE_DEPOSIT
import co.electriccoin.zcash.ui.common.model.SwapStatus.PENDING
import co.electriccoin.zcash.ui.common.model.SwapStatus.PROCESSING
import co.electriccoin.zcash.ui.common.model.SwapStatus.REFUNDED
import co.electriccoin.zcash.ui.common.model.SwapStatus.SUCCESS
import co.electriccoin.zcash.ui.common.repository.ReceiveTransaction
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.ShieldTransaction
import co.electriccoin.zcash.ui.common.repository.Transaction
import co.electriccoin.zcash.ui.common.repository.isMissingDetails
import co.electriccoin.zcash.ui.common.repository.isTPQMove
import co.electriccoin.zcash.ui.common.repository.tpqMoveAmount
import co.electriccoin.zcash.ui.common.usecase.ActivityData
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByCurrencyNumber
import co.electriccoin.zcash.ui.design.util.stringResByDateTime
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.transactionhistory.ActivityState
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Suppress("TooManyFunctions")
class ActivityMapper {
    fun createTransactionState(
        data: ActivityData,
        restoreTimestamp: Instant,
        onTransactionClick: (Transaction) -> Unit,
        onSwapClick: (swapKey: String) -> Unit,
        onDisplayed: (ActivityData) -> Unit
    ): ActivityState =
        when (data) {
            is ActivityData.BySwap -> {
                ActivityState(
                    key = data.swap.swapKey,
                    bigIcon = getSwapBigIcon(data),
                    smallIcon = null,
                    title = getSwapTitle(data),
                    subtitle = getSubtitle(data.swap.lastUpdated),
                    isShielded = false,
                    value = getSwapValue(data),
                    onClick = { onSwapClick(data.swap.swapKey) },
                    isUnread = false,
                    onDisplayed = { onDisplayed(data) }
                )
            }

            is ActivityData.ByTransaction -> {
                ActivityState(
                    key = data.transaction.id.txIdString(),
                    bigIcon = getTransactionBigIcon(data),
                    smallIcon = null,
                    title = getTransactionTitle(data),
                    titleColor = getTransactionTitleColor(data),
                    subtitle = getSubtitle(data.transaction.timestamp),
                    isShielded = isTransactionShielded(data) && !data.isTPQMove(),
                    value = getTransactionValue(data),
                    onClick = { onTransactionClick(data.transaction) },
                    isUnread = isTransactionUnread(data, restoreTimestamp),
                    onDisplayed = { onDisplayed(data) }
                )
            }
        }

    private fun getSwapValue(data: ActivityData.BySwap): StyledStringResource? {
        val color =
            when (data.swap.status) {
                EXPIRED, FAILED -> return null
                REFUNDED -> StringResourceColor.NEGATIVE
                INCOMPLETE_DEPOSIT, PROCESSING, PENDING, SUCCESS -> StringResourceColor.PRIMARY
            }
        return stringResByCurrencyNumber(data.swap.amountOutFormatted, CURRENCY_TICKER)
            .withStyle(StyledStringStyle(color = color))
    }

    private fun getSwapTitle(data: ActivityData.BySwap): StringResource =
        stringRes(
            when (data.swap.status) {
                INCOMPLETE_DEPOSIT, PROCESSING, PENDING -> R.string.transaction_history_swapping
                SUCCESS -> R.string.swapStatus_swapped
                REFUNDED -> R.string.swapStatus_swapRefunded
                FAILED -> R.string.swapStatus_swapFailed
                EXPIRED -> R.string.swapAndPay_expiredTitle
            }
        )

    private fun getSwapBigIcon(data: ActivityData.BySwap): Int =
        when (data.swap.status) {
            INCOMPLETE_DEPOSIT, PROCESSING, PENDING -> R.drawable.ic_transaction_receive_pending
            SUCCESS -> R.drawable.ic_transaction_received
            EXPIRED, FAILED -> R.drawable.ic_activity_receive_failed
            REFUNDED -> R.drawable.ic_transaction_receive_failed
        }

    private fun isTransactionUnread(data: ActivityData.ByTransaction, restoreTimestamp: Instant): Boolean {
        val transactionDateTime = data.transaction.timestamp?.atZone(ZoneId.systemDefault())
        val hasMemo = data.transaction.memoCount > 0
        val transactionDate = transactionDateTime?.toLocalDate() ?: LocalDate.now()
        val restoreDate = restoreTimestamp.atZone(ZoneId.systemDefault()).toLocalDate()

        return if (hasMemo && transactionDate < restoreDate) {
            false
        } else {
            val transactionMetadata = data.metadata
            hasMemo && transactionMetadata.isRead.not()
        }
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun getTransactionBigIcon(data: ActivityData.ByTransaction) =
        if (data.isTPQMove()) {
            when (data.transaction) {
                is SendTransaction.Success -> R.drawable.ic_transaction_pq_move
                is SendTransaction.Pending -> R.drawable.ic_transaction_pq_move_pending
                else -> R.drawable.ic_transaction_pq_move_failed
            }
        } else {
            getRegularTransactionBigIcon(data)
        }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun getRegularTransactionBigIcon(data: ActivityData.ByTransaction) =
        when (val transaction = data.transaction) {
            is ReceiveTransaction.Success -> {
                R.drawable.ic_transaction_received
            }

            is ReceiveTransaction.Pending -> {
                R.drawable.ic_transaction_receive_pending
            }

            is ReceiveTransaction.Failed -> {
                R.drawable.ic_activity_receive_failed
            }

            is ShieldTransaction.Success -> {
                R.drawable.ic_transaction_shielded
            }

            is ShieldTransaction.Pending -> {
                R.drawable.ic_transaction_shield_pending
            }

            is ShieldTransaction.Failed -> {
                R.drawable.ic_transaction_shield_failed
            }

            is SendTransaction -> {
                if (data.metadata.swapMetadata == null) {
                    when (transaction.overview.zip318Kind) {
                        Zip318Kind.PREPARATION, Zip318Kind.TRANSFER -> {
                            when (transaction) {
                                is SendTransaction.Success -> R.drawable.ic_transaction_migration
                                is SendTransaction.Pending -> R.drawable.ic_transaction_migration_pending
                                is SendTransaction.Failed -> R.drawable.ic_transaction_migration_failed
                            }
                        }

                        Zip318Kind.NOT_CLASSIFIED, Zip318Kind.NONCONFORMING -> {
                            when (transaction) {
                                is SendTransaction.Success -> R.drawable.ic_transaction_sent
                                is SendTransaction.Pending -> R.drawable.ic_transaction_send_pending
                                is SendTransaction.Failed -> R.drawable.ic_activity_send_failed
                            }
                        }
                    }
                } else {
                    if (transaction is SendTransaction.Failed) {
                        when (data.metadata.swapMetadata.mode) {
                            EXACT_INPUT, FLEX_INPUT -> R.drawable.ic_activity_send_failed
                            EXACT_OUTPUT -> R.drawable.ic_activity_pay_failed
                        }
                    } else {
                        when (data.metadata.swapMetadata.mode) {
                            EXACT_INPUT, FLEX_INPUT -> {
                                when (data.metadata.swapMetadata.status) {
                                    INCOMPLETE_DEPOSIT, PROCESSING, PENDING -> R.drawable.ic_transaction_send_pending
                                    SUCCESS -> R.drawable.ic_transaction_sent
                                    EXPIRED, FAILED -> R.drawable.ic_activity_send_failed
                                    REFUNDED -> R.drawable.ic_transaction_send_failed
                                }
                            }

                            EXACT_OUTPUT -> {
                                when (data.metadata.swapMetadata.status) {
                                    INCOMPLETE_DEPOSIT, PROCESSING, PENDING -> R.drawable.ic_transaction_paying
                                    SUCCESS -> R.drawable.ic_transaction_paid
                                    EXPIRED, FAILED -> R.drawable.ic_activity_pay_failed
                                    REFUNDED -> R.drawable.ic_transaction_pay_failed
                                }
                            }
                        }
                    }
                }
            }
        }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun getTransactionTitle(data: ActivityData.ByTransaction) =
        if (data.isTPQMove()) {
            when (data.transaction) {
                is SendTransaction.Success -> stringRes(R.string.transaction_movedToPq)
                is SendTransaction.Pending -> stringRes(R.string.transaction_history_movingToPq)
                else -> stringRes(R.string.transaction_movingToPqFailed)
            }
        } else {
            getRegularTransactionTitle(data)
        }

    private fun getTransactionTitleColor(data: ActivityData.ByTransaction) =
        if (data.isTPQMove() && data.transaction is SendTransaction.Failed) {
            StringResourceColor.UTILITY_ERROR
        } else {
            StringResourceColor.PRIMARY
        }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun getRegularTransactionTitle(data: ActivityData.ByTransaction) =
        when (val transaction = data.transaction) {
            is ReceiveTransaction.Success -> {
                stringRes(R.string.transaction_received)
            }

            is ReceiveTransaction.Pending -> {
                stringRes(R.string.transaction_history_receiving)
            }

            is ReceiveTransaction.Failed -> {
                stringRes(R.string.transaction_history_receiving_failed)
            }

            is ShieldTransaction.Success -> {
                stringRes(R.string.transaction_shieldedFunds)
            }

            is ShieldTransaction.Pending -> {
                stringRes(R.string.transaction_history_shielding)
            }

            is ShieldTransaction.Failed -> {
                stringRes(R.string.transaction_failedShieldedFunds)
            }

            is SendTransaction -> {
                if (data.metadata.swapMetadata == null) {
                    when (transaction.overview.zip318Kind) {
                        Zip318Kind.PREPARATION -> {
                            when (transaction) {
                                is SendTransaction.Success -> stringRes(R.string.transaction_noteSplit)
                                is SendTransaction.Pending -> stringRes(R.string.transaction_history_noteSplitting)
                                is SendTransaction.Failed -> stringRes(R.string.transaction_history_noteSplitFailed)
                            }
                        }

                        Zip318Kind.TRANSFER -> {
                            when (transaction) {
                                is SendTransaction.Success -> stringRes(R.string.transaction_migrated)
                                is SendTransaction.Pending -> stringRes(R.string.transaction_history_migrating)
                                is SendTransaction.Failed -> stringRes(R.string.transaction_migrationFailed)
                            }
                        }

                        Zip318Kind.NOT_CLASSIFIED, Zip318Kind.NONCONFORMING -> {
                            when (transaction) {
                                is SendTransaction.Success -> stringRes(R.string.transaction_sent)
                                is SendTransaction.Pending -> stringRes(R.string.transaction_history_sending)
                                is SendTransaction.Failed -> stringRes(R.string.transaction_history_sending_failed)
                            }
                        }
                    }
                } else {
                    if (transaction is SendTransaction.Failed) {
                        when (data.metadata.swapMetadata.mode) {
                            EXACT_INPUT, FLEX_INPUT -> stringRes(R.string.swapStatus_swapFailed)
                            EXACT_OUTPUT -> stringRes(R.string.swapStatus_paymentFailed)
                        }
                    } else {
                        when (data.metadata.swapMetadata.mode) {
                            EXACT_INPUT, FLEX_INPUT -> {
                                when (data.metadata.swapMetadata.status) {
                                    INCOMPLETE_DEPOSIT,
                                    PROCESSING,
                                    PENDING -> stringRes(R.string.transaction_history_swapping)

                                    SUCCESS -> stringRes(R.string.swapStatus_swapped)

                                    REFUNDED -> stringRes(R.string.swapStatus_swapRefunded)

                                    FAILED -> stringRes(R.string.swapStatus_swapFailed)

                                    EXPIRED -> stringRes(R.string.swapAndPay_expiredTitle)
                                }
                            }

                            EXACT_OUTPUT -> {
                                when (data.metadata.swapMetadata.status) {
                                    INCOMPLETE_DEPOSIT,
                                    PROCESSING,
                                    PENDING -> stringRes(R.string.transaction_history_paying)

                                    SUCCESS -> stringRes(R.string.swapStatus_paid)

                                    REFUNDED -> stringRes(R.string.swapStatus_paymentRefunded)

                                    FAILED -> stringRes(R.string.swapStatus_paymentFailed)

                                    EXPIRED -> stringRes(R.string.swapStatus_paymentExpired)
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun getSubtitle(timestamp: Instant?): StringResource? {
        if (timestamp == null) return null
        val transactionDate = timestamp.atZone(ZoneId.systemDefault())
        val daysBetween = ChronoUnit.DAYS.between(transactionDate.toLocalDate(), LocalDate.now())
        return when {
            LocalDate.now() == transactionDate.toLocalDate() -> {
                stringRes(R.string.filter_today)
            }

            LocalDate.now().minusDays(1) == transactionDate.toLocalDate() -> {
                stringRes(R.string.filter_yesterday)
            }

            daysBetween < MONTH_THRESHOLD -> {
                stringRes(R.string.filter_daysAgo, daysBetween.toString())
            }

            else -> {
                stringResByDateTime(zonedDateTime = transactionDate, useFullFormat = false)
            }
        }
    }

    /** A send whose details are missing is not called shielded: what it sent to others is not known yet. */
    @Suppress("CyclomaticComplexMethod")
    private fun isTransactionShielded(data: ActivityData.ByTransaction) =
        data.transaction
            .transactionOutputs
            .none { output -> output.pool == TransactionPool.TRANSPARENT } &&
            data.transaction !is ShieldTransaction &&
            !(data.transaction is SendTransaction && data.transaction.overview.isMissingDetails)

    private fun getTransactionValue(data: ActivityData.ByTransaction): StyledStringResource? =
        data.tpqReceived()?.let {
            stringRes(it).withStyle(StyledStringStyle(color = StringResourceColor.PRIMARY))
        } ?: getRegularTransactionValue(data)

    private fun getRegularTransactionValue(data: ActivityData.ByTransaction): StyledStringResource? {
        val swapStatus = data.metadata.swapMetadata?.status
        val transaction = data.transaction
        val isAmountHidden =
            when (transaction) {
                is ReceiveTransaction.Failed, is ShieldTransaction.Failed, is SendTransaction.Failed -> true
                is SendTransaction -> swapStatus == EXPIRED || swapStatus == FAILED
                else -> false
            }

        return if (isAmountHidden) {
            null
        } else {
            val stringRes =
                if (transaction is SendTransaction &&
                    transaction.overview.zip318Kind != Zip318Kind.TRANSFER &&
                    transaction.overview.zip318Kind != Zip318Kind.PREPARATION
                ) {
                    stringRes("- ") + stringRes(transaction.amount)
                } else {
                    stringRes(transaction.amount)
                }

            val color =
                when {
                    transaction is ReceiveTransaction.Success -> StringResourceColor.POSITIVE
                    transaction is SendTransaction && swapStatus == REFUNDED -> StringResourceColor.NEGATIVE
                    else -> StringResourceColor.PRIMARY
                }

            stringRes.withStyle(StyledStringStyle(color = color))
        }
    }
}

private fun ActivityData.ByTransaction.isTPQMove() = transaction.isTPQMove(metadata)

/**
 * The amount that arrived at our PQ transparent address, shown without a minus in every phase of the move, failed
 * included; null when this row is not a PQ move.
 */
private fun ActivityData.ByTransaction.tpqReceived() = transaction.tpqMoveAmount(metadata)

private const val MONTH_THRESHOLD = 30
