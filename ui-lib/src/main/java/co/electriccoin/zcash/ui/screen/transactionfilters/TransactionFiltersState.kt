package co.electriccoin.zcash.ui.screen.transactionfilters

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class TransactionFiltersState(
    val filters: List<TransactionFilterState>,
    override val back: BackNavigation,
    val primaryButton: ButtonState,
    val secondaryButton: ButtonState
) : ModalBottomSheetState

data class TransactionFilterState(
    val text: StringResource,
    val isSelected: Boolean,
    val onClick: () -> Unit
)
