package co.electriccoin.zcash.ui.screen.swap.info

import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.screen.swap.icon

/**
 * @param providerIcons the logo of every swap provider, drawn overlapping in this order.
 */
data class SwapInfoState(
    override val onBack: () -> Unit,
    val onLearnMoreClick: () -> Unit,
    val providerIcons: List<ImageResource> = SwapProvider.entries.reversed().map { it.icon() },
) : ModalBottomSheetState
