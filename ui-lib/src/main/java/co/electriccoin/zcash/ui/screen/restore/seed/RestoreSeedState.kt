package co.electriccoin.zcash.ui.screen.restore.seed

import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.SeedTextFieldState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource

data class RestoreSeedState(
    val message: StringResource,
    val seed: SeedTextFieldState,
    val back: BackNavigation,
    val dialogButton: IconButtonState,
    val nextButton: ButtonState
)

data class RestoreSeedSuggestionsState(
    val isVisible: Boolean,
    val suggestions: List<String>,
)
