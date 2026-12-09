package co.electriccoin.zcash.ui.screen.error

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.SwapProposalStaleException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.model.AccountOperationUnsupportedException
import co.electriccoin.zcash.ui.common.model.KeystoneFirmwareVersion
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.errorCopy
import co.electriccoin.zcash.ui.common.usecase.SendEmailUseCase
import co.electriccoin.zcash.ui.common.viewmodel.STACKTRACE_LIMIT
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.component.ButtonState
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
            onBack = ::onBack,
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
            onBack = ::onBack,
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
            onBack = ::onBack,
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
            onBack = ::onBack,
        )

    /**
     * [AccountOperationUnsupportedException] is a product limitation, not a failure — it gets the
     * copy of its kind instead of the generic title plus a stack trace, and so do [SwapQuoteExpiredException] and
     * [SwapProposalStaleException], which only ask for a new quote: the swap's copy, or the payment's for a quote of
     * an exact output.
     */
    private fun createGeneralErrorState(args: ErrorArgs.General): ErrorState {
        val unsupported =
            (args.exception as? AccountOperationUnsupportedException)?.kind?.errorCopy(viewOnlyContent)
        val unavailableQuoteMode =
            when (val exception = args.exception) {
                is SwapQuoteExpiredException -> exception.mode
                is SwapProposalStaleException -> exception.mode
                else -> null
            }
        return ErrorState(
            title =
                when {
                    unsupported != null -> unsupported.title
                    unavailableQuoteMode != null -> stringRes(R.string.swapAndPay_quoteUnavailable)
                    else -> stringRes(R.string.error_general_title)
                },
            message =
                when {
                    unsupported != null -> {
                        unsupported.message
                    }

                    unavailableQuoteMode == SwapMode.EXACT_OUTPUT -> {
                        stringRes(R.string.swap_quoteUnavailable)
                    }

                    unavailableQuoteMode != null -> {
                        stringRes(R.string.swap_quoteUnavailableSwap)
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
            onBack = ::onBack,
        )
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
            onBack = ::onBack,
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
