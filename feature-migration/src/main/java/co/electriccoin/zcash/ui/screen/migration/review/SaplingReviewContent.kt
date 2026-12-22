package co.electriccoin.zcash.ui.screen.migration.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ZashiButton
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
    Column(
        modifier =
            Modifier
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
            SaplingBody(stringRes(DesignR.string.saplingReview_body).getValue())
            Spacer(Modifier.height(24.dp))
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(ZashiColors.Surfaces.bgSecondary, RoundedCornerShape(16.dp)),
            ) {
                ImmediateDetailsRow(
                    label = stringRes(DesignR.string.saplingReview_amountLabel).getValue(),
                    value = state.totalAmount.getValue(),
                )
                SaplingDivider()
                ImmediateDetailsRow(
                    label = stringRes(DesignR.string.migrationReview_feeLabel).getValue(),
                    value = state.fee?.getValue().orEmpty(),
                )
                sapling.remaining?.let { remaining ->
                    SaplingDivider()
                    ImmediateDetailsRow(
                        label = stringRes(DesignR.string.saplingReview_remainingLabel).getValue(),
                        value = remaining.getValue(),
                    )
                }
            }
            if (sapling.remaining != null) {
                Spacer(Modifier.height(12.dp))
                SaplingBody(stringRes(DesignR.string.saplingReview_remainingNote).getValue())
            }
            Spacer(Modifier.height(12.dp))
            SaplingBody(stringRes(DesignR.string.saplingReview_onChainWarning).getValue())
        }
        Spacer(Modifier.height(28.dp))
        ZashiButton(
            state =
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
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SaplingTooManyNotesContent(
    sapling: MigrationSaplingReviewState.TooManyNotes,
    paddingValues: PaddingValues,
) {
    Column(
        modifier =
            Modifier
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
            SaplingTitle(stringRes(DesignR.string.saplingReview_tooManyNotesTitle).getValue())
            Spacer(Modifier.height(4.dp))
            SaplingBody(stringRes(DesignR.string.saplingReview_tooManyNotesBody).getValue())
        }
        Spacer(Modifier.height(28.dp))
        ZashiButton(
            state =
                ButtonState(
                    text = stringRes(DesignR.string.saplingReview_goBack),
                    onClick = sapling.onGoBack,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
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
