package co.electriccoin.zcash.ui.screen.transactionprogress

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.SubmitRejection
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.MigrationSweepTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SendTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ShieldTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.Zip321TransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.isProposalTooLarge
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.usecase.CopyToClipboardUseCase
import co.electriccoin.zcash.ui.common.usecase.GetProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveTransactionSubmitStateUseCase
import co.electriccoin.zcash.ui.common.usecase.SendEmailUseCase
import co.electriccoin.zcash.ui.common.usecase.ViewTransactionDetailAfterSuccessfulProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ViewTransactionsAfterSuccessfulProposalUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.MaxTooManyNotesSheetState
import co.electriccoin.zcash.ui.design.component.QuantumSafeMedallionStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.asPrivacySensitive
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.loadingImageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByAddress
import co.electriccoin.zcash.ui.design.util.styledStringResource
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressState.Background.ERROR
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressState.Background.PENDING
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressState.Background.SUCCESS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import co.electriccoin.zcash.ui.design.R as DesignR

class TransactionProgressVM(
    private val observeTransactionProposal: ObserveProposalUseCase,
    observeTransactionSubmitState: ObserveTransactionSubmitStateUseCase,
    private val getTransactionProposal: GetProposalUseCase,
    private val viewTransactionsAfterSuccessfulProposal: ViewTransactionsAfterSuccessfulProposalUseCase,
    private val viewTransactionDetailAfterSuccessfulProposal: ViewTransactionDetailAfterSuccessfulProposalUseCase,
    private val sendEmail: SendEmailUseCase,
    private val copyToClipboard: CopyToClipboardUseCase
) : ViewModel() {
    private val backHandler = BackNavigation.BackHandler(::onCloseClick)

    /**
     * Back before [state] has a value. With a proposal its submit can be running and [state] is about to follow, so
     * back is blocked. Without one (e.g. after process death) nothing is being sent and [state] never comes, so back
     * closes the screen.
     */
    val loadingBack: BackNavigation = BackNavigation.BackHandler(::onLoadingBack)

    private val isTooLargeSheetDismissed = MutableStateFlow(false)

    /**
     * The last result state (success, error, pending...) shown on this screen. Check Status and Close clear the
     * repositories synchronously, but the navigation command only runs on the next frame, so the cleared submit
     * state (null) would otherwise reach the screen first and flash "Sending" while it animates out (PRO-500).
     */
    private var lastResultState: TransactionProgressState? = null

    val state: StateFlow<TransactionProgressState?> =
        combine(
            observeTransactionProposal(),
            observeTransactionSubmitState(),
            isTooLargeSheetDismissed
        ) { proposal, submitState, isSheetDismissed ->
            val frozenState = lastResultState
            when {
                frozenState != null && submitState == null -> {
                    frozenState
                }

                submitState is SubmitProposalState.Result -> {
                    createResultState(proposal, submitState.submitResult, isSheetDismissed)
                        .also { lastResultState = it }
                }

                else -> {
                    createSendingState(proposal)
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null
        )

    private suspend fun createResultState(
        proposal: TransactionProposal,
        result: SubmitResult,
        isSheetDismissed: Boolean
    ): TransactionProgressState =
        when (result) {
            is SubmitResult.Success -> {
                createSuccessState(proposal, result)
            }

            is SubmitResult.NonResubmittableError -> {
                createNonResubmittableErrorState(
                    proposal = proposal,
                    result = result,
                    isSheetDismissed = isSheetDismissed
                )
            }

            is SubmitResult.GrpcFailure -> {
                createPendingState(proposal, result)
            }

            is SubmitResult.Partial -> {
                createFundsStuckState(result)
            }
        }

    private fun createFundsStuckState(result: SubmitResult.Partial): TransactionProgressState =
        TransactionProgressState(
            back = backHandler,
            background = ERROR,
            title = stringRes(R.string.transaction_failedSend),
            subtitle = stringRes(R.string.send_confirmation_multiple_trx_failure_text).withStyle(),
            middleButton = null,
            secondaryButton =
                ButtonState(
                    text = stringRes(R.string.send_confirmation_multiple_trx_failure_copy_button),
                    onClick = { copyToClipboard(value = result.txIds.joinToString()) },
                    style = ButtonStyle.TERTIARY,
                    icon = R.drawable.ic_copy
                ),
            primaryButton =
                ButtonState(
                    text = stringRes(R.string.errorPage_action_contactSupport),
                    onClick = { viewModelScope.launch { sendEmail(result) } },
                    style = ButtonStyle.PRIMARY
                ),
            image = imageRes(R.drawable.ic_multi_trx_send_failed),
            transactionIds = result.txIds.map { stringRes(it) },
            showAppBar = true
        )

    private suspend fun createSendingState(proposal: TransactionProposal?) =
        TransactionProgressState(
            back = BackNavigation.BackHandler {},
            subtitle =
                when (proposal) {
                    is ShieldTransactionProposal -> {
                        stringRes(R.string.send_shieldingInfo).withStyle()
                    }

                    is SwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_sendingInfo).withStyle()
                    }

                    is MigrationSweepTransactionProposal -> {
                        proposal.saplingSweepSubtitle(DesignR.string.saplingMigration_progress_sendingWithAmount)
                            ?: stringRes(DesignR.string.migrationSending_subtitle).withStyle()
                    }

                    is TPQMigrationTransactionProposal -> {
                        stringRes(
                            DesignR.string.pqMigration_progress_subtitleWithAmount,
                            stringRes(proposal.amountReceived).asPrivacySensitive()
                        ).withStyle()
                    }

                    else -> {
                        styledStringResource(
                            R.string.send_sendingInfo,
                            getAddressAbbreviated()
                        )
                    }
                },
            title =
                when (proposal) {
                    is ShieldTransactionProposal -> stringRes(R.string.send_confirmation_sending_title_transparent)
                    is TPQMigrationTransactionProposal -> stringRes(DesignR.string.pqMigration_progress_title)
                    else -> stringRes(R.string.send_confirmation_sending_title)
                },
            middleButton = null,
            primaryButton = null,
            secondaryButton = null,
            background = null,
            image = loadingImageRes(),
            isContentCentered = proposal is TPQMigrationTransactionProposal,
            medallion = QuantumSafeMedallionStyle.MOVING.takeIf { proposal is TPQMigrationTransactionProposal }
        )

    private val tpqMigrationSuccessTime: ZonedDateTime by lazy { ZonedDateTime.now() }

    private suspend fun createSuccessState(
        proposal: TransactionProposal,
        result: SubmitResult.Success
    ): TransactionProgressState {
        if (proposal is TPQMigrationTransactionProposal) {
            return TransactionProgressState.createTPQMigrationSuccess(
                amountReceived = proposal.amountReceived,
                fee = proposal.fee,
                time = tpqMigrationSuccessTime,
                back = backHandler,
                onViewBalances = viewTransactionsAfterSuccessfulProposal::viewBalances
            )
        }
        val txId = result.txIds.lastOrNull()
        return TransactionProgressState(
            back = backHandler,
            background = SUCCESS,
            title =
                when (proposal) {
                    is ShieldTransactionProposal -> stringRes(R.string.send_successShielding)
                    else -> stringRes(R.string.send_success)
                },
            subtitle =
                when (proposal) {
                    is ShieldTransactionProposal -> {
                        stringRes(R.string.send_successShieldingInfo).withStyle()
                    }

                    is ExactInputSwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_successSwapInfo).withStyle()
                    }

                    is ExactOutputSwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_successPayInfo).withStyle()
                    }

                    is MigrationSweepTransactionProposal -> {
                        proposal.saplingSweepSubtitle(DesignR.string.saplingMigration_progress_successWithAmount)
                            ?: stringRes(DesignR.string.migrationSuccess_subtitle).withStyle()
                    }

                    else -> {
                        styledStringResource(
                            R.string.send_successInfo,
                            getAddressAbbreviated()
                        )
                    }
                },
            middleButton =
                when (proposal) {
                    is ExactInputSwapTransactionProposal,
                    is ExactOutputSwapTransactionProposal -> {
                        null
                    }

                    else -> {
                        if (txId != null) {
                            ButtonState(
                                text = stringRes(R.string.send_viewTransaction),
                                onClick = { onViewTransactionDetailClick(txId) }
                            )
                        } else {
                            null
                        }
                    }
                },
            secondaryButton =
                when (proposal) {
                    is ExactInputSwapTransactionProposal,
                    is ExactOutputSwapTransactionProposal -> {
                        ButtonState(
                            text = stringRes(R.string.general_close),
                            onClick = ::onCloseClick,
                            style = ButtonStyle.SECONDARY
                        )
                    }

                    else -> {
                        null
                    }
                },
            primaryButton =
                when (proposal) {
                    is ExactInputSwapTransactionProposal,
                    is ExactOutputSwapTransactionProposal -> {
                        if (txId != null) {
                            ButtonState(
                                text = stringRes(R.string.swapAndPay_checkStatus),
                                onClick = { onViewTransactionDetailClick(txId) },
                                style = ButtonStyle.PRIMARY
                            )
                        } else {
                            null
                        }
                    }

                    is MigrationSweepTransactionProposal -> {
                        ButtonState(
                            text = stringRes(R.string.general_close),
                            onClick = ::onCloseClick,
                            style = ButtonStyle.PRIMARY
                        )
                    }

                    else -> {
                        ButtonState(
                            text = stringRes(R.string.general_close),
                            onClick = ::onCloseClick,
                            style = ButtonStyle.TERTIARY
                        )
                    }
                },
            image = imageRes(listOf(R.drawable.ic_fist_punch, R.drawable.ic_face_star).random())
        )
    }

    @Suppress("CyclomaticComplexMethod")
    private fun createPendingState(
        proposal: TransactionProposal,
        result: SubmitResult.GrpcFailure
    ): TransactionProgressState {
        val txId = result.txIds.lastOrNull()
        return TransactionProgressState(
            back = backHandler,
            background = PENDING,
            title =
                when (proposal) {
                    // Same shape as this block's RegularTransactionProposal/default arm — a
                    // send-max sweep has no destination/memo of its own to show.
                    is Zip321TransactionProposal,
                    is RegularTransactionProposal,
                    is TPQMigrationTransactionProposal,
                    is MigrationSweepTransactionProposal -> {
                        stringRes(R.string.send_pendingTitle)
                    }

                    is ExactInputSwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_pendingSwapTitle)
                    }

                    is ExactOutputSwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_pendingPayTitle)
                    }

                    is ShieldTransactionProposal -> {
                        stringRes(R.string.send_pendingShieldingTitle)
                    }
                },
            subtitle =
                result.pendingDescription()
                    ?: when (proposal) {
                        // Same shape as this block's RegularTransactionProposal/default arm — a
                        // send-max sweep has no destination/memo of its own to show.
                        is Zip321TransactionProposal,
                        is RegularTransactionProposal,
                        is TPQMigrationTransactionProposal,
                        is MigrationSweepTransactionProposal -> {
                            stringRes(R.string.send_pendingInfo)
                        }

                        is ExactInputSwapTransactionProposal -> {
                            stringRes(R.string.swapAndPay_pendingSwapInfo)
                        }

                        is ExactOutputSwapTransactionProposal -> {
                            stringRes(R.string.swapAndPay_pendingPayInfo)
                        }

                        is ShieldTransactionProposal -> {
                            stringRes(R.string.send_pendingShieldingInfo)
                        }
                    }.withStyle(),
            middleButton =
                when (proposal) {
                    is ExactInputSwapTransactionProposal,
                    is ExactOutputSwapTransactionProposal -> {
                        null
                    }

                    else -> {
                        if (txId != null) {
                            ButtonState(
                                text = stringRes(R.string.send_viewTransaction),
                                onClick = { onViewTransactionDetailClick(txId) }
                            )
                        } else {
                            null
                        }
                    }
                },
            secondaryButton =
                when (proposal) {
                    is ExactInputSwapTransactionProposal,
                    is ExactOutputSwapTransactionProposal -> {
                        ButtonState(
                            text = stringRes(R.string.general_close),
                            onClick = ::onCloseClick,
                            style = ButtonStyle.SECONDARY
                        )
                    }

                    else -> {
                        null
                    }
                },
            primaryButton =
                when (proposal) {
                    is ExactInputSwapTransactionProposal,
                    is ExactOutputSwapTransactionProposal -> {
                        if (txId != null) {
                            ButtonState(
                                text = stringRes(R.string.swapAndPay_checkStatus),
                                onClick = { onViewTransactionDetailClick(txId) },
                                style = ButtonStyle.PRIMARY
                            )
                        } else {
                            null
                        }
                    }

                    else -> {
                        ButtonState(
                            text = stringRes(R.string.general_close),
                            onClick = ::onCloseClick,
                            style = ButtonStyle.TERTIARY
                        )
                    }
                },
            image = imageRes(listOf(R.drawable.ic_fist_punch, R.drawable.ic_face_star).random())
        )
    }

    private fun createNonResubmittableErrorState(
        proposal: TransactionProposal,
        result: SubmitResult.NonResubmittableError,
        isSheetDismissed: Boolean
    ): TransactionProgressState =
        TransactionProgressState(
            back = backHandler,
            background = ERROR,
            sheet =
                result.tooManyNotesSheet(isDismissed = isSheetDismissed) {
                    isTooLargeSheetDismissed.update { true }
                },
            title =
                if (proposal is ShieldTransactionProposal) {
                    stringRes(R.string.send_failureShielding)
                } else {
                    stringRes(R.string.transaction_failedSend)
                },
            subtitle =
                when {
                    // Checked first — anchor errors can occur on any proposal type (swap, shield, regular)
                    // and the sync-guidance message is correct in all cases.
                    result.isAnchorError() -> {
                        stringRes(R.string.send_confirmation_failure_anchor_subtitle)
                    }

                    proposal is ExactInputSwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_failureSwapInfo)
                    }

                    proposal is ExactOutputSwapTransactionProposal -> {
                        stringRes(R.string.swapAndPay_failureSwapInfo)
                    }

                    proposal is ShieldTransactionProposal -> {
                        stringRes(R.string.send_failureShieldingInfo)
                    }

                    else -> {
                        stringRes(R.string.send_failureInfo)
                    }
                }.withStyle(),
            middleButton = null,
            secondaryButton =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = {
                        viewModelScope.launch {
                            when (result) {
                                is SubmitResult.Error -> sendEmail(result)
                                is SubmitResult.Failure -> sendEmail(result)
                            }
                        }
                    },
                    style = ButtonStyle.TERTIARY
                ),
            primaryButton =
                ButtonState(
                    text = stringRes(R.string.general_close),
                    onClick = ::onCloseClick,
                    style = ButtonStyle.PRIMARY
                ),
            image =
                imageRes(
                    listOf(
                        R.drawable.ic_skull,
                        R.drawable.ic_cloud_eyes,
                        R.drawable.ic_face_horns
                    ).random()
                )
        )

    private suspend fun getAddressAbbreviated(): StyledStringResource {
        val address = (getTransactionProposal() as? SendTransactionProposal)?.destination?.address
        return address?.let { stringResByAddress(it) } ?: stringRes("").withStyle()
    }

    private fun onLoadingBack() =
        viewModelScope.launch {
            if (observeTransactionProposal.observeNullable().first() == null) onCloseClick()
        }

    private fun onCloseClick() = viewTransactionsAfterSuccessfulProposal()

    private fun onViewTransactionDetailClick(txId: String) = viewTransactionDetailAfterSuccessfulProposal(txId)
}

/**
 * Sapling → Ironwood copy for a sweep that draws from Sapling, naming only the amount this transaction moves
 * ([cash.z.ecc.android.sdk.model.Proposal.totalPaymentAmount], after the fee) and hidden under Hide Balances;
 * never the whole Sapling balance, which may take several sweeps. Null for an Orchard sweep, so the caller keeps
 * its generic Orchard → Ironwood copy.
 */
internal fun MigrationSweepTransactionProposal.saplingSweepSubtitle(
    @StringRes resource: Int
): StyledStringResource? {
    if (proposal.amountDrawnFrom(TransactionPool.SAPLING).value <= 0L) return null
    val moved = proposal.totalPaymentAmount()
    return stringRes(resource, stringRes(moved).asPrivacySensitive()).withStyle()
}

/**
 * Subtitle shown on the pending screen for a resubmittable [SubmitResult.GrpcFailure]. A timeout
 * gets dedicated copy ("may still have been broadcast"); a non-timeout failure surfaces its
 * description when present. Returns null when there is nothing failure-specific to show, so the
 * caller falls back to the proposal-type default subtitle.
 */
internal fun SubmitResult.GrpcFailure.pendingDescription(): StyledStringResource? =
    when (reason) {
        SubmitResult.GrpcFailure.Reason.TIMEOUT -> {
            stringRes(R.string.send_pendingTimeoutInfo).withStyle()
        }

        null -> {
            description
                ?.takeIf { it.isNotBlank() }
                ?.let { stringRes(it).withStyle() }
        }
    }

/**
 * The too-many-notes sheet over the failure screen, or null when the failure is not about size or the sheet was
 * dismissed. Its single OK only dismisses it, like back and the scrim, in both cases: after a refused payment (whose
 * notes stay locked until it expires) and when the SDK refused to create it within the bound. The amount to clear and
 * focus belongs to the Send, Swap or Pay form, which is not on screen here; the failure screen's own buttons lead on.
 */
internal fun SubmitResult.NonResubmittableError.tooManyNotesSheet(
    isDismissed: Boolean,
    onDismiss: () -> Unit
): MaxTooManyNotesSheetState? =
    if (!isTooLarge() || isDismissed) null else MaxTooManyNotesSheetState.createCloseOnly(onClose = onDismiss)

/**
 * Whether the transaction was too large: the server refused it as such after it was created, or the SDK refused to
 * create it within the size bound ([isProposalTooLarge]). Either way, the notes it needs do not fit in one transaction.
 */
internal fun SubmitResult.NonResubmittableError.isTooLarge(): Boolean =
    when (this) {
        is SubmitResult.Failure -> rejection == SubmitRejection.TOO_LARGE
        is SubmitResult.Error -> cause.isProposalTooLarge()
    }

// MOB-385 / MOB-1616: TransactionEncoderException.AnchorNotFoundException is the SDK's typed
// signal for this failure (zodl-inc/zodl-android-wallet-sdk#26) — thrown directly from
// createProposedTransactions, and nested as the cause of PcztException.CreatePcztFromProposalException
// from createPcztFromProposal, hence the cause-chain walk.
private fun SubmitResult.NonResubmittableError.isAnchorError(): Boolean {
    var throwable: Throwable? = (this as? SubmitResult.Error)?.cause
    while (throwable != null) {
        if (throwable is TransactionEncoderException.AnchorNotFoundException) {
            return true
        }
        throwable = throwable.cause
    }
    return false
}
