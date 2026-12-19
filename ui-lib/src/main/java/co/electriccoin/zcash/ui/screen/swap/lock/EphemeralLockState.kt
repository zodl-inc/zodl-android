package co.electriccoin.zcash.ui.screen.swap.lock

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteInfoItem

internal data class EphemeralLockState(
    val items: List<SwapQuoteInfoItem>,
    val amount: SwapQuoteInfoItem,
    val secondaryButton: ButtonState,
    val primaryButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState
