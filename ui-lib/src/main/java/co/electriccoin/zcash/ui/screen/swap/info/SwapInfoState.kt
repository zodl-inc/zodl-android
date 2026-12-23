package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

/**
 * @param providerIcons the logo of every swap provider, drawn overlapping in this order after [title].
 * @param message the help text, which names only the providers offered.
 */
data class SwapInfoState(
    val title: StringResource,
    val providerIcons: List<ImageResource.ByDrawable>,
    val message: StringResource,
    val primaryButton: ButtonState,
    val secondaryButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview: SwapInfoState =
            create(
                providerIcons =
                    listOf(
                        ImageResource.ByDrawable(R.drawable.ic_provider_flashnet),
                        ImageResource.ByDrawable(R.drawable.ic_provider_maya),
                        ImageResource.ByDrawable(R.drawable.ic_provider_near),
                    ),
                message = stringRes(R.string.swap_info_message),
                onLearnMoreClick = {},
                back = BackNavigation.PredictiveBack {},
            )

        fun create(
            providerIcons: List<ImageResource.ByDrawable>,
            message: StringResource,
            onLearnMoreClick: () -> Unit,
            back: BackNavigation,
        ) = SwapInfoState(
            title = stringRes(R.string.swapAndPay_help_swapWith),
            providerIcons = providerIcons,
            message = message,
            primaryButton =
                ButtonState(
                    text = stringRes(co.electriccoin.zcash.ui.design.R.string.general_dismiss),
                    onClick = back.onBack,
                ),
            secondaryButton =
                ButtonState(
                    text = stringRes(R.string.swap_info_learn_more),
                    onClick = onLearnMoreClick,
                ),
            back = back,
        )
    }
}
