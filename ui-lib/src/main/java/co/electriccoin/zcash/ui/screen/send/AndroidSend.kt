@file:Suppress("ktlint:standard:filename")

package co.electriccoin.zcash.ui.screen.send

import android.content.pm.PackageManager
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.model.toZecString
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.di.koinActivityViewModel
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarVM
import co.electriccoin.zcash.ui.common.compose.LocalActivity
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.usecase.ObserveClearSendUseCase
import co.electriccoin.zcash.ui.common.usecase.PrefillSendData
import co.electriccoin.zcash.ui.common.usecase.PrefillSendUseCase
import co.electriccoin.zcash.ui.common.usecase.ResolveRecipientAddressUseCase
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.component.CircularScreenProgressIndicator
import co.electriccoin.zcash.ui.design.component.ZashiMaxTooManyNotesSheet
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.design.util.StringResource.Companion.NUMBER_FORMAT_LOCALE
import co.electriccoin.zcash.ui.design.util.TickerLocation
import co.electriccoin.zcash.ui.design.util.getString
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.balances.BalanceWidgetArgs
import co.electriccoin.zcash.ui.screen.balances.BalanceWidgetState
import co.electriccoin.zcash.ui.screen.balances.BalanceWidgetVM
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow
import co.electriccoin.zcash.ui.screen.send.ext.Saver
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import co.electriccoin.zcash.ui.screen.send.model.MemoState
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import co.electriccoin.zcash.ui.screen.send.model.SendStage
import co.electriccoin.zcash.ui.screen.send.view.Send
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

@Composable
internal fun WrapSend(args: Send) {
    val activity = LocalActivity.current

    val navigationRouter = koinInject<NavigationRouter>()

    val balanceWidgetVM =
        koinViewModel<BalanceWidgetVM> {
            parametersOf(
                BalanceWidgetArgs(
                    isBalanceButtonEnabled = true,
                    isExchangeRateButtonEnabled = false,
                    showDust = true
                )
            )
        }

    val accountDataSource = koinInject<AccountDataSource>()

    val exchangeRateRepository = koinInject<ExchangeRateRepository>()

    val hasCameraFeature = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    val selectedAccount = accountDataSource.selectedAccount.collectAsStateWithLifecycle(null).value

    val balanceState = balanceWidgetVM.state.collectAsStateWithLifecycle().value

    val exchangeRateState = exchangeRateRepository.state.collectAsStateWithLifecycle().value

    WrapSend(
        balanceWidgetState = balanceState,
        exchangeRateState = exchangeRateState,
        goToQrScanner = {
            navigationRouter.forward(
                ScanArgs(
                    ScanFlow.SEND,
                    isScanZip321Enabled = args.isScanZip321Enabled
                )
            )
        },
        goBack = { navigationRouter.back() },
        hasCameraFeature = hasCameraFeature,
        sendArguments = args,
        selectedAccount = selectedAccount
    )
}

@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@VisibleForTesting
@Composable
internal fun WrapSend(
    balanceWidgetState: BalanceWidgetState,
    exchangeRateState: ExchangeRateState,
    goToQrScanner: () -> Unit,
    goBack: () -> Unit,
    hasCameraFeature: Boolean,
    sendArguments: Send,
    selectedAccount: WalletAccount?,
) {
    val scope = rememberCoroutineScope()

    val viewModel = koinViewModel<SendViewModel>()

    val resolveRecipientAddress = koinInject<ResolveRecipientAddressUseCase>()

    val sendAddressBookState by viewModel.sendAddressBookState.collectAsStateWithLifecycle()

    val topAppBarViewModel = koinActivityViewModel<ZashiTopAppBarVM>()

    val zashiMainTopAppBarState by topAppBarViewModel.state.collectAsStateWithLifecycle()

    val context = LocalContext.current

    val (sendStage, setSendStage) =
        rememberSaveable(stateSaver = SendStage.Saver) { mutableStateOf(SendStage.Form) }

    val (zecSend, setZecSend) = rememberSaveable(stateSaver = ZecSend.Saver) { mutableStateOf(null) }

    val recipientAddressState by viewModel.recipientAddressState.collectAsStateWithLifecycle()

    val maxChipState by viewModel.maxChipState.collectAsStateWithLifecycle()

    val maxFeedback by viewModel.maxFeedbackState.collectAsStateWithLifecycle()
    val tooManyNotesSheet by viewModel.tooManyNotesSheet.collectAsStateWithLifecycle()
    val isCreatingProposal by viewModel.isCreatingProposal.collectAsStateWithLifecycle()
    val amountFocusRequester = remember { FocusRequester() }

    val observeClearSend = koinInject<ObserveClearSendUseCase>()
    val prefillSend = koinInject<PrefillSendUseCase>()

    if (sendArguments.recipientAddress != null && sendArguments.recipientAddressType != null) {
        viewModel.onRecipientAddressChanged(
            RecipientAddressState.new(
                address = sendArguments.recipientAddress,
                type =
                    when (sendArguments.recipientAddressType) {
                        cash.z.ecc.sdk.model.AddressType.UNIFIED,
                        cash.z.ecc.sdk.model.AddressType.TPQ -> AddressType.Unified

                        cash.z.ecc.sdk.model.AddressType.TRANSPARENT -> AddressType.Transparent

                        cash.z.ecc.sdk.model.AddressType.SAPLING -> AddressType.Shielded

                        cash.z.ecc.sdk.model.AddressType.TEX -> AddressType.Tex
                    },
                isTPQ =
                    sendArguments.recipientAddressType == cash.z.ecc.sdk.model.AddressType.TPQ
            )
        )
    }

    // Amount computation:
    val (amountState, setAmountState) =
        rememberSaveable(stateSaver = AmountState.getSaver(context)) {
            // Default amount state
            mutableStateOf(
                AmountState.newFromZec(
                    value = zecSend?.amount?.toZecString(NUMBER_FORMAT_LOCALE) ?: "",
                    fiatValue = "",
                    isTransparentOrTextRecipient = recipientAddressState.isTransparentLike,
                    exchangeRateState = exchangeRateState,
                )
            )
        }
    // New amount state based on the recipient address type (e.g. shielded supports zero funds sending and
    // transparent not)
    LaunchedEffect(recipientAddressState, exchangeRateState) {
        setAmountState(
            if (amountState.value.getString(context).isNotBlank() ||
                amountState.fiatValue.getString(context).isBlank()
            ) {
                AmountState.newFromZec(
                    value = amountState.value.getString(context),
                    fiatValue = amountState.fiatValue.getString(context),
                    isTransparentOrTextRecipient = recipientAddressState.isTransparentLike,
                    exchangeRateState = exchangeRateState,
                    lastFieldChangedByUser = amountState.lastFieldChangedByUser,
                )
            } else {
                AmountState.newFromFiat(
                    value = amountState.value.getString(context),
                    fiatValue = amountState.fiatValue.getString(context),
                    isTransparentOrTextRecipient = recipientAddressState.isTransparentLike,
                    exchangeRateState = exchangeRateState,
                )
            }
        )
    }

    // Memo computation:
    val (memoState, setMemoState) =
        rememberSaveable(stateSaver = MemoState.Saver) {
            mutableStateOf(MemoState.new(zecSend?.memo?.value ?: ""))
        }

    // The view model prices Max with the memo, so it follows every change, including prefill and restore
    LaunchedEffect(memoState.text) { viewModel.onMemoChanged(memoState.text) }

    // Max amount: applied only while the form is shown, so a late result never changes a reviewed amount.
    val isFormStage by rememberUpdatedState(sendStage == SendStage.Form)
    val currentExchangeRateState by rememberUpdatedState(exchangeRateState)
    val currentRecipientIsTransparentLike by rememberUpdatedState(recipientAddressState.isTransparentLike)

    LaunchedEffect(Unit) {
        viewModel.maxAmountResolved.collect {
            if (isFormStage) {
                setAmountState(
                    it.toAmountState(
                        isTransparentOrTextRecipient = currentRecipientIsTransparentLike,
                        exchangeRateState = currentExchangeRateState
                    )
                )
            }
        }
    }

    // The too-many-notes OK: clear the amount; the sheet focuses the field once it is hidden
    LaunchedEffect(Unit) {
        viewModel.amountClears.collect {
            setAmountState(
                AmountState.newFromZec(
                    value = "",
                    fiatValue = "",
                    isTransparentOrTextRecipient = currentRecipientIsTransparentLike,
                    exchangeRateState = currentExchangeRateState,
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        observeClearSend().collect {
            setSendStage(SendStage.Form)
            setZecSend(null)
            viewModel.onRecipientAddressChanged(RecipientAddressState.new("", null), repriceMax = false)
            setAmountState(
                AmountState.newFromZec(
                    value = "",
                    fiatValue = "",
                    isTransparentOrTextRecipient = false,
                    exchangeRateState = exchangeRateState,
                )
            )
            setMemoState(MemoState.new(""))
        }
    }

    LaunchedEffect(Unit) {
        prefillSend().collect {
            when (it) {
                is PrefillSendData.All -> {
                    val recipient = resolveRecipientAddress(it.address.orEmpty())
                    setSendStage(SendStage.Form)
                    setZecSend(null)
                    viewModel.onRecipientAddressChanged(
                        state = recipient,
                        // the payment request brings its own amount
                        repriceMax = false
                    )

                    val fee = it.fee
                    val value =
                        when {
                            fee == null -> it.amount
                            fee > it.amount -> it.amount
                            else -> it.amount - fee
                        }

                    setAmountState(
                        AmountState.newFromZec(
                            value = stringRes(value, TickerLocation.HIDDEN).getString(context),
                            fiatValue = amountState.fiatValue.getString(context),
                            isTransparentOrTextRecipient = recipient.isTransparentLike,
                            exchangeRateState = exchangeRateState,
                        )
                    )
                    setMemoState(MemoState.new(it.memos?.firstOrNull().orEmpty()))
                }

                is PrefillSendData.FromAddressScan -> {
                    val recipient = resolveRecipientAddress(it.address)
                    setSendStage(SendStage.Form)
                    setZecSend(null)
                    viewModel.onRecipientAddressChanged(recipient)
                }
            }
        }
    }

    val back =
        when (sendStage) {
            SendStage.Form -> {
                BackNavigation.PredictiveBack(goBack)
            }

            SendStage.Proposing -> {
                BackNavigation.BackHandler {}
            }

            SendStage.TooManyNotes,
            is SendStage.SendFailure -> {
                BackNavigation.BackHandler { setSendStage(SendStage.Form) }
            }
        }

    ScreenBack(back)

    val recipientValidationJob = remember { mutableStateOf<Job?>(null) }

    if (null == selectedAccount) {
        // TODO [#1146]: Consider moving CircularScreenProgressIndicator from Android layer to View layer
        // TODO [#1146]: Improve this by allowing screen composition and updating it after the data is available
        // TODO [#1146]: https://github.com/Electric-Coin-Company/zashi-android/issues/1146
        CircularScreenProgressIndicator()
    } else {
        Send(
            balanceWidgetState = balanceWidgetState,
            sendStage = sendStage,
            onCreateZecSend = { newZecSend ->
                viewModel.onCreateZecSendClick(
                    newZecSend = newZecSend,
                    amountState = amountState,
                    setSendStage = setSendStage
                )
            },
            onBack = back.onBack,
            onQrScannerOpen = goToQrScanner,
            hasCameraFeature = hasCameraFeature,
            recipientAddressState = recipientAddressState,
            onRecipientAddressChange = { newAddress ->
                recipientValidationJob.value?.cancel()
                recipientValidationJob.value =
                    scope.launch {
                        viewModel.onRecipientAddressChanged(resolveRecipientAddress(newAddress))
                    }
            },
            setAmountState = {
                // Only the user's typing reaches here; Max results and restores write the state directly
                viewModel.onAmountEdited()
                setAmountState(it)
            },
            amountState = amountState,
            setMemoState = setMemoState,
            memoState = memoState,
            selectedAccount = selectedAccount,
            exchangeRateState = exchangeRateState,
            sendAddressBookState = sendAddressBookState,
            zashiMainTopAppBarState = zashiMainTopAppBarState,
            maxChipState = maxChipState,
            maxFeedback = maxFeedback,
            amountFocusRequester = amountFocusRequester,
            onTooManyNotesOk = viewModel::onTooManyNotesOk,
            isCreatingProposal = isCreatingProposal
        )
        ZashiMaxTooManyNotesSheet(
            state = tooManyNotesSheet,
            focusRequests = viewModel.amountFocusRequests,
            focusRequester = amountFocusRequester
        )
    }
}
