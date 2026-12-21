@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.screen.send.view

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.model.ZecSendExt
import cash.z.ecc.android.sdk.type.AddressType
import cash.z.ecc.sdk.type.ZcashCurrency
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.appbar.ZashiMainTopAppBarState
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppbar
import co.electriccoin.zcash.ui.common.model.Spendability
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.isBelowTPQMinimum
import co.electriccoin.zcash.ui.common.model.isZeroValueSendBlocked
import co.electriccoin.zcash.ui.common.model.spendability
import co.electriccoin.zcash.ui.common.model.tpqMinimumAmountMessage
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.component.AppAlertDialog
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.BlankSurface
import co.electriccoin.zcash.ui.design.component.MaxFeedback
import co.electriccoin.zcash.ui.design.component.MaxTooManyNotesSheetState
import co.electriccoin.zcash.ui.design.component.SendMaxChipState
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.WithoutPersonalizedLearning
import co.electriccoin.zcash.ui.design.component.ZashiAutoSizeText
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiMaxChip
import co.electriccoin.zcash.ui.design.component.ZashiMaxFeedbackSlot
import co.electriccoin.zcash.ui.design.component.ZashiMaxFeedbackSlotDefaults
import co.electriccoin.zcash.ui.design.component.ZashiMaxTooManyNotesSheet
import co.electriccoin.zcash.ui.design.component.ZashiTextField
import co.electriccoin.zcash.ui.design.component.ZashiTextFieldDefaults
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.RobotoMonoFontFamily
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.StringResource.Companion.NUMBER_FORMAT_LOCALE
import co.electriccoin.zcash.ui.design.util.getString
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.pressMorph
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringResByFiatDisplayName
import co.electriccoin.zcash.ui.screen.balances.BalanceWidget
import co.electriccoin.zcash.ui.screen.balances.BalanceWidgetState
import co.electriccoin.zcash.ui.screen.send.SendTag
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import co.electriccoin.zcash.ui.screen.send.model.MemoState
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import co.electriccoin.zcash.ui.screen.send.model.SendAddressBookState
import co.electriccoin.zcash.ui.screen.send.model.SendStage
import co.electriccoin.zcash.ui.screen.send.model.allowsTPQSend
import co.electriccoin.zcash.ui.screen.send.model.error
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

// TODO [#1260]: Cover Send screens UI with tests
// TODO [#1260]: https://github.com/Electric-Coin-Company/zashi-android/issues/1260
@Suppress("LongParameterList")
@Composable
fun Send(
    balanceWidgetState: BalanceWidgetState,
    sendStage: SendStage,
    onCreateZecSend: (ZecSend) -> Unit,
    onBack: () -> Unit,
    onQrScannerOpen: () -> Unit,
    hasCameraFeature: Boolean,
    recipientAddressState: RecipientAddressState,
    onRecipientAddressChange: (String) -> Unit,
    setAmountState: (AmountState) -> Unit,
    amountState: AmountState,
    setMemoState: (MemoState) -> Unit,
    memoState: MemoState,
    selectedAccount: WalletAccount?,
    exchangeRateState: ExchangeRateState,
    sendAddressBookState: SendAddressBookState,
    zashiMainTopAppBarState: ZashiMainTopAppBarState?,
    maxChipState: SendMaxChipState,
    maxFeedback: MaxFeedback? = null,
    amountFocusRequester: FocusRequester = remember { FocusRequester() },
    onTooManyNotesOk: () -> Unit = {},
    isCreatingProposal: Boolean = false,
) {
    if (selectedAccount == null) {
        return
    }

    val hazeState = rememberZashiFrostState()

    BlankBgScaffold(topBar = {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .zashiFrostedHeader(hazeState)
        ) {
            ZashiTopAppbar(
                title = null,
                state = zashiMainTopAppBarState,
                colors =
                    ZcashTheme.colors.topAppBarColors.copyColors(
                        containerColor = Color.Transparent
                    ),
                onBack = onBack
            )
        }
    }) { paddingValues ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .zashiFrostSource(hazeState)
        ) {
            SendMainContent(
                balanceWidgetState = balanceWidgetState,
                selectedAccount = selectedAccount,
                exchangeRateState = exchangeRateState,
                onBack = onBack,
                onCreateZecSend = onCreateZecSend,
                sendStage = sendStage,
                onQrScannerOpen = onQrScannerOpen,
                recipientAddressState = recipientAddressState,
                onRecipientAddressChange = onRecipientAddressChange,
                hasCameraFeature = hasCameraFeature,
                amountState = amountState,
                setAmountState = setAmountState,
                memoState = memoState,
                setMemoState = setMemoState,
                sendState = sendAddressBookState,
                maxChipState = maxChipState,
                maxFeedback = maxFeedback,
                amountFocusRequester = amountFocusRequester,
                isCreatingProposal = isCreatingProposal,
                onTooManyNotesOk = onTooManyNotesOk,
                modifier = Modifier.scaffoldPadding(paddingValues)
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun SendMainContent(
    balanceWidgetState: BalanceWidgetState,
    selectedAccount: WalletAccount,
    exchangeRateState: ExchangeRateState,
    onBack: () -> Unit,
    onCreateZecSend: (ZecSend) -> Unit,
    sendStage: SendStage,
    onQrScannerOpen: () -> Unit,
    recipientAddressState: RecipientAddressState,
    onRecipientAddressChange: (String) -> Unit,
    hasCameraFeature: Boolean,
    amountState: AmountState,
    setAmountState: (AmountState) -> Unit,
    memoState: MemoState,
    setMemoState: (MemoState) -> Unit,
    sendState: SendAddressBookState,
    maxChipState: SendMaxChipState,
    maxFeedback: MaxFeedback?,
    amountFocusRequester: FocusRequester,
    isCreatingProposal: Boolean,
    onTooManyNotesOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // For now, we merge [SendStage.Form] and [SendStage.Proposing] into one stage. We could eventually display a
    // loader if calling the Proposal API takes longer than expected

    WithoutPersonalizedLearning {
        SendForm(
            balanceWidgetState = balanceWidgetState,
            selectedAccount = selectedAccount,
            recipientAddressState = recipientAddressState,
            exchangeRateState = exchangeRateState,
            onRecipientAddressChange = onRecipientAddressChange,
            amountState = amountState,
            setAmountState = setAmountState,
            memoState = memoState,
            setMemoState = setMemoState,
            onCreateZecSend = onCreateZecSend,
            onQrScannerOpen = onQrScannerOpen,
            hasCameraFeature = hasCameraFeature,
            sendState = sendState,
            maxChipState = maxChipState,
            maxFeedback = maxFeedback,
            amountFocusRequester = amountFocusRequester,
            isCreatingProposal = isCreatingProposal,
            modifier = modifier
        )
    }

    if (sendStage is SendStage.SendFailure) {
        SendFailure(
            reason = sendStage.reason?.getValue() ?: sendStage.error,
            onConfirm = onBack
        )
    }

    ZashiMaxTooManyNotesSheet(
        state =
            if (sendStage is SendStage.TooManyNotes) {
                // OK (pacu decision D4): leave the sheet, then the view model clears the amount through
                // `amountClears` and focuses the field through `amountFocusRequests`, both handled by the screen's
                // own Max sheet host, which owns the one amount FocusRequester.
                MaxTooManyNotesSheetState.create(
                    onOk = {
                        onBack()
                        onTooManyNotesOk()
                    },
                    onDismiss = onBack
                )
            } else {
                null
            },
        focusRequests = emptyFlow(),
        focusRequester = amountFocusRequester
    )
}

// TODO [#217]: Need to handle changing of Locale after user input, but before submitting the button.
// TODO [#217]: https://github.com/Electric-Coin-Company/zashi-android/issues/217

// TODO [#1257]: Send.Form TextFields not persisted on a configuration change when the underlying ViewPager is on the
//  Balances page
// TODO [#1257]: https://github.com/Electric-Coin-Company/zashi-android/issues/1257
@Suppress("LongParameterList", "LongMethod")
@Composable
private fun SendForm(
    balanceWidgetState: BalanceWidgetState,
    selectedAccount: WalletAccount,
    recipientAddressState: RecipientAddressState,
    exchangeRateState: ExchangeRateState,
    onRecipientAddressChange: (String) -> Unit,
    amountState: AmountState,
    setAmountState: (AmountState) -> Unit,
    memoState: MemoState,
    setMemoState: (MemoState) -> Unit,
    onCreateZecSend: (ZecSend) -> Unit,
    onQrScannerOpen: () -> Unit,
    hasCameraFeature: Boolean,
    sendState: SendAddressBookState,
    maxChipState: SendMaxChipState,
    maxFeedback: MaxFeedback?,
    amountFocusRequester: FocusRequester,
    isCreatingProposal: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .then(modifier),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(8.dp)

        BalanceWidget(
            state = balanceWidgetState
        )

        Spacer(24.dp)

        // TODO [#1256]: Consider Send.Form TextFields scrolling
        // TODO [#1256]: https://github.com/Electric-Coin-Company/zashi-android/issues/1256

        SendFormAddressTextField(
            hasCameraFeature = hasCameraFeature,
            onQrScannerOpen = onQrScannerOpen,
            recipientAddressState = recipientAddressState,
            selectedAccount = selectedAccount,
            setRecipientAddress = onRecipientAddressChange,
            sendAddressBookState = sendState,
            isEnabled = !isCreatingProposal
        )

        AnimatedVisibility(visible = sendState.isHintVisible) {
            Column {
                Spacer(modifier = Modifier.height(8.dp))
                SendAddressBookHint(Modifier.fillMaxWidth())
            }
        }

        Spacer(Modifier.size(ZcashTheme.dimens.spacingDefault))

        val isMemoFieldAvailable =
            recipientAddressState.address.isEmpty() ||
                recipientAddressState.type is AddressType.Invalid ||
                (recipientAddressState.type is AddressType.Valid && !recipientAddressState.isTransparentLike)

        SendFormAmountTextField(
            amountState = amountState,
            imeAction =
                if (recipientAddressState.isTransparentLike || !isMemoFieldAvailable) {
                    ImeAction.Done
                } else {
                    ImeAction.Next
                },
            isTransparentOrTextRecipient = recipientAddressState.isTransparentLike,
            isTPQRecipient = recipientAddressState.isTPQ,
            exchangeRateState = exchangeRateState,
            setAmountState = setAmountState,
            selectedAccount = selectedAccount,
            maxChipState = maxChipState,
            amountFocusRequester = amountFocusRequester,
            isEnabled = !isCreatingProposal
        )

        Spacer(Modifier.size(ZcashTheme.dimens.spacingDefault))

        SendFormMemoTextField(
            memoState = memoState,
            setMemoState = setMemoState,
            isMemoFieldAvailable = isMemoFieldAvailable,
            isEnabled = !isCreatingProposal,
        )

        Spacer(
            modifier =
                Modifier.weight(1f)
        )

        // 24dp above Review either way: the slot draws its own 24dp below its row, so a plain spacer stands in for it
        if (maxFeedback == null) {
            Spacer(modifier = Modifier.height(ZashiMaxFeedbackSlotDefaults.SpacingToButton))
        } else {
            ZashiMaxFeedbackSlot(feedback = maxFeedback)
        }

        SendButton(
            amountState = amountState,
            memoState = memoState,
            onCreateZecSend = onCreateZecSend,
            recipientAddressState = recipientAddressState,
            selectedAccount = selectedAccount,
            isMaxRequesting = maxChipState.isRequesting,
            isCreatingProposal = isCreatingProposal,
        )
    }
}

/**
 * Review is enabled only when the wallet has something to spend (the same condition that enables Max) and the
 * form rules hold (Figma "Send Max: Round 2": Review is disabled whenever Max is disabled by the balance).
 */
internal fun isReviewEnabled(
    spendability: Spendability,
    isFormValid: Boolean,
    isMaxRequesting: Boolean = false
): Boolean = spendability.allowsPrimaryAction && isFormValid && !isMaxRequesting

@Suppress("CyclomaticComplexMethod")
@Composable
fun SendButton(
    amountState: AmountState,
    memoState: MemoState,
    onCreateZecSend: (ZecSend) -> Unit,
    recipientAddressState: RecipientAddressState,
    selectedAccount: WalletAccount,
    isMaxRequesting: Boolean = false,
    isCreatingProposal: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Common conditions continuously checked for validity
    val sendButtonEnabled =
        isReviewEnabled(
            spendability = selectedAccount.spendability,
            isMaxRequesting = isMaxRequesting,
            isFormValid =
                recipientAddressState.type !is AddressType.Invalid &&
                    recipientAddressState.address.isNotEmpty() &&
                    amountState is AmountState.Valid &&
                    amountState.value.getValue().isNotBlank() &&
                    !selectedAccount.isZeroValueSendBlocked(amountState.zatoshi) &&
                    selectedAccount.canSpend(amountState.zatoshi) == true &&
                    recipientAddressState.allowsTPQSend(selectedAccount, amountState.zatoshi) &&
                    memoState.allowsSendTo(recipientAddressState)
        )

    ZashiButton(
        onClick = {
            scope.launch {
                // SDK side validations
                val zecSendValidation =
                    ZecSendExt.new(
                        locale = NUMBER_FORMAT_LOCALE,
                        destinationString = recipientAddressState.address,
                        zecString = amountState.value.getString(context),
                        memoString = memoState.textToSend(recipientAddressState),
                    )

                when (zecSendValidation) {
                    is ZecSendExt.ZecSendValidation.Valid -> {
                        onCreateZecSend(
                            zecSendValidation.zecSend.copy(
                                destination =
                                    when (recipientAddressState.type) {
                                        is AddressType.Invalid -> {
                                            WalletAddress.Unified.new(recipientAddressState.address)
                                        }

                                        AddressType.Shielded -> {
                                            WalletAddress.Unified.new(recipientAddressState.address)
                                        }

                                        AddressType.Tex -> {
                                            WalletAddress.Tex.new(recipientAddressState.address)
                                        }

                                        AddressType.Transparent -> {
                                            WalletAddress.Transparent.new(recipientAddressState.address)
                                        }

                                        AddressType.Unified -> {
                                            if (recipientAddressState.isTPQ) {
                                                WalletAddress.TPQ.new(recipientAddressState.address)
                                            } else {
                                                WalletAddress.Unified.new(recipientAddressState.address)
                                            }
                                        }

                                        null -> {
                                            WalletAddress.Unified.new(recipientAddressState.address)
                                        }
                                    }
                            )
                        )
                    }

                    is ZecSendExt.ZecSendValidation.Invalid -> {
                        // We do not expect this validation to fail, so logging is enough here
                        // An error popup could be reasonable here as well
                        Twig.warn { "Send failed with: ${zecSendValidation.validationErrors}" }
                    }
                }
            }
        },
        text = stringResource(id = co.electriccoin.zcash.ui.design.R.string.send_review),
        enabled = sendButtonEnabled && !isCreatingProposal,
        isLoading = isCreatingProposal,
        modifier =
            Modifier
                .testTag(SendTag.SEND_FORM_BUTTON)
                .fillMaxWidth()
    )
}

@Suppress("LongMethod")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SendFormAddressTextField(
    sendAddressBookState: SendAddressBookState,
    hasCameraFeature: Boolean,
    onQrScannerOpen: () -> Unit,
    recipientAddressState: RecipientAddressState,
    selectedAccount: WalletAccount,
    setRecipientAddress: (String) -> Unit,
    isEnabled: Boolean = true,
) {
    val focusManager = LocalFocusManager.current
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()

    Column(
        modifier =
            Modifier
                // Animate error show/hide
                .animateContentSize()
                // Scroll TextField above ime keyboard
                .bringIntoViewRequester(bringIntoViewRequester)
    ) {
        Text(
            text = stringResource(id = R.string.send_to),
            color = ZashiColors.Inputs.Default.label,
            style = ZashiTypography.textMd
        )

        Spacer(modifier = Modifier.height(ZcashTheme.dimens.spacingSmall))

        val recipientAddressValue = recipientAddressState.address
        val recipientAddressError = recipientAddressState.error(selectedAccount)?.getValue()

        ZashiTextField(
            singleLine = true,
            maxLines = 1,
            value = recipientAddressValue,
            isEnabled = isEnabled,
            onValueChange = {
                setRecipientAddress(it)
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onFocusEvent { focusState ->
                        if (focusState.isFocused) {
                            scope.launch {
                                bringIntoViewRequester.bringIntoView()
                            }
                        }
                    },
            error = recipientAddressError,
            textStyle = ZashiTypography.textMd.copy(fontFamily = RobotoMonoFontFamily),
            placeholder = {
                Text(
                    text = stringResource(id = R.string.send_addressPlaceholder),
                    style = ZashiTypography.textMd,
                    color = ZashiColors.Inputs.Default.text
                )
            },
            suffix =
                if (hasCameraFeature) {
                    {
                        val addressBookInteractionSource = remember { MutableInteractionSource() }
                        val scannerInteractionSource = remember { MutableInteractionSource() }

                        Row(
                            verticalAlignment = Alignment.Top
                        ) {
                            Image(
                                modifier =
                                    Modifier
                                        .pressMorph(addressBookInteractionSource)
                                        .clickable(
                                            enabled = isEnabled,
                                            onClick = sendAddressBookState.onButtonClick,
                                            role = Role.Button,
                                            indication = ripple(radius = 4.dp),
                                            interactionSource = addressBookInteractionSource
                                        ).testTag(SendTag.SEND_ADDRESS_BOOK_BUTTON),
                                painter = painterResource(sendAddressBookState.mode.icon),
                                contentDescription = stringResource(R.string.send_address_book_content_description),
                            )

                            Spacer(modifier = Modifier.width(4.dp))

                            Image(
                                modifier =
                                    Modifier
                                        .pressMorph(scannerInteractionSource)
                                        .clickable(
                                            enabled = isEnabled,
                                            onClick = onQrScannerOpen,
                                            role = Role.Button,
                                            indication = ripple(radius = 4.dp),
                                            interactionSource = scannerInteractionSource
                                        ).testTag(SendTag.SEND_SCAN_BUTTON),
                                painter = painterResource(R.drawable.qr_code_icon),
                                contentDescription = stringResource(R.string.send_scan_content_description),
                            )

                            // Spacer(modifier = Modifier.width(6.dp))
                        }
                    }
                } else {
                    null
                },
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next
                ),
            keyboardActions =
                KeyboardActions(
                    onNext = {
                        focusManager.moveFocus(FocusDirection.Next)
                    }
                ),
        )
    }
}

@Suppress("LongParameterList", "LongMethod")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SendFormAmountTextField(
    amountState: AmountState,
    imeAction: ImeAction,
    isTransparentOrTextRecipient: Boolean,
    isTPQRecipient: Boolean,
    exchangeRateState: ExchangeRateState,
    setAmountState: (AmountState) -> Unit,
    selectedAccount: WalletAccount,
    maxChipState: SendMaxChipState,
    amountFocusRequester: FocusRequester = remember { FocusRequester() },
    isEnabled: Boolean = true,
) {
    val focusManager = LocalFocusManager.current

    val context = LocalContext.current

    val zcashCurrency = ZcashCurrency.getLocalizedName(context)

    val amountError =
        when (amountState) {
            is AmountState.Invalid -> {
                if (amountState.value.isEmpty()) {
                    null
                } else {
                    stringResource(id = R.string.send_error_invalidAmount)
                }
            }

            is AmountState.Valid -> {
                val spendableShieldedBalance = selectedAccount.spendableShieldedBalance
                if (selectedAccount.isZeroValueSendBlocked(amountState.zatoshi)) {
                    stringResource(id = R.string.send_error_ledgerZeroAmount)
                } else if (isBelowTPQMinimum(isTPQRecipient, amountState.zatoshi)) {
                    tpqMinimumAmountMessage().getValue()
                } else if (spendableShieldedBalance != null && spendableShieldedBalance < amountState.zatoshi) {
                    stringResource(id = R.string.sheet_insufficientBalance_title)
                } else {
                    null
                }
            }
        }

    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    Column(
        modifier =
            Modifier
                // Animate error show/hide
                .animateContentSize()
                // Scroll TextField above ime keyboard
                .bringIntoViewRequester(bringIntoViewRequester)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(id = R.string.send_amount),
                color = ZashiColors.Inputs.Default.label,
                style = ZashiTypography.textMd,
                modifier = Modifier.weight(1f)
            )
            ZashiMaxChip(state = maxChipState)
        }

        Spacer(modifier = Modifier.height(ZcashTheme.dimens.spacingSmall))

        Row(
            modifier = Modifier.fillMaxWidth()
        ) {
            ZashiTextField(
                singleLine = true,
                maxLines = 1,
                isEnabled = isEnabled,
                value = amountState.value.getString(context),
                onValueChange = { newValue ->
                    setAmountState(
                        AmountState.newFromZec(
                            value = newValue,
                            fiatValue = amountState.fiatValue.getString(context),
                            isTransparentOrTextRecipient = isTransparentOrTextRecipient,
                            exchangeRateState = exchangeRateState,
                        )
                    )
                },
                modifier = Modifier.weight(1f),
                innerModifier =
                    ZashiTextFieldDefaults
                        .innerModifier
                        .focusRequester(amountFocusRequester)
                        .testTag(SendTag.SEND_AMOUNT_FIELD),
                error = amountError,
                placeholder = {
                    Text(
                        text =
                            stringResource(
                                id = R.string.send_amount_hint,
                                zcashCurrency
                            ),
                        style = ZashiTypography.textMd,
                        color = ZashiColors.Inputs.Default.text
                    )
                },
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = imeAction
                    ),
                keyboardActions =
                    KeyboardActions(
                        onDone = {
                            focusManager.clearFocus(true)
                        },
                        onNext = {
                            focusManager.moveFocus(FocusDirection.Down)
                        }
                    ),
                prefix = {
                    Image(
                        painter = painterResource(R.drawable.ic_send_zashi),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(color = ZashiColors.Inputs.Default.text),
                    )
                }
            )

            if (exchangeRateState is ExchangeRateState.Data) {
                Spacer(modifier = Modifier.width(12.dp))
                Image(
                    modifier = Modifier.padding(top = 12.dp),
                    painter = painterResource(id = R.drawable.ic_send_convert),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(color = ZcashTheme.colors.secondaryColor),
                )
                Spacer(modifier = Modifier.width(12.dp))
                ZashiTextField(
                    singleLine = true,
                    maxLines = 1,
                    isEnabled = isEnabled && !exchangeRateState.isStale && exchangeRateState.currencyConversion != null,
                    value = amountState.fiatValue.getString(context),
                    onValueChange = { newValue ->
                        setAmountState(
                            AmountState.newFromFiat(
                                value = amountState.value.getString(context),
                                fiatValue = newValue,
                                isTransparentOrTextRecipient = isTransparentOrTextRecipient,
                                exchangeRateState = exchangeRateState,
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        ZashiAutoSizeText(
                            text = stringResByFiatDisplayName(exchangeRateState.expectedCurrency).getValue(),
                            style = ZashiTypography.textMd,
                            color = LocalContentColor.current,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = imeAction
                        ),
                    keyboardActions =
                        KeyboardActions(
                            onDone = {
                                focusManager.clearFocus(true)
                            },
                            onNext = {
                                focusManager.moveFocus(FocusDirection.Down)
                            }
                        ),
                    prefix = {
                        Text(
                            text = exchangeRateState.expectedCurrency.symbol,
                            color =
                                if (!exchangeRateState.isStale) {
                                    ZashiColors.Inputs.Default.text
                                } else {
                                    ZashiColors.Inputs.Disabled.text
                                },
                            style = ZashiTypography.textLg,
                            fontWeight = FontWeight.Bold
                        )
                    }
                )
            }
        }
    }
}

@Suppress("LongMethod")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SendFormMemoTextField(
    isMemoFieldAvailable: Boolean,
    memoState: MemoState,
    setMemoState: (MemoState) -> Unit,
    isEnabled: Boolean = true,
) {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    Column(
        modifier =
            Modifier
                // Animate error show/hide
                .animateContentSize()
                // Scroll TextField above ime keyboard
                .bringIntoViewRequester(bringIntoViewRequester)
    ) {
        Text(
            text = stringResource(id = R.string.send_message),
            color = ZashiColors.Inputs.Default.label,
            style = ZashiTypography.textMd
        )

        Spacer(modifier = Modifier.height(ZcashTheme.dimens.spacingSmall))

        ZashiTextField(
            minLines = if (isMemoFieldAvailable) 4 else 1,
            isEnabled = isEnabled && isMemoFieldAvailable,
            value =
                if (isMemoFieldAvailable) {
                    memoState.text
                } else {
                    ""
                },
            error = if (memoState is MemoState.Correct) null else "",
            onValueChange = {
                setMemoState(MemoState.new(it))
            },
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Default,
                    capitalization = KeyboardCapitalization.Sentences
                ),
            placeholder = {
                if (isMemoFieldAvailable) {
                    Text(
                        text = stringResource(id = R.string.send_memoPlaceholder),
                        style = ZashiTypography.textMd,
                        color = ZashiColors.Inputs.Default.text
                    )
                } else {
                    Text(
                        text = stringResource(R.string.send_info_memo),
                        style = ZashiTypography.textSm,
                        color = ZashiColors.Utility.Gray.utilityGray700
                    )
                }
            },
            leadingIcon =
                if (isMemoFieldAvailable) {
                    null
                } else {
                    {
                        Image(
                            painter = painterResource(id = R.drawable.ic_confirmation_message_info),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(ZashiColors.Utility.Gray.utilityGray500)
                        )
                    }
                },
            colors =
                if (isMemoFieldAvailable) {
                    ZashiTextFieldDefaults.defaultColors()
                } else {
                    ZashiTextFieldDefaults.defaultColors(
                        disabledTextColor = ZashiColors.Inputs.Disabled.text,
                        disabledHintColor = ZashiColors.Inputs.Disabled.hint,
                        disabledBorderColor = Color.Unspecified,
                        disabledContainerColor = ZashiColors.Inputs.Disabled.bg,
                        disabledPlaceholderColor = ZashiColors.Inputs.Disabled.text,
                    )
                },
            modifier = Modifier.fillMaxWidth(),
        )

        if (isMemoFieldAvailable) {
            Text(
                text =
                    stringResource(
                        id = R.string.send_memo_bytes_counter,
                        Memo.MAX_MEMO_LENGTH_BYTES - memoState.byteSize,
                        Memo.MAX_MEMO_LENGTH_BYTES
                    ),
                color =
                    if (memoState is MemoState.Correct) {
                        ZashiColors.Inputs.Default.hint
                    } else {
                        ZashiColors.Inputs.Filled.required
                    },
                textAlign = TextAlign.End,
                style = ZashiTypography.textSm,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = ZcashTheme.dimens.spacingTiny)
            )
        }
    }
}

@Composable
@Preview("SendFailure")
private fun PreviewSendFailure() {
    ZcashTheme {
        BlankSurface {
            SendFailure(
                onConfirm = {},
                reason = "Insufficient balance"
            )
        }
    }
}

@Composable
private fun SendFailure(
    onConfirm: () -> Unit,
    reason: String,
    modifier: Modifier = Modifier
) {
    // TODO [#1276]: Once we ensure that the reason contains a localized message, we can leverage it for the UI prompt
    // TODO [#1276]: Consider adding support for a specific exception in AppAlertDialog
    // TODO [#1276]: https://github.com/Electric-Coin-Company/zashi-android/issues/1276

    AppAlertDialog(
        title = stringResource(id = R.string.send_alert_failure_title),
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(id = R.string.send_dialog_error_text),
                    color = ZcashTheme.colors.textPrimary,
                )

                Spacer(modifier = Modifier.height(ZcashTheme.dimens.spacingDefault))

                Text(
                    text = reason,
                    fontStyle = FontStyle.Italic,
                    color = ZcashTheme.colors.textPrimary,
                )
            }
        },
        confirmButtonText = stringResource(id = co.electriccoin.zcash.ui.design.R.string.general_ok),
        onConfirmButtonClick = onConfirm,
        modifier = modifier
    )
}
