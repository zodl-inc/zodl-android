package co.electriccoin.zcash.ui.screen.restore.length

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

data class RestoreLengthState(
    val title: StringResource,
    val subtitle: StringResource,
    val message: StringResource,
    val options: List<RestoreLengthOptionState>,
    val nextButton: ButtonState,
    val dialogButton: IconButtonState,
    val back: BackNavigation,
) {
    companion object {
        val preview: RestoreLengthState =
            create(
                wordCounts = WORD_COUNTS,
                selectedWordCount = DEFAULT_WORD_COUNT,
                onOptionClick = {},
                onNextClick = {},
                onInfoClick = {},
                back = BackNavigation.PredictiveBack {},
            )

        fun create(
            wordCounts: List<Int>,
            selectedWordCount: Int,
            onOptionClick: (Int) -> Unit,
            onNextClick: () -> Unit,
            onInfoClick: () -> Unit,
            back: BackNavigation,
        ) = RestoreLengthState(
            title = stringRes(R.string.root_existingWallet_restore),
            subtitle = stringRes(R.string.restore_subtitle),
            message = stringRes(R.string.restoreWallet_length_info),
            options =
                wordCounts.map { wordCount ->
                    RestoreLengthOptionState(
                        title = stringRes(R.string.restoreWallet_length_option, wordCount),
                        isChecked = wordCount == selectedWordCount,
                        onClick = { onOptionClick(wordCount) }
                    )
                },
            nextButton =
                ButtonState(
                    text = stringRes(R.string.general_next),
                    onClick = onNextClick,
                ),
            dialogButton =
                IconButtonState(
                    icon = R.drawable.ic_help,
                    onClick = onInfoClick,
                ),
            back = back,
        )
    }
}

data class RestoreLengthOptionState(
    val title: StringResource,
    val isChecked: Boolean,
    val onClick: () -> Unit,
)
