@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.screen.transactionprogress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.constraintlayout.compose.Dimension
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.GradientBgScaffold
import co.electriccoin.zcash.ui.design.component.OldZashiBottomBar
import co.electriccoin.zcash.ui.design.component.QuantumSafeMedallion
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.StyledBalance
import co.electriccoin.zcash.ui.design.component.StyledBalanceDefaults
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiButtonDefaults
import co.electriccoin.zcash.ui.design.component.ZashiMaxTooManyNotesSheet
import co.electriccoin.zcash.ui.design.component.ZashiSmallTopAppBar
import co.electriccoin.zcash.ui.design.component.ZashiTopAppBarCloseNavigation
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.balances.LocalBalancesAvailable
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.Compose
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.loadingImageRes
import co.electriccoin.zcash.ui.design.util.orDark
import co.electriccoin.zcash.ui.design.util.scaffoldPadding
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressState.Background.ERROR
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressState.Background.PENDING
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressState.Background.SUCCESS
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun TransactionProgressView(state: TransactionProgressState) {
    GradientBgScaffold(
        startColor =
            when (state.background) {
                null -> ZashiColors.Surfaces.bgPrimary
                SUCCESS -> ZashiColors.Utility.SuccessGreen.utilitySuccess100
                PENDING -> ZashiColors.Utility.Indigo.utilityIndigo100
                ERROR -> ZashiColors.Utility.ErrorRed.utilityError100
            },
        endColor = ZashiColors.Surfaces.bgPrimary,
        bottomBar = {
            if (state.hasBottomBar) {
                BottomBar(state)
            }
        },
        topBar = { TopBar(state) },
        content = {
            Content(
                state = state,
                modifier = Modifier.scaffoldPadding(it)
            )
        }
    )
    ZashiMaxTooManyNotesSheet(
        state = state.sheet,
        focusRequests = emptyFlow(),
        focusRequester = remember { FocusRequester() }
    )
}

/** A medallion screen without buttons (Moving) shows no bottom bar; every other screen keeps it. */
private val TransactionProgressState.hasBottomBar: Boolean
    get() = medallion == null || primaryButton != null || secondaryButton != null

@Composable
private fun TopBar(state: TransactionProgressState) {
    if (state.showAppBar) {
        ZashiSmallTopAppBar(
            colors =
                ZcashTheme.colors.topAppBarColors.copyColors(
                    containerColor = Color.Transparent
                ),
            navigationAction = {
                ZashiTopAppBarCloseNavigation(onBack = state.back.onBack)
            }
        )
    }
}

/**
 * The default secondary fill equals the screen background in dark, so on the receipt screen (Quantum Safe) the
 * secondary button would read as plain text; it is filled like the receipt card instead.
 */
@Composable
private fun BottomBar(state: TransactionProgressState) {
    OldZashiBottomBar {
        if (state.secondaryButton != null) {
            ZashiButton(
                state = state.secondaryButton,
                defaultSecondaryColors =
                    if (state.receipt != null) {
                        ZashiButtonDefaults.secondaryColors(containerColor = ZashiColors.Surfaces.bgSecondary)
                    } else {
                        ZashiButtonDefaults.secondaryColors()
                    },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ZashiDimensions.Spacing.spacing2xl)
                        .testTag(TransactionProgressTag.TX_PROGRESS_SECONDARY_BUTTON)
            )
        }
        if (state.secondaryButton != null && state.primaryButton != null) {
            Spacer(8.dp)
        }
        if (state.primaryButton != null) {
            ZashiButton(
                state = state.primaryButton,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ZashiDimensions.Spacing.spacing2xl)
                        .testTag(TransactionProgressTag.TX_PROGRESS_PRIMARY_BUTTON),
            )
        }
    }
}

@Suppress("MagicNumber")
@Composable
private fun Content(state: TransactionProgressState, modifier: Modifier = Modifier) {
    if (state.isContentCentered) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                ContentBody(state)
            }
        }
        return
    }
    ConstraintLayout(modifier = modifier.fillMaxSize()) {
        val (content, spaceTop) = createRefs()

        Spacer(
            modifier =
                Modifier.constrainAs(spaceTop) {
                    width = Dimension.fillToConstraints
                    top.linkTo(parent.top)
                    start.linkTo(parent.start)
                    end.linkTo(parent.end)
                    bottom.linkTo(content.top)

                    height =
                        when {
                            state.receipt != null -> Dimension.percent(RECEIPT_TOP_SPACE_FRACTION)
                            state.transactionIds == null -> Dimension.percent(.45f)
                            else -> Dimension.value(12.dp)
                        }
                }
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier
                    .constrainAs(content) {
                        top.linkTo(spaceTop.bottom)
                        start.linkTo(parent.start)
                        end.linkTo(parent.end)
                        width = Dimension.fillToConstraints
                        height = Dimension.wrapContent
                    }
        ) {
            ContentBody(state)
        }
    }
}

@Suppress("MagicNumber")
@Composable
private fun ColumnScope.ContentBody(state: TransactionProgressState) {
    if (state.medallion != null) {
        QuantumSafeMedallion(state.medallion)
    } else {
        TransactionProgressImage(state.image)
    }
    if (state.receipt != null) {
        Receipt(state.receipt)
    } else if (state.medallion != null) {
        Spacer(modifier = Modifier.height(ZashiDimensions.Spacing.spacingXl))
        TransactionProgressTitle(state.title, style = ZashiTypography.header6)
        Spacer(modifier = Modifier.height(ZashiDimensions.Spacing.spacingMd))
        TransactionProgressSubtitle(state.subtitle, color = ZashiColors.Text.textTertiary)
    } else {
        Spacer(modifier = Modifier.height(ZashiDimensions.Spacing.spacing2xl))
        TransactionProgressTitle(state.title)
        Spacer(modifier = Modifier.height(ZashiDimensions.Spacing.spacingLg))
        TransactionProgressSubtitle(state.subtitle)
    }

    if (state.transactionIds != null) {
        Spacer(32.dp)
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = stringResource(id = R.string.send_confirmation_multiple_trx_failure_ids_title),
            fontWeight = FontWeight.Medium,
            style = ZashiTypography.textSm,
            color = ZashiColors.Inputs.Default.label
        )
        Spacer(6.dp)
        state.transactionIds.forEachIndexed { index, item ->
            if (index != 0) {
                Spacer(modifier = Modifier.height(ZashiDimensions.Spacing.spacingMd))
            }

            Text(
                text = item.getValue(),
                maxLines = 1,
                style = ZashiTypography.textMd,
                color = ZashiColors.Inputs.Default.text,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(
                            shape = RoundedCornerShape(ZashiDimensions.Radius.radiusLg),
                            color = ZashiColors.Inputs.Default.bg
                        ).padding(
                            horizontal = ZashiDimensions.Spacing.spacingLg,
                            vertical = ZashiDimensions.Spacing.spacingMd
                        ),
                overflow = TextOverflow.MiddleEllipsis
            )
        }
    }

    if (state.medallion == null || state.middleButton != null) {
        Spacer(modifier = Modifier.height(ZashiDimensions.Spacing.spacingXl))
    }
    if (state.middleButton != null) {
        ZashiButton(
            state = state.middleButton,
            modifier =
                Modifier
                    .padding(top = ZashiDimensions.Spacing.spacingXs)
                    .wrapContentWidth(),
            defaultPrimaryColors = ZashiButtonDefaults.tertiaryColors()
        )
    }
}

/** The receipt of a finished transaction: a label, the amount in big type and a card of detail rows. */
@Composable
private fun ColumnScope.Receipt(receipt: TransactionReceiptState) {
    Spacer(24.dp)
    Text(
        text = receipt.label.getValue(),
        style = ZashiTypography.textSm,
        fontWeight = FontWeight.Medium,
        color = ZashiColors.Text.textTertiary,
    )
    Spacer(8.dp)
    StyledBalance(
        balance = receipt.amount,
        isHideBalances = LocalBalancesAvailable.current.not(),
        showDust = true,
        textColor = ZashiColors.Text.textPrimary,
        textStyle =
            StyledBalanceDefaults.textStyles(
                mostSignificantPart = ZashiTypography.header3,
                leastSignificantPart = ZashiTypography.header6,
                fontWeight = FontWeight.SemiBold,
                leastSignificantColor = ZashiColors.Text.textTertiary,
            )
    )
    Spacer(24.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(color = ZashiColors.Surfaces.bgSecondary, shape = RoundedCornerShape(20.dp))
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        receipt.rows.forEach { (label, value) ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = label.getValue(), style = ZashiTypography.textSm, color = ZashiColors.Text.textTertiary)
                Text(
                    text = value.getValue(),
                    style = ZashiTypography.textSm,
                    fontWeight = FontWeight.Medium,
                    color = ZashiColors.Text.textPrimary
                )
            }
        }
    }
}

/** The [title] of a progress screen, in [style]. */
@Composable
internal fun TransactionProgressTitle(
    title: StringResource,
    style: TextStyle = ZashiTypography.header5
) {
    Text(
        fontWeight = FontWeight.SemiBold,
        style = style,
        text = title.getValue(),
        color = ZashiColors.Text.textPrimary
    )
}

/** The centered [subtitle] of a progress screen, in [color]. */
@Composable
internal fun TransactionProgressSubtitle(
    subtitle: StyledStringResource,
    color: Color = ZashiColors.Text.textPrimary
) {
    Text(
        fontWeight = FontWeight.Normal,
        style = ZashiTypography.textSm,
        text = subtitle.getValue(),
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        color = color
    )
}

/** The image of a progress screen, or the progress animation for [ImageResource.Loading]. */
@Composable
internal fun TransactionProgressImage(imageResource: ImageResource) {
    when (imageResource) {
        is ImageResource.ByDrawable, is ImageResource.Layered -> {
            imageResource.Compose()
        }

        ImageResource.Loading -> {
            val lottieRes = R.raw.send_confirmation_sending_v1 orDark R.raw.send_confirmation_sending_dark_v1
            val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(lottieRes))
            val progress by animateLottieCompositionAsState(composition, iterations = LottieConstants.IterateForever)

            LottieAnimation(
                modifier =
                    Modifier
                        .size(150.dp)
                        .graphicsLayer {
                            scaleX = LOTTIE_ANIM_SCALE
                            scaleY = LOTTIE_ANIM_SCALE
                        }.offset(y = -ZashiDimensions.Spacing.spacing2xl),
                composition = composition,
                progress = { progress },
                maintainOriginalImageBounds = true
            )
        }

        is ImageResource.DisplayString -> {
            // do nothing
        }
    }
}

private const val LOTTIE_ANIM_SCALE = 1.54f

/** The receipt is tall, so it starts higher than the centered title-and-subtitle layouts. */
private const val RECEIPT_TOP_SPACE_FRACTION = .12f

@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        TransactionProgressView(
            state =
                TransactionProgressState(
                    title = stringRes("title"),
                    subtitle = stringRes("subtitle").withStyle(),
                    middleButton =
                        ButtonState(
                            text = stringRes("middle btn"),
                            onClick = { }
                        ),
                    secondaryButton =
                        ButtonState(
                            text = stringRes("secondary btn"),
                            onClick = {},
                            style = ButtonStyle.SECONDARY
                        ),
                    primaryButton =
                        ButtonState(
                            text = stringRes("primary btn"),
                            onClick = {},
                            style = ButtonStyle.PRIMARY
                        ),
                    back = BackNavigation.BackHandler {},
                    background = SUCCESS,
                    image = imageRes(listOf(R.drawable.ic_fist_punch, R.drawable.ic_face_star).random()),
                    transactionIds =
                        listOf(
                            stringRes("adasdasdasdasdadwq123132adasdasdasdasdadwq123132"),
                            stringRes("adasdasdasdasdadwq123132adasdasdasdasdadwq123132"),
                        ),
                    showAppBar = true
                )
        )
    }

@PreviewScreens
@Composable
private fun SendingPreview() =
    ZcashTheme {
        TransactionProgressView(
            state =
                TransactionProgressState(
                    title = stringRes("title"),
                    subtitle = stringRes("subtitle").withStyle(),
                    middleButton = null,
                    secondaryButton = null,
                    primaryButton = null,
                    back = BackNavigation.BackHandler {},
                    background = null,
                    image = loadingImageRes(),
                )
        )
    }

@PreviewScreens
@Composable
private fun TPQMigrationSuccessPreview() =
    ZcashTheme {
        TransactionProgressView(state = TransactionProgressState.previewTPQMigrationSuccess)
    }
