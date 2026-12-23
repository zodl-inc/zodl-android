package co.electriccoin.zcash.ui.screen.error

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.SwapProposalStaleException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneFirmwareVersion
import co.electriccoin.zcash.ui.common.model.LedgerMemoNoteDepositException
import co.electriccoin.zcash.ui.common.model.LedgerZeroValueSendException
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.errorCopy
import co.electriccoin.zcash.ui.common.model.isLedgerMemoNoteDepositRefusal
import co.electriccoin.zcash.ui.common.model.recipientRefusalMessage
import co.electriccoin.zcash.ui.common.usecase.SendEmailUseCase
import co.electriccoin.zcash.ui.common.viewmodel.STACKTRACE_LIMIT
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("TooManyFunctions")
class ErrorVM(
    args: ErrorArgs,
    private val navigateToErrorBottom: NavigateToErrorUseCase,
    private val navigationRouter: NavigationRouter,
    private val sendEmailUseCase: SendEmailUseCase,
    private val viewOnlyContent: ViewOnlyContent,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<ErrorState> = MutableStateFlow(createState(args)).asStateFlow()

    override fun onCleared() {
        navigateToErrorBottom.clear()
        super.onCleared()
    }

    private fun onBack() = navigationRouter.back()

    private fun createState(args: ErrorArgs): ErrorState =
        when (args) {
            is ErrorArgs.SyncError -> createSyncErrorState(args)
            is ErrorArgs.ShieldingError -> createShieldingErrorState(args)
            is ErrorArgs.General -> createGeneralErrorState(args)
            is ErrorArgs.ShieldingGeneralError -> createGeneralShieldingErrorState(args)
            is ErrorArgs.KeystoneFirmwareUpdateRequired -> createKeystoneFirmwareUpdateRequiredState(args)
            is ErrorArgs.KeystoneAccountUnsupported -> createKeystoneAccountUnsupportedState(args)
        }

    private fun createSyncErrorState(args: ErrorArgs.SyncError) =
        ErrorState(
            title = stringRes(R.string.smartBanner_help_syncError_title),
            message = stringRes(args.synchronizerError.getStackTrace(STACKTRACE_LIMIT).orEmpty()),
            positive =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                    onClick = { navigationRouter.back() }
                ),
            negative =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = { sendReportClick(args) }
                ),
            back = predictiveBack,
        )

    private fun createKeystoneAccountUnsupportedState(args: ErrorArgs.KeystoneAccountUnsupported) =
        ErrorState(
            title = stringRes(R.string.error_keystone_account_title),
            message = stringRes(R.string.error_keystone_account_message),
            positive =
                ButtonState(
                    text = stringRes(R.string.error_keystone_firmware_close),
                    onClick = { navigationRouter.back() }
                ),
            negative =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = { sendReportClick(args.exception) }
                ),
            back = predictiveBack,
        )

    private fun createKeystoneFirmwareUpdateRequiredState(args: ErrorArgs.KeystoneFirmwareUpdateRequired) =
        ErrorState(
            title = stringRes(R.string.error_keystone_firmware_title),
            message =
                args.exception.detected?.let { detected ->
                    stringRes(
                        R.string.error_keystone_firmware_message,
                        detected.toString(),
                        KeystoneFirmwareVersion.MINIMUM_SUPPORTED.toString()
                    )
                } ?: stringRes(
                    R.string.error_keystone_firmware_message_legacy,
                    KeystoneFirmwareVersion.MINIMUM_SUPPORTED.toString()
                ),
            positive =
                ButtonState(
                    text = stringRes(R.string.error_keystone_firmware_close),
                    onClick = { navigationRouter.back() }
                ),
            negative =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = { sendReportClick(args.exception) }
                ),
            back = predictiveBack,
        )

    private fun createShieldingErrorState(args: ErrorArgs.ShieldingError) =
        ErrorState(
            title = stringRes(R.string.shieldFunds_error_title),
            message =
                when (args.error) {
                    is SubmitResult.Error,
                    is SubmitResult.GrpcFailure -> {
                        stringRes(R.string.shieldFunds_error_gprc_message)
                    }

                    is SubmitResult.Failure -> {
                        stringRes(
                            R.string.shieldFunds_error_failure_message,
                            stringRes(
                                buildString {
                                    appendLine("Error code: ${args.error.code}")
                                    appendLine(args.error.description ?: "Unknown error")
                                }
                            )
                        )
                    }

                    is SubmitResult.Partial -> {
                        stringRes(
                            R.string.shieldFunds_error_failure_message,
                            args.error.statuses.joinToString()
                        )
                    }

                    is SubmitResult.Success -> {
                        stringRes("")
                    }
                },
            positive =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                    onClick = { navigationRouter.back() }
                ),
            negative =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = { sendReportClick(args) }
                ),
            back = predictiveBack,
        )

    /**
     * These failures get their own copy instead of the generic title and stack trace:
     * - [AccountOperationUnsupportedException], a product limitation: the copy of its kind;
     * - a proposal refused because of its recipient ([recipientRefusalMessage]); the recipient's kind is unknown here,
     *   so an invalid amount gets the general copy;
     * - [SwapQuoteExpiredException] and [SwapProposalStaleException], which only ask for a new quote
     *   ([unavailableQuoteMessage]);
     * - [TransactionEncoderException.ProposalSyncRequiredException], a proposal the SDK cannot build until the wallet
     *   has synced further (such as a PQ move while the spendable transparent value is not known): it only asks the
     *   user to wait for the sync and try again.
     */
    private fun createGeneralErrorState(args: ErrorArgs.General): ErrorState {
        val unsupported =
            (args.exception as? AccountOperationUnsupportedException)?.kind?.errorCopy(viewOnlyContent)
        val unavailableQuoteMessage = unavailableQuoteMessage(args.exception)
        val isLedgerZeroValue =
            args.exception is LedgerZeroValueSendException || args.exception.cause is LedgerZeroValueSendException
        val recipientRefusal = args.exception.recipientRefusalMessage(isTPQRecipient = false)
        val isSyncRequired = args.exception is TransactionEncoderException.ProposalSyncRequiredException
        return ErrorState(
            title =
                when {
                    unsupported != null -> {
                        unsupported.title
                    }

                    isSyncRequired -> {
                        stringRes(R.string.smartBanner_help_sync_title)
                    }

                    unavailableQuoteMessage != null -> {
                        stringRes(R.string.swapAndPay_quoteUnavailable)
                    }

                    else -> {
                        stringRes(R.string.error_general_title)
                    }
                },
            message =
                when {
                    unsupported != null -> {
                        unsupported.message
                    }

                    isLedgerZeroValue -> {
                        stringRes(R.string.send_error_ledgerZeroAmount)
                    }

                    isSyncRequired -> {
                        stringRes(R.string.error_syncRequired_message)
                    }

                    recipientRefusal != null -> {
                        recipientRefusal
                    }

                    unavailableQuoteMessage != null -> {
                        unavailableQuoteMessage
                    }

                    else -> {
                        stringRes(
                            R.string.error_general_message,
                            stringRes(args.exception.stackTraceToString().take(STACKTRACE_LIMIT))
                        )
                    }
                },
            positive =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                    onClick = { navigationRouter.back() }
                ),
            negative =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = { sendReportClick(args.exception) }
                ),
            back = predictiveBack,
        )
    }

    /**
     * The reason shown under the unavailable-quote title, or null when [exception] does not leave the swap without a
     * usable quote. A [LedgerMemoNoteDepositException], raised when the only quotes of a swap are memo note deposits a
     * Ledger cannot sign, gets its own reason, never the 0 ZEC copy of a send.
     */
    private fun unavailableQuoteMessage(exception: Exception): StringResource? {
        val mode =
            when (exception) {
                is SwapQuoteExpiredException -> exception.mode
                is SwapProposalStaleException -> exception.mode
                else -> null
            }
        return when {
            exception.isLedgerMemoNoteDepositRefusal() -> {
                stringRes(R.string.swap_error_ledgerMemoNoteDeposit)
            }

            mode == SwapMode.EXACT_OUTPUT -> {
                stringRes(R.string.swap_quoteUnavailable)
            }

            mode != null -> {
                stringRes(R.string.swap_quoteUnavailableSwap)
            }

            else -> {
                null
            }
        }
    }

    private fun createGeneralShieldingErrorState(args: ErrorArgs.ShieldingGeneralError) =
        ErrorState(
            title = stringRes(R.string.shieldFunds_error_title),
            message =
                stringRes(
                    R.string.shieldFunds_error_failure_message,
                    stringRes(args.exception.stackTraceToString().take(STACKTRACE_LIMIT))
                ),
            positive =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                    onClick = { navigationRouter.back() }
                ),
            negative =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.send_report),
                    onClick = { sendReportClick(args.exception) }
                ),
            back = predictiveBack,
        )

    private fun sendReportClick(args: ErrorArgs.ShieldingError) =
        viewModelScope.launch {
            withContext(NonCancellable) {
                navigationRouter.back()
                when (args.error) {
                    is SubmitResult.Failure -> {
                        sendEmailUseCase(args.error)
                    }

                    is SubmitResult.GrpcFailure -> {
                        sendEmailUseCase(args.error)
                    }

                    is SubmitResult.Partial -> {
                        sendEmailUseCase(args.error)
                    }

                    is SubmitResult.Error -> {
                        sendEmailUseCase(args.error)
                    }

                    is SubmitResult.Success -> {
                        // do nothing
                    }
                }
            }
        }

    private fun sendReportClick(args: ErrorArgs.SyncError) =
        viewModelScope.launch {
            withContext(NonCancellable) {
                navigationRouter.back()
                sendEmailUseCase(args.synchronizerError)
            }
        }

    private fun sendReportClick(exception: Exception) =
        viewModelScope.launch {
            withContext(NonCancellable) {
                navigationRouter.back()
                sendEmailUseCase(exception)
            }
        }
}
