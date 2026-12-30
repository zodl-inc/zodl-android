package co.electriccoin.zcash.ui.screen.slowtoroffer

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.torfailure.torOffWarning

data class SlowTorOfferState(
    val title: StringResource,
    val body: StringResource,
    val warning: StyledStringResource,
    val keepButton: ButtonState,
    val turnOffButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = preview(isPrivateConnection = false)

        val previewPrivateConnection = preview(isPrivateConnection = true)

        private fun preview(isPrivateConnection: Boolean) =
            create(
                isPrivateConnection = isPrivateConnection,
                onKeepClick = {},
                onTurnOffClick = {},
                back = BackNavigation.PredictiveBack {},
            )

        fun create(
            isPrivateConnection: Boolean,
            onKeepClick: () -> Unit,
            onTurnOffClick: () -> Unit,
            back: BackNavigation,
        ) = SlowTorOfferState(
            title = stringRes(R.string.slowTorOfferSheet_title),
            body = stringRes(R.string.slowTorOfferSheet_body),
            warning = torOffWarning(isPrivateConnection),
            keepButton =
                ButtonState(
                    text = stringRes(R.string.slowTorOfferSheet_keep),
                    style = ButtonStyle.SECONDARY,
                    onClick = onKeepClick,
                ),
            turnOffButton =
                ButtonState(
                    text = stringRes(R.string.torFailureSheet_turnOff),
                    style = ButtonStyle.PRIMARY,
                    onClick = onTurnOffClick,
                ),
            back = back,
        )
    }
}
