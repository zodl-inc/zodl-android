package co.electriccoin.zcash.ui.screen.restore.seed

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.component.SeedTextFieldState
import co.electriccoin.zcash.ui.design.component.SeedWordInnerTextFieldState
import co.electriccoin.zcash.ui.design.component.SeedWordTextFieldState
import co.electriccoin.zcash.ui.design.component.TextSelection
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

data class RestoreSeedState(
    val title: StringResource,
    val subtitle: StringResource,
    val message: StringResource,
    val seed: SeedTextFieldState,
    val back: BackNavigation,
    val dialogButton: IconButtonState,
    val nextButton: ButtonState
) {
    companion object {
        val preview =
            RestoreSeedState(
                title = stringRes(R.string.root_existingWallet_restore),
                subtitle = stringRes(R.string.restore_subtitle),
                message = stringRes(R.string.restoreWallet_info, 24),
                seed =
                    SeedTextFieldState(
                        values =
                            (1..24).map {
                                SeedWordTextFieldState(
                                    innerState =
                                        SeedWordInnerTextFieldState(
                                            value = "asd",
                                            selection = TextSelection.Start
                                        ),
                                    onValueChange = { },
                                    isError = false
                                )
                            }
                    ),
                back = BackNavigation.PredictiveBack {},
                dialogButton = IconButtonState(R.drawable.ic_help) {},
                nextButton =
                    ButtonState(
                        text = stringRes("Next"),
                        onClick = {}
                    )
            )
    }
}

data class RestoreSeedSuggestionsState(
    val isVisible: Boolean,
    val suggestions: List<String>,
) {
    companion object {
        val preview =
            RestoreSeedSuggestionsState(
                isVisible = true,
                suggestions = listOf("Word 1", "Word 2"),
            )
    }
}
