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
    val turnOffForGoodButton: ButtonState?,
    val turnOffButton: ButtonState,
    val keepButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = preview(isTurnOffForGoodOffered = false)

        val previewForGood = preview(isTurnOffForGoodOffered = true)

        private fun preview(isTurnOffForGoodOffered: Boolean) =
            create(
                isTurnOffForGoodOffered = isTurnOffForGoodOffered,
                onTurnOffForGoodClick = {},
                onTurnOffClick = {},
                onKeepClick = {},
                back = BackNavigation.PredictiveBack {},
            )

        fun create(
            isTurnOffForGoodOffered: Boolean,
            onTurnOffForGoodClick: () -> Unit,
            onTurnOffClick: () -> Unit,
            onKeepClick: () -> Unit,
            back: BackNavigation,
        ) = SlowTorOfferState(
            title = stringRes(R.string.slowTorOfferSheet_title),
            body = stringRes(R.string.slowTorOfferSheet_body),
            warning = torOffWarning(),
            turnOffForGoodButton =
                ButtonState(
                    text = stringRes(R.string.slowTorOfferSheet_turnOffForGood),
                    style = ButtonStyle.DESTRUCTIVE1,
                    onClick = onTurnOffForGoodClick,
                ).takeIf { isTurnOffForGoodOffered },
            turnOffButton =
                ButtonState(
                    text = stringRes(R.string.torFailureSheet_turnOff),
                    style = ButtonStyle.DESTRUCTIVE1,
                    onClick = onTurnOffClick,
                ),
            keepButton =
                ButtonState(
                    text = stringRes(R.string.slowTorOfferSheet_keep),
                    style = ButtonStyle.PRIMARY,
                    onClick = onKeepClick,
                ),
            back = back,
        )
    }
}
