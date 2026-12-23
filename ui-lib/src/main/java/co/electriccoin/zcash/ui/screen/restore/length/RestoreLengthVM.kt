package co.electriccoin.zcash.ui.screen.restore.length

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.IconButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.restore.info.SeedInfo
import co.electriccoin.zcash.ui.screen.restore.seed.RestoreSeedArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class RestoreLengthVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val selectedWordCount = MutableStateFlow(DEFAULT_WORD_COUNT)

    private var isLeftForGrid = false

    val state: StateFlow<RestoreLengthState> =
        selectedWordCount
            .map(::createState)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createState(selectedWordCount.value)
            )

    private fun createState(selected: Int) =
        RestoreLengthState(
            options =
                WORD_COUNTS.map { wordCount ->
                    RestoreLengthOptionState(
                        title = stringRes(R.string.restoreWallet_length_option, wordCount),
                        isChecked = wordCount == selected,
                        onClick = { onOptionClick(wordCount) }
                    )
                },
            nextButton =
                ButtonState(
                    text = stringRes(R.string.general_next),
                    onClick = ::onNextClick,
                ),
            dialogButton =
                IconButtonState(
                    icon = R.drawable.ic_help,
                    onClick = ::onInfoButtonClick,
                ),
            back = predictiveBack,
        )

    private fun onOptionClick(wordCount: Int) = selectedWordCount.update { wordCount }

    private fun onNextClick() {
        isLeftForGrid = true
        navigationRouter.forward(RestoreSeedArgs(selectedWordCount.value))
    }

    /**
     * The choice isn't remembered: coming back from the grid shows the default again. It is reset once the screen is
     * off, so the cards don't change during the transition, and only after Next, so a rotation keeps the choice.
     */
    fun onHidden() {
        if (isLeftForGrid) {
            isLeftForGrid = false
            selectedWordCount.update { DEFAULT_WORD_COUNT }
        }
    }

    private fun onInfoButtonClick() = navigationRouter.forward(SeedInfo)

    private fun onBack() = navigationRouter.back()
}

/** The phrase lengths the SDK's `SeedPhrase` accepts. */
@Suppress("MagicNumber")
private val WORD_COUNTS = listOf(12, 18, 24)

/** Phrases made in Zodl have 24 words. */
private const val DEFAULT_WORD_COUNT = 24
