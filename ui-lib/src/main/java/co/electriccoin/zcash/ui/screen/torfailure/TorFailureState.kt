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

/** What turning Tor off means for the wallet's IP address. */
internal fun torOffWarning(isPrivateConnection: Boolean): StyledStringResource =
    styledStringResource(
        if (isPrivateConnection) R.string.torFailureSheet_warningPrivate else R.string.torFailureSheet_warning,
        StringResourceColor.TERTIARY,
        stringRes(R.string.torFailureSheet_warningImportant) withStyle
            StyledStringStyle(
                color = StringResourceColor.UTILITY_WARNING,
                fontWeight = FontWeight.SemiBold
            ),
        stringRes(
            if (isPrivateConnection) {
                R.string.torFailureSheet_warningHidesIp
            } else {
                R.string.torFailureSheet_warningExposesIp
            }
        ) withStyle
            StyledStringStyle(
                color = StringResourceColor.PRIMARY,
                fontWeight = FontWeight.SemiBold
            ),
    )
