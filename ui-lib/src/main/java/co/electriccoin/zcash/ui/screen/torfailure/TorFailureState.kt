package co.electriccoin.zcash.ui.screen.torfailure

import androidx.compose.ui.text.font.FontWeight
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.styledStringResource
import co.electriccoin.zcash.ui.design.util.withStyle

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
            warning =
                styledStringResource(
                    R.string.torFailureSheet_warning,
                    StringResourceColor.TERTIARY,
                    stringRes(R.string.torFailureSheet_warningImportant) withStyle
                        StyledStringStyle(
                            color = StringResourceColor.UTILITY_WARNING,
                            fontWeight = FontWeight.SemiBold
                        ),
                    stringRes(R.string.torFailureSheet_warningExposesIp) withStyle
                        StyledStringStyle(
                            color = StringResourceColor.PRIMARY,
                            fontWeight = FontWeight.SemiBold
                        ),
                ),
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
