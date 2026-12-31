package co.electriccoin.zcash.ui.screen.voting.proposaldetail.bottomsheet

import androidx.compose.runtime.Immutable
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

@Immutable
data class PollEndedSheetState(
    val title: StringResource,
    val message: StringResource,
    val viewResultsButton: ButtonState,
    val closeButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = create(onViewResults = {}, back = BackNavigation.PredictiveBack {})

        /** Close does what [back] does. */
        fun create(
            onViewResults: () -> Unit,
            back: BackNavigation,
        ) = PollEndedSheetState(
            title = stringRes(R.string.coinVote_pollClosedSheet_title),
            message = stringRes(R.string.coinVote_pollClosedSheet_message),
            viewResultsButton =
                ButtonState(
                    text = stringRes(R.string.coinVote_common_viewResults),
                    style = ButtonStyle.PRIMARY,
                    onClick = onViewResults
                ),
            closeButton =
                ButtonState(
                    text = stringRes(R.string.coinVote_common_close),
                    style = ButtonStyle.TERTIARY,
                    onClick = back.onBack
                ),
            back = back,
        )
    }
}
