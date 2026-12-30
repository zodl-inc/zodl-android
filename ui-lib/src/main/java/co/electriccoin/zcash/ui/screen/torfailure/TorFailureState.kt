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
    val turnOffButton: ButtonState,
    val retryButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = create(onTurnOffClick = {}, onRetryClick = {}, back = BackNavigation.PredictiveBack {})

        fun create(
            onTurnOffClick: () -> Unit,
            onRetryClick: () -> Unit,
            back: BackNavigation,
        ) = TorFailureState(
            title = stringRes(R.string.torFailureSheet_title),
            body = stringRes(R.string.torFailureSheet_body),
            warning = torOffWarning(),
            turnOffButton =
                ButtonState(
                    text = stringRes(R.string.torFailureSheet_turnOff),
                    style = ButtonStyle.DESTRUCTIVE1,
                    onClick = onTurnOffClick,
                ),
            retryButton =
                ButtonState(
                    text = stringRes(R.string.torFailureSheet_retry),
                    style = ButtonStyle.PRIMARY,
                    onClick = onRetryClick,
                ),
            back = back,
        )
    }
}
