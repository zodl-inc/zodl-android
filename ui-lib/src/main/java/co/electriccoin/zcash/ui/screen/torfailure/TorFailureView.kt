package co.electriccoin.zcash.ui.screen.torfailure

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.component.ZashiScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.rememberScreenModalBottomSheetState
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors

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
        TorOffSheetContent(
            title = innerState.title,
            body = innerState.body,
            warning = innerState.warning,
            topButton = innerState.retryButton,
            turnOffButton = innerState.turnOffButton,
            contentPadding = contentPadding,
            icon = { FailingTorIcon() },
        )
    }
}

@Composable
private fun FailingTorIcon() {
    Box {
        TorIcon()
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
