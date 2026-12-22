package co.electriccoin.zcash.ui.screen.voting.proposaldetail.bottomsheet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.component.VerticalSpacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiInScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.getValue
import co.electriccoin.zcash.ui.design.R as DesignR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PollEndedBottomSheet(state: PollEndedSheetState?) {
    ZashiInScreenModalBottomSheet(
        state = state,
        shape = BottomSheetDefaults.ExpandedShape,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) { shown ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ZashiDimensions.Spacing.spacingMd)
                    .padding(bottom = 8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color =
                    ZashiColors.Utility.ErrorRed.utilityError500
                        .copy(alpha = 0.1f),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_info),
                    contentDescription = null,
                    tint = ZashiColors.Utility.ErrorRed.utilityError500,
                    modifier = Modifier.padding(12.dp)
                )
            }

            VerticalSpacer(16.dp)

            Text(
                text = shown.title.getValue(),
                style = ZashiTypography.header6,
                color = ZashiColors.Text.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )

            VerticalSpacer(8.dp)

            Text(
                text = shown.message.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            VerticalSpacer(28.dp)

            ZashiButton(
                modifier = Modifier.fillMaxWidth(),
                state = shown.viewResultsButton
            )

            VerticalSpacer(8.dp)

            ZashiButton(
                modifier = Modifier.fillMaxWidth(),
                state = shown.closeButton
            )
        }
    }
}

@PreviewScreens
@Composable
private fun PollEndedPreview() = ZcashTheme { PollEndedBottomSheet(PollEndedSheetState.preview) }
