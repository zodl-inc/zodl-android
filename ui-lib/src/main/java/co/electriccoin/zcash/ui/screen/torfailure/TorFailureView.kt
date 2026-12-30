package co.electriccoin.zcash.ui.screen.torfailure

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.Spacer
import co.electriccoin.zcash.ui.design.component.ZashiButton
import co.electriccoin.zcash.ui.design.component.ZashiScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.rememberScreenModalBottomSheetState
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.theme.dimensions.ZashiDimensions
import co.electriccoin.zcash.ui.design.theme.typography.ZashiTypography
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.getValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorFailureView(
    state: TorFailureState?,
    sheetState: SheetState = rememberScreenModalBottomSheetState(),
) {
    ZashiScreenModalBottomSheet(
        state = state,
        sheetState = sheetState,
    ) { innerState, contentPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, bottom = contentPadding.calculateBottomPadding()),
        ) {
            FailingTorIcon()
            Spacer(12.dp)
            Text(
                text = innerState.title.getValue(),
                style = ZashiTypography.textXl,
                fontWeight = FontWeight.SemiBold,
                color = ZashiColors.Text.textPrimary,
            )
            Spacer(4.dp)
            Text(
                text = innerState.body.getValue(),
                style = ZashiTypography.textSm,
                color = ZashiColors.Text.textTertiary,
            )
            Spacer(20.dp)
            WarningCard(innerState.warning)
            Spacer(24.dp)
            ZashiButton(
                state = innerState.retryButton,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(12.dp)
            ZashiButton(
                state = innerState.turnOffButton,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun WarningCard(warning: StyledStringResource) {
    val shape = RoundedCornerShape(ZashiDimensions.Radius.radius2xl)
    Text(
        text = warning.getValue(),
        style = ZashiTypography.textSm,
        modifier =
            Modifier
                .fillMaxWidth()
                .background(ZashiColors.Surfaces.bgPrimary, shape)
                .border(BorderStroke(1.dp, ZashiColors.Surfaces.strokeSecondary), shape)
                .padding(16.dp),
    )
}

@Composable
private fun FailingTorIcon() {
    Box {
        Image(
            painter = painterResource(R.drawable.ic_tor_settings),
            contentDescription = null,
            modifier = Modifier.size(44.dp),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(16.dp)
                    .background(ZashiColors.Surfaces.bgPrimary, CircleShape)
                    .padding(2.dp)
                    .background(ZashiColors.Inputs.ErrorDefault.icon, CircleShape),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        TorFailureView(state = TorFailureState.preview)
    }

@OptIn(ExperimentalMaterial3Api::class)
@PreviewScreens
@Composable
private fun PreviewPrivateConnection() =
    ZcashTheme {
        TorFailureView(state = TorFailureState.previewPrivateConnection)
    }
