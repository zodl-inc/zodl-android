@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.screen.reviewtransaction

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cash.z.ecc.android.sdk.model.FiatCurrency
import cash.z.ecc.android.sdk.model.FiatCurrencyConversion
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.fixture.ZatoshiFixture
import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarTags
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.BlankBgScaffold
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ChipButtonState
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.StyledBalance
import co.electriccoin.zcash.ui.design.component.StyledBalanceDefaults
import co.electriccoin.zcash.ui.design.component.SwapQuoteHeaderState
import co.electriccoin.zcash.ui.design.component.SwapTokenAmountState
import co.electriccoin.zcash.ui.design.component.TextFieldState
import co.electriccoin.zcash.ui.design.component.ZashiBottomBar
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiCheckbox
import co.electriccoin.zcash.ui.design.component.ZashiChipButton
import co.electriccoin.zcash.ui.design.component.ZashiConfirmationBottomSheet
import co.electriccoin.zcash.ui.design.component.ZashiHorizontalDivider
import co.electriccoin.zcash.ui.design.component.ZashiIconButton
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiSwapQuoteHeader
import co.electriccoin.zcash.ui.design.component.ZashiTextField
import co.electriccoin.zcash.ui.design.component.ZashiTextFieldDefaults
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarBackNavigation
import co.electriccoin.zcash.ui.design.component.rememberZashiFrostState
import co.electriccoin.zcash.ui.design.component.zashiFrostSource
import co.electriccoin.zcash.ui.design.component.zashiFrostedFooter
import co.electriccoin.zcash.ui.design.component.zashiFrostedHeader
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.balances.LocalBalancesAvailable
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.Compose
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.TickerLocation
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.design.util.styleAsAddress
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.balances.BalanceWidgetHeader
import co.electriccoin.zcash.ui.screen.common.PrivacyDisclaimerCard
import co.electriccoin.zcash.ui.screen.exchangerate.widget.StyledExchangeLabel
import kotlin.time.Clock

@Suppress("CyclomaticComplexMethod")
@Composable
fun ReviewTransactionView(state: ReviewTransactionState) {
    val hazeState = rememberZashiFrostState()
    BlankBgScaffold(
        topBar = {
            ZashiSmallTopAppBar(
                title = (state.header?.appBarTitle ?: state.title).getValue(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedHeader(hazeState),
                colors =
                    ZcashTheme.colors.topAppBarColors.copyColors(
                        containerColor = Color.Transparent
                    ),
                navigationAction = {
                    ZashiTopAppBarBackNavigation(
                        onBack = state.back.onBack,
                        modifier = Modifier.testTag(ZashiTopAppBarTags.BACK)
                    )
                },
                regularActions =
                    state.header?.let { header ->
                        {
                            ZashiIconButton(header.helpButton)
                            Spacer(20.dp)
                        }
                    }
            )
        },
        bottomBar = {
            BottomBar(
                state = state,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .zashiFrostedFooter(hazeState)
            )
        }
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .zashiFrostSource(hazeState)
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .scaffoldPadding(it)
            ) {
                state.header?.let { header ->
                    Text(
                        text = header.heading.getValue(),
                        style = ZashiTypography.header6,
                        fontWeight = FontWeight.SemiBold,
                        color = ZashiColors.Text.textPrimary,
                    )
                    Spacer(4.dp)
                    Text(
                        text = header.subheading.getValue(),
                        style = ZashiTypography.textSm,
                        color = ZashiColors.Text.textPrimary,
                    )
                    Spacer(8.dp)
                }
                state.items.forEach { item ->
                    when (item) {
                        is SummaryRowState -> {
                            Spacer(16.dp)
                            SummaryRowWidget(item)
                        }

                        is AmountState -> {
                            AmountWidget(item)
                        }

                        is ExactOutputQuoteState -> {
                            SimpleAmountWidget(item)
                            Spacer(4.dp)
                        }

                        is ReceiverState -> {
                            Spacer(24.dp)
                            ReceiverWidget(item)
                        }

                        is SenderState -> {
                            Spacer(20.dp)
                            SenderWidget(item)
                            Spacer(16.dp)
                        }

                        is ReceiverExpandedState -> {
                            Spacer(8.dp)
                            ReceiverExpandedWidget(item)
                        }

                        is FinancialInfoState -> {
                            Spacer(16.dp)
                            FinancialInfoWidget(item)
                        }

                        is MessageState -> {
                            Spacer(16.dp)
                            MessageWidget(item)
                        }

                        is MessagePlaceholderState -> {
                            Spacer(16.dp)
                            MessagePlaceholderWidget(item)
                        }

                        is OrchardPrivacyWarningState -> {
                            Spacer(16.dp)
                            PrivacyDisclaimerCard(title = item.title, body = item.body)
                        }

                        is SimpleListItemState -> {
                            Spacer(12.dp)
                            ListItemWidget(item)
                        }

                        is AcknowledgementState -> {
                            Spacer(24.dp)
                            AcknowledgementCard(item)
                        }

                        DividerState -> {
                            Spacer(12.dp)
                            ZashiHorizontalDivider(
                                color = ZashiColors.Surfaces.strokeSecondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(32.dp))
            }
        }

        ZashiConfirmationBottomSheet(state.orchardWarningSheet)
    }
}

@Composable
private fun ReceiverExpandedWidget(state: ReceiverExpandedState) {
    Column {
        Text(
            state.title.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (state.name != null) {
            Text(
                state.name.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Inputs.Filled.label,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        Text(
            state.address.getValue(),
            style = ZashiTypography.textXs,
            color = ZashiColors.Text.textPrimary
        )

        Spacer(Modifier.height(16.dp))

        Row {
            ZashiChipButton(
                state = state.showButton,
                modifier = Modifier.padding(end = 8.dp)
            )
            Spacer(Modifier.width(12.dp))
            state.saveButton?.let {
                ZashiChipButton(
                    state = it
                )
            }
        }
    }
}

@Composable
private fun SenderWidget(state: SenderState) {
    Column {
        Text(
            text = state.title.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.icon.Compose(modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(16.dp))
            Text(
                text = state.name.getValue(),
                style = ZashiTypography.textMd,
                color = ZashiColors.Text.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ReceiverWidget(state: ReceiverState) {
    Column {
        Text(
            state.title.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (state.name != null) {
            Text(
                state.name.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Inputs.Filled.label,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        Text(
            state.address.getValue(),
            style = ZashiTypography.textXs,
            color = ZashiColors.Text.textPrimary
        )
    }
}

@Composable
private fun MessageWidget(state: MessageState) {
    Column {
        Text(
            state.title.getValue(),
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.Medium,
            color = ZashiColors.Text.textTertiary
        )

        Spacer(modifier = Modifier.height(8.dp))

        ZashiTextField(
            state = TextFieldState(value = state.message, isEnabled = false) {},
            modifier =
                Modifier
                    .fillMaxWidth(),
            colors =
                ZashiTextFieldDefaults.defaultColors(
                    disabledTextColor = ZashiColors.Inputs.Filled.text,
                    disabledHintColor = ZashiColors.Inputs.Disabled.hint,
                    disabledBorderColor = Color.Unspecified,
                    disabledContainerColor = ZashiColors.Inputs.Disabled.bg,
                    disabledPlaceholderColor = ZashiColors.Inputs.Disabled.text,
                ),
            minLines = 4
        )
    }
}

@Composable
private fun MessagePlaceholderWidget(state: MessagePlaceholderState) {
    Column {
        Text(
            state.title.getValue(),
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.Medium,
            color = ZashiColors.Text.textTertiary
        )

        Spacer(modifier = Modifier.height(8.dp))

        ZashiTextField(
            state = TextFieldState(value = stringRes(""), isEnabled = false) {},
            modifier =
                Modifier
                    .fillMaxWidth(),
            colors =
                ZashiTextFieldDefaults.defaultColors(
                    disabledTextColor = ZashiColors.Inputs.Filled.text,
                    disabledHintColor = ZashiColors.Inputs.Disabled.hint,
                    disabledBorderColor = Color.Unspecified,
                    disabledContainerColor = ZashiColors.Inputs.Disabled.bg,
                    disabledPlaceholderColor = ZashiColors.Inputs.Disabled.text,
                ),
            placeholder = {
                Text(
                    text = state.message.getValue(),
                    style = ZashiTypography.textSm,
                    color = ZashiColors.Utility.Gray.utilityGray700
                )
            },
            leadingIcon = {
                Image(
                    painter = painterResource(state.icon),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(ZashiColors.Utility.Gray.utilityGray500)
                )
            }
        )
    }
}

@Composable
private fun FinancialInfoWidget(state: FinancialInfoState) {
    Row {
        Text(
            modifier = Modifier.weight(1f),
            text = state.title.getValue(),
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.Medium,
            color = ZashiColors.Text.textTertiary
        )

        StyledBalance(
            balance = state.amount,
            isHideBalances = LocalBalancesAvailable.current.not(),
            textStyle =
                StyledBalanceDefaults.textStyles(
                    mostSignificantPart = ZashiTypography.textSm.copy(fontWeight = FontWeight.SemiBold),
                    leastSignificantPart =
                        ZashiTypography.textXxs.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 8.sp,
                        )
                ),
        )
    }
}

@Composable
private fun ListItemWidget(state: SimpleListItemState) {
    Row {
        Text(
            modifier = Modifier.weight(1f),
            text = state.title.getValue(),
            style = ZashiTypography.textSm,
            fontWeight = FontWeight.Medium,
        )

        Column(
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = state.text.getValue(),
                style = ZashiTypography.textSm,
                fontWeight = FontWeight.Medium
            )

            if (state.subtext != null) {
                Text(
                    text = state.subtext.getValue(),
                    style = ZashiTypography.textXs,
                    fontWeight = FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun AmountWidget(state: AmountState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        state.title?.let {
            Text(
                text = state.title.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textPrimary
            )
        }
        BalanceWidgetHeader(
            zatoshi = state.amount,
        )
        StyledExchangeLabel(
            zatoshi = state.amount,
            state = state.exchangeRate,
            isHideBalances = LocalBalancesAvailable.current.not(),
            style = ZashiTypography.textMd.copy(fontWeight = FontWeight.SemiBold),
            textColor = ZashiColors.Text.textPrimary
        )
    }
}

@Composable
private fun SimpleAmountWidget(state: ExactOutputQuoteState) {
    CompositionLocalProvider(
        LocalBalancesAvailable provides true
    ) {
        ZashiSwapQuoteHeader(
            state = state.state
        )
    }
}

@Composable
private fun SummaryRowWidget(state: SummaryRowState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = state.label.getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            state.icon?.let {
                it.Compose(
                    colorFilter = ColorFilter.tint(ZashiColors.Text.textPrimary),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(8.dp)
            }
            Text(
                text = state.value.getValue(),
                style = ZashiTypography.textSm,
                fontWeight = FontWeight.Medium,
                color = ZashiColors.Text.textPrimary,
            )
        }
    }
}

/** A grey card whose whole surface toggles its checkbox (the acknowledgement of the PQ migration review). */
@Composable
private fun AcknowledgementCard(state: AcknowledgementState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = ZashiColors.Surfaces.bgSecondary,
    ) {
        ZashiCheckbox(
            state = state.checkbox,
            modifier = Modifier.fillMaxWidth(),
            spacing = 12.dp,
            contentPadding = PaddingValues(16.dp),
            indicatorSize = ACKNOWLEDGEMENT_CHECKBOX_SIZE,
        )
    }
}

/** The acknowledgement checkbox is larger than the default one, as in Figma and on iOS. */
private val ACKNOWLEDGEMENT_CHECKBOX_SIZE = 20.dp

@Composable
private fun BottomBar(
    state: ReviewTransactionState,
    modifier: Modifier = Modifier
) {
    ZashiBottomBar(
        modifier = modifier,
        isElevated = false,
        color = Color.Transparent
    ) {
        state.pinnedItems.forEach { item ->
            if (item is AcknowledgementState) {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) { AcknowledgementCard(item) }
                Spacer(24.dp)
            }
        }
        ZashiButton(
            state = state.primaryButton,
            modifier =
                Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .testTag(ReviewTransactionTag.REVIEW_TX_PRIMARY_BUTTON)
        )
    }
}

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        ReviewTransactionView(
            state =
                ReviewTransactionState(
                    title = stringRes("Review"),
                    items =
                        listOf(
                            AmountState(
                                title = stringRes("Total Amount"),
                                amount = ZatoshiFixture.new(),
                                exchangeRate =
                                    ExchangeRateState.Data(
                                        currencyConversion =
                                            FiatCurrencyConversion(
                                                timestamp = Clock.System.now(),
                                                priceOfZec = 50.0
                                            ),
                                        isLoading = false,
                                        isStale = false,
                                        isRefreshEnabled = false,
                                        onRefresh = {}
                                    ),
                            ),
                            ReceiverState(
                                title = stringRes("Total Amount"),
                                name = stringRes("Receiver Name"),
                                address = stringRes("Receiver Address").styleAsAddress()
                            ),
                            SenderState(
                                title = stringRes("Sending from"),
                                icon = imageRes(R.drawable.ic_item_keystone),
                                name = stringRes("Keystone wallet"),
                            ),
                            FinancialInfoState(
                                title = stringRes("Amount"),
                                amount = ZatoshiFixture.new()
                            ),
                            FinancialInfoState(
                                title = stringRes("Fee"),
                                amount = ZatoshiFixture.new()
                            ),
                            MessageState(
                                title = stringRes("Message"),
                                message = stringRes("Message"),
                            )
                        ),
                    primaryButton =
                        ButtonState(
                            stringRes("Confirm with Keystone")
                        ),
                    back = BackNavigation.BackHandler {},
                )
        )
    }

@PreviewScreens
@Composable
private fun ColoredSenderPreview() =
    ZcashTheme {
        ReviewTransactionView(
            state =
                ReviewTransactionState(
                    title = stringRes("Review"),
                    items =
                        listOf(
                            SenderState(
                                title = stringRes("Sending from"),
                                icon =
                                    ImageResource.Layered(
                                        background = Color(PREVIEW_COLOR),
                                        foreground = ImageResource.ByDrawable(R.drawable.ic_item_zodl_glyph)
                                    ),
                                name = stringRes("Zodl"),
                            ),
                            FinancialInfoState(
                                title = stringRes("Fee"),
                                amount = ZatoshiFixture.new()
                            ),
                        ),
                    primaryButton = ButtonState(stringRes("Send")),
                    back = BackNavigation.BackHandler {},
                )
        )
    }

@PreviewScreens
@Composable
private fun TransparentPreview() =
    ZcashTheme {
        ReviewTransactionView(
            state =
                ReviewTransactionState(
                    title = stringRes("Review"),
                    items =
                        listOf(
                            AmountState(
                                title = stringRes("Total Amount"),
                                amount = ZatoshiFixture.new(),
                                exchangeRate =
                                    ExchangeRateState.Data(
                                        currencyConversion =
                                            FiatCurrencyConversion(
                                                timestamp = Clock.System.now(),
                                                priceOfZec = 50.0
                                            ),
                                        isLoading = false,
                                        isStale = false,
                                        isRefreshEnabled = false,
                                        onRefresh = {}
                                    ),
                            ),
                            ReceiverState(
                                title = stringRes("Total Amount"),
                                name = stringRes("Receiver Name"),
                                address = stringRes("Receiver Address").styleAsAddress()
                            ),
                            SenderState(
                                title = stringRes("Sending from"),
                                icon = imageRes(R.drawable.ic_item_keystone),
                                name = stringRes("Keystone wallet"),
                            ),
                            FinancialInfoState(
                                title = stringRes("Amount"),
                                amount = ZatoshiFixture.new()
                            ),
                            FinancialInfoState(
                                title = stringRes("Fee"),
                                amount = ZatoshiFixture.new()
                            ),
                            MessagePlaceholderState(
                                title = stringRes("Message"),
                                message = stringRes(co.electriccoin.zcash.ui.R.string.send_info_memo),
                                icon = co.electriccoin.zcash.ui.R.drawable.ic_confirmation_message_info,
                            )
                        ),
                    primaryButton =
                        ButtonState(
                            stringRes("Confirm with Keystone")
                        ),
                    back = BackNavigation.BackHandler {},
                )
        )
    }

@PreviewScreens
@Composable
private fun Zip321Preview() =
    ZcashTheme {
        ReviewTransactionView(
            state =
                ReviewTransactionState(
                    title = stringRes(co.electriccoin.zcash.ui.R.string.send_requestPayment_title),
                    items =
                        listOf(
                            AmountState(
                                title = null,
                                amount = ZatoshiFixture.new(),
                                exchangeRate =
                                    ExchangeRateState.Data(
                                        currencyConversion =
                                            FiatCurrencyConversion(
                                                timestamp = Clock.System.now(),
                                                priceOfZec = 50.0
                                            ),
                                        isLoading = false,
                                        isStale = false,
                                        isRefreshEnabled = false,
                                        onRefresh = {}
                                    ),
                            ),
                            SenderState(
                                title = stringRes(co.electriccoin.zcash.ui.R.string.accounts_sendingFrom),
                                icon = imageRes(R.drawable.ic_item_keystone),
                                name = stringRes("Keystone wallet"),
                            ),
                            ReceiverExpandedState(
                                title = stringRes(co.electriccoin.zcash.ui.R.string.send_requestPayment_requestedBy),
                                name = stringRes("Name"),
                                address = stringRes("Address").styleAsAddress(),
                                ChipButtonState(
                                    startIcon = R.drawable.ic_chevron_down,
                                    text =
                                        stringRes(
                                            co.electriccoin.zcash.ui.design.R.string.general_show,
                                        ),
                                    onClick = {}
                                ),
                                ChipButtonState(
                                    startIcon = co.electriccoin.zcash.ui.R.drawable.ic_user_plus,
                                    text =
                                        stringRes(
                                            co.electriccoin.zcash.ui.R.string.general_save,
                                        ),
                                    onClick = {}
                                )
                            ),
                            MessageState(
                                title = stringRes(co.electriccoin.zcash.ui.R.string.send_requestPayment_for),
                                message = stringRes("Message"),
                            ),
                            FinancialInfoState(
                                title = stringRes(co.electriccoin.zcash.ui.R.string.send_feeSummary),
                                amount = ZatoshiFixture.new()
                            )
                        ),
                    primaryButton =
                        ButtonState(
                            stringRes(co.electriccoin.zcash.ui.R.string.keystone_confirm)
                        ),
                    back = BackNavigation.BackHandler {},
                )
        )
    }

@PreviewScreens
@Composable
private fun PayPreview() =
    ZcashTheme {
        ReviewTransactionView(
            state =
                ReviewTransactionState(
                    title = stringRes("Review"),
                    items =
                        listOf(
                            ExactOutputQuoteState(
                                SwapQuoteHeaderState(
                                    from =
                                        SwapTokenAmountState(
                                            bigIcon = imageRes(R.drawable.ic_chain_placeholder),
                                            smallIcon = imageRes(R.drawable.ic_token_placeholder),
                                            amount =
                                                stringResByDynamicCurrencyNumber(
                                                    amount = 0.4,
                                                    ticker = "",
                                                    tickerLocation = TickerLocation.HIDDEN
                                                ),
                                            fiatAmount = stringResByDynamicCurrencyNumber(0.2, "$"),
                                            token = stringRes("ZEC"),
                                            chain = stringRes("Chain"),
                                        ),
                                    to =
                                        SwapTokenAmountState(
                                            bigIcon = imageRes(R.drawable.ic_chain_placeholder),
                                            smallIcon = imageRes(R.drawable.ic_token_placeholder),
                                            amount =
                                                stringResByDynamicCurrencyNumber(
                                                    amount = 0.4,
                                                    ticker = "",
                                                    tickerLocation = TickerLocation.HIDDEN
                                                ),
                                            fiatAmount = stringResByDynamicCurrencyNumber(0.2, "$"),
                                            token = stringRes("ZEC"),
                                            chain = stringRes("Chain"),
                                        )
                                )
                            ),
                            ReceiverState(
                                title = stringRes("Sending to"),
                                name = stringRes("Name"),
                                address = stringRes("Address").styleAsAddress()
                            ),
                            SenderState(
                                title = stringRes("Sending from"),
                                icon = imageRes(R.drawable.ic_item_keystone),
                                name = stringRes("Keystone wallet"),
                            ),
                            SimpleListItemState(
                                title =
                                    stringRes("Amount")
                                        .withStyle(StyledStringStyle(color = StringResourceColor.TERTIARY)),
                                text =
                                    stringRes(Zatoshi(0)).withStyle(),
                                subtext =
                                    stringResByDynamicCurrencyNumber(0, FiatCurrency.USD.symbol)
                                        .withStyle(StyledStringStyle(color = StringResourceColor.TERTIARY))
                            ),
                            SimpleListItemState(
                                title =
                                    stringRes("Fee")
                                        .withStyle(StyledStringStyle(color = StringResourceColor.TERTIARY)),
                                text =
                                    stringRes(Zatoshi(0))
                                        .withStyle(),
                                subtext =
                                    stringResByDynamicCurrencyNumber(0, FiatCurrency.USD.symbol)
                                        .withStyle(StyledStringStyle(color = StringResourceColor.TERTIARY))
                            ),
                            DividerState,
                            SimpleListItemState(
                                title =
                                    stringRes("Total").withStyle(),
                                text =
                                    stringRes(Zatoshi(0)).withStyle(),
                                subtext =
                                    stringResByDynamicCurrencyNumber(0, FiatCurrency.USD.symbol).withStyle()
                            )
                        ),
                    primaryButton =
                        ButtonState(
                            stringRes("Pay")
                        ),
                    back = BackNavigation.BackHandler {},
                )
        )
    }

private const val PREVIEW_COLOR = 0xFFBE38F3

@PreviewScreens
@Composable
private fun TPQMigrationPreview() =
    ZcashTheme {
        ReviewTransactionView(state = ReviewTransactionState.previewTPQMigration)
    }
