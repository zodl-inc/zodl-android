package co.electriccoin.zcash.ui.screen.home.disconnected

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

data class WalletDisconnectedInfoState(
    val title: StringResource,
    val message: StringResource,
    /** Shown only for a server that doesn't answer while Tor is on. */
    val torMessage: StringResource?,
    val primaryButton: ButtonState,
    val secondaryButton: ButtonState?,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview =
            WalletDisconnectedInfoState(
                title = stringRes(R.string.smartBanner_content_serverUnreachable_title),
                message = stringRes(R.string.smartBanner_help_serverUnreachable_info),
                torMessage = stringRes(R.string.smartBanner_help_serverUnreachable_tor),
                primaryButton = ButtonState(stringRes(R.string.smartBanner_help_serverUnreachable_turnOffTor)),
                secondaryButton = ButtonState(stringRes(R.string.sync_error_switch_server)),
                back = BackNavigation.PredictiveBack {},
            )

        val previewOffline =
            WalletDisconnectedInfoState(
                title = stringRes(R.string.smartBanner_content_disconnected_title),
                message = stringRes(R.string.smartBanner_help_diconnected_info),
                torMessage = null,
                primaryButton = ButtonState(stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok)),
                secondaryButton = null,
                back = BackNavigation.PredictiveBack {},
            )
    }
}
