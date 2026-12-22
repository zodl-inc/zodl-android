package co.electriccoin.zcash.ui.screen.migration.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiButtonDefaults
import co.electriccoin.zcash.ui.design.component.ZashiInScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.ZashiModalBottomSheetDragHandle
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.common.WalletHeaderIcons
import co.electriccoin.zcash.ui.screen.common.WalletHeaderIconsState
import co.electriccoin.zcash.ui.design.R as DesignR

@Composable
internal fun SaplingReviewContent(
    state: MigrationReviewState,
    sapling: MigrationSaplingReviewState,
    paddingValues: PaddingValues,
) {
    when (sapling) {
        is MigrationSaplingReviewState.Ready -> SaplingReadyContent(state, sapling, paddingValues)
        is MigrationSaplingReviewState.TooManyNotes -> SaplingTooManyNotesContent(sapling, paddingValues)
    }
}

@Composable
private fun SaplingReadyContent(
    state: MigrationReviewState,
    sapling: MigrationSaplingReviewState.Ready,
    paddingValues: PaddingValues,
) {
    SaplingReviewLayout(
        amount = state.totalAmount.getValue(),
        fee = state.fee?.getValue().orEmpty(),
        remaining = sapling.remaining?.getValue(),
        button =
            ButtonState(
                text =
                    stringRes(
                        if (state.isConfirming) {
                            DesignR.string.migrationReview_signing
                        } else {
                            DesignR.string.migrationReview_confirm
                        }
                    ),
                isEnabled = !state.isConfirming,
                isLoading = state.isConfirming,
                onClick = state.onConfirm,
            ),
        paddingValues = paddingValues,
    )
}

@Composable
private fun SaplingReviewLayout(
    amount: String,
    fee: String,
    remaining: String?,
    button: ButtonState,
    paddingValues: PaddingValues,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(bottom = paddingValues.calculateBottomPadding() + ZashiDimensions.Spacing.spacing3xl),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = paddingValues.calculateTopPadding() + ZashiDimensions.Spacing.spacingLg),
        ) {
            WalletHeaderIcons(
                state =
                    WalletHeaderIconsState(
                        isKeystone = false,
                        badgeIcon = R.drawable.ic_migration_coins_swap,
                    )
            )
            Spacer(Modifier.height(16.dp))
            SaplingTitle(stringRes(DesignR.string.saplingReview_title).getValue())
            Spacer(Modifier.height(4.dp))
            val body =
                if (remaining == null) {
                    DesignR.string.saplingReview_fullBalanceBody
                } else {
                    DesignR.string.saplingReview_body
                }
            SaplingBody(stringRes(body).getValue())
            Spacer(Modifier.height(24.dp))
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(ZashiColors.Surfaces.bgSecondary, RoundedCornerShape(16.dp)),
            ) {
                ImmediateDetailsRow(
                    label = stringRes(DesignR.string.saplingReview_amountLabel).getValue(),
                    value = amount,
                )
                SaplingDivider()
                ImmediateDetailsRow(
                    label = stringRes(DesignR.string.migrationReview_feeLabel).getValue(),
                    value = fee,
                )
                if (remaining != null) {
                    SaplingDivider()
                    ImmediateDetailsRow(
                        label = stringRes(DesignR.string.saplingReview_remainingLabel).getValue(),
                        value = remaining,
                    )
                }
            }
            if (remaining != null) {
                Spacer(Modifier.height(12.dp))
                SaplingBody(stringRes(DesignR.string.saplingReview_remainingNote).getValue())
            }
            Spacer(Modifier.height(12.dp))
            SaplingBody(stringRes(DesignR.string.saplingReview_onChainWarning).getValue())
        }
        Spacer(Modifier.height(28.dp))
        ZashiButton(
            state = button,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * The proposal failed, so the review behind the sheet has no amounts and nothing to confirm. It is only a backdrop,
 * hidden from accessibility. The sheet's Go Back, system back, drag and outside tap all leave the flow, once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaplingTooManyNotesContent(
    sapling: MigrationSaplingReviewState.TooManyNotes,
    paddingValues: PaddingValues,
) {
    SaplingReviewLayout(
        amount = UNAVAILABLE_VALUE,
        fee = UNAVAILABLE_VALUE,
        remaining = null,
        button =
            ButtonState(
                text = stringRes(DesignR.string.migrationReview_confirm),
                isEnabled = false,
            ),
        paddingValues = paddingValues,
        modifier = Modifier.clearAndSetSemantics {},
    )

    val onGoBack by rememberUpdatedState(sapling.onGoBack)
    val sheet =
        remember {
            var isDismissed = false
            SaplingTooManyNotesSheetState(
                BackNavigation.BackHandler {
                    if (!isDismissed) {
                        isDismissed = true
                        onGoBack()
                    }
                }
            )
        }
    ZashiInScreenModalBottomSheet(
        state = sheet,
        dragHandle = { ZashiModalBottomSheetDragHandle(width = 36.dp, height = 5.dp) },
        isProminent = true,
    ) {
        SaplingTooManyNotesSheet(it)
    }
}

private data class SaplingTooManyNotesSheetState(
    override val back: BackNavigation,
) : ModalBottomSheetState

@Composable
private fun ColumnScope.SaplingTooManyNotesSheet(state: SaplingTooManyNotesSheetState) {
    Column(
        modifier =
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ZashiDimensions.Spacing.spacing3xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_alert_circle_outline),
            contentDescription = null,
            tint = ZashiColors.Text.textPrimary,
            modifier =
                Modifier
                    .padding(12.dp)
                    .size(20.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringRes(DesignR.string.saplingReview_tooManyNotesTitle).getValue(),
            style = ZashiTypography.textXl,
            fontWeight = FontWeight.SemiBold,
            color = ZashiColors.Text.textPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringRes(DesignR.string.saplingReview_tooManyNotesBody).getValue(),
            style = ZashiTypography.textSm,
            color = ZashiColors.Text.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(24.dp))
    ZashiButton(
        state =
            ButtonState(
                text = stringRes(DesignR.string.saplingReview_goBack),
                onClick = state.back.onBack,
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ZashiDimensions.Spacing.spacing3xl),
        defaultPrimaryColors =
            ZashiButtonDefaults.secondaryColors(
                borderColor = ZashiColors.Btns.Secondary.btnSecondaryBorder
            ),
    )
}

@Composable
private fun SaplingTitle(text: String) {
    Text(
        text = text,
        style = ZashiTypography.header6,
        fontWeight = FontWeight.SemiBold,
        color = ZashiColors.Text.textPrimary,
    )
}

@Composable
private fun SaplingBody(text: String) {
    Text(
        text = text,
        style = ZashiTypography.textSm,
        color = ZashiColors.Text.textTertiary,
    )
}

@Composable
private fun SaplingDivider() {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ZashiColors.Surfaces.bgPrimary),
    )
}

private const val UNAVAILABLE_VALUE = "—"

@PreviewScreens
@Composable
private fun PreviewSaplingReady() =
    ZcashTheme {
        MigrationReviewView(
            state =
                MigrationReviewState(
                    mode = MigrationMode.IMMEDIATE,
                    totalAmount = stringRes("3.2 ZEC"),
                    estimatedDuration = stringRes(""),
                    transfers = emptyList(),
                    fee = stringRes("0.0003 ZEC"),
                    onConfirm = {},
                    back = BackNavigation.PredictiveBack {},
                    sapling = MigrationSaplingReviewState.Ready(remaining = stringRes("0.1 ZEC")),
                )
        )
    }

@PreviewScreens
@Composable
private fun PreviewSaplingTooManyNotes() =
    ZcashTheme {
        MigrationReviewView(
            state =
                MigrationReviewState(
                    mode = MigrationMode.IMMEDIATE,
                    totalAmount = stringRes(""),
                    estimatedDuration = stringRes(""),
                    transfers = emptyList(),
                    onConfirm = {},
                    back = BackNavigation.BackHandler {},
                    sapling = MigrationSaplingReviewState.TooManyNotes(onGoBack = {}),
                )
        )
    }
