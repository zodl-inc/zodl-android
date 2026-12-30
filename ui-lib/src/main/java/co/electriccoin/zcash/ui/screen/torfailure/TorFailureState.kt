package co.electriccoin.zcash.ui.screen.torfailure

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.stringRes

data class TorFailureState(
    val title: StringResource,
    val body: StringResource,
    val warning: StyledStringResource,
    val retryButton: ButtonState,
    val turnOffButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = preview(isPrivateConnection = false)

        val previewPrivateConnection = preview(isPrivateConnection = true)

        private fun preview(isPrivateConnection: Boolean) =
            create(
                isPrivateConnection = isPrivateConnection,
                onRetryClick = {},
                onTurnOffClick = {},
                back = BackNavigation.PredictiveBack {},
            )

        fun create(
            isPrivateConnection: Boolean,
            onRetryClick: () -> Unit,
            onTurnOffClick: () -> Unit,
            back: BackNavigation,
        ) = TorFailureState(
            title = stringRes(R.string.torFailureSheet_title),
            body = stringRes(R.string.torFailureSheet_body),
            warning = torOffWarning(isPrivateConnection),
            retryButton =
                ButtonState(
                    text = stringRes(R.string.torFailureSheet_retry),
                    style = ButtonStyle.SECONDARY,
                    onClick = onRetryClick,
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
