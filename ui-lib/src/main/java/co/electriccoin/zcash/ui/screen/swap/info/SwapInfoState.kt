package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.ImageResource

/**
 * @param providerIcons the logo of every swap provider, drawn overlapping in this order.
 */
data class SwapInfoState(
    override val onBack: () -> Unit,
    val onLearnMoreClick: () -> Unit,
    val providerIcons: List<ImageResource.ByDrawable>,
) : ModalBottomSheetState {
    companion object {
        val preview: SwapInfoState =
            SwapInfoState(
                onBack = {},
                onLearnMoreClick = {},
                providerIcons =
                    listOf(
                        ImageResource.ByDrawable(R.drawable.ic_provider_flashnet),
                        ImageResource.ByDrawable(R.drawable.ic_provider_maya),
                        ImageResource.ByDrawable(R.drawable.ic_provider_near),
                    ),
            )
    }
}
