package co.electriccoin.zcash.ui.screen.connectkeystone.date

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import java.time.YearMonth

data class KeystoneDateState(
    val title: StringResource,
    val subtitle: StringResource,
    val message: StringResource,
    val note: StringResource,
    val selection: YearMonth,
    val next: ButtonState,
    val enterBlockHeight: ButtonState,
    val back: BackNavigation,
    val onInfo: () -> Unit,
    val onYearMonthChange: (YearMonth) -> Unit,
)
