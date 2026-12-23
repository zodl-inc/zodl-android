package co.electriccoin.zcash.ui.screen.migration.review

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import co.electriccoin.zcash.ui.design.R as DesignR

/** Shown instead of a review while an earlier immediate migration is not mined yet. It has no confirm action. */
@Composable
internal fun StillConfirmingReviewContent(
    state: MigrationStillConfirmingState,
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
            Text(
                text = stringRes(DesignR.string.migrationStillConfirming_title).getValue(),
                style = ZashiTypography.header6,
                fontWeight = FontWeight.SemiBold,
                color = ZashiColors.Text.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringRes(DesignR.string.migrationStillConfirming_body).getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textTertiary,
            )
        }
        Spacer(Modifier.height(28.dp))
        ZashiButton(
            state =
                ButtonState(
                    text = stringRes(DesignR.string.migrationStillConfirming_goBack),
                    onClick = state.onGoBack,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@PreviewScreens
@Composable
private fun PreviewStillConfirming() =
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
                    stillConfirming = MigrationStillConfirmingState(onGoBack = {}),
                )
        )
    }
