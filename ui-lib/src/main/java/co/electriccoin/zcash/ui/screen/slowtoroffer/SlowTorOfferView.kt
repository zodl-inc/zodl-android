package co.electriccoin.zcash.ui.screen.slowtoroffer

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import co.electriccoin.zcash.ui.design.component.ZashiScreenModalBottomSheet
import co.electriccoin.zcash.ui.design.component.rememberScreenModalBottomSheetState
import co.electriccoin.zcash.ui.design.newcomponent.PreviewScreens
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.screen.torfailure.TorIcon
import co.electriccoin.zcash.ui.screen.torfailure.TorOffSheetContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlowTorOfferView(
    state: SlowTorOfferState?,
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
            topButton = innerState.keepButton,
            turnOffButton = innerState.turnOffButton,
            contentPadding = contentPadding,
            icon = { TorIcon() },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@PreviewScreens
@Composable
private fun Preview() =
    ZcashTheme {
        SlowTorOfferView(state = SlowTorOfferState.preview)
    }

@OptIn(ExperimentalMaterial3Api::class)
@PreviewScreens
@Composable
private fun PreviewPrivateConnection() =
    ZcashTheme {
        SlowTorOfferView(state = SlowTorOfferState.previewPrivateConnection)
    }
