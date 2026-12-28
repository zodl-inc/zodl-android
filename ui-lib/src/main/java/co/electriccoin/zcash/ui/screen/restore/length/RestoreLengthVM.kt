package co.electriccoin.zcash.ui.screen.restore.length

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.screen.restore.info.SeedInfo
import co.electriccoin.zcash.ui.screen.restore.seed.RestoreSeedArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RestoreLengthVM(
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val selectedWordCount = MutableStateFlow(DEFAULT_WORD_COUNT)

    val state: StateFlow<RestoreLengthState> =
        selectedWordCount
            .map(::createState)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = createState(selectedWordCount.value)
            )

    init {
        viewModelScope.launch {
            navigationRouter
                .observeRoutesLeftBackStack()
                .filter { routes -> routes.any(::isGridRoute) }
                .collect { selectedWordCount.update { DEFAULT_WORD_COUNT } }
        }
    }

    private fun createState(selected: Int) =
        RestoreLengthState.create(
            wordCounts = WORD_COUNTS,
            selectedWordCount = selected,
            onOptionClick = ::onOptionClick,
            onNextClick = ::onNextClick,
            onInfoClick = ::onInfoButtonClick,
            back = predictiveBack,
        )

    private fun onOptionClick(wordCount: Int) = selectedWordCount.update { wordCount }

    private fun onNextClick() = navigationRouter.forward(RestoreSeedArgs(selectedWordCount.value))

    private fun onInfoButtonClick() = navigationRouter.forward(SeedInfo)

    private fun onBack() = navigationRouter.back()
}

/** The grid's route also holds its argument, as `<class name>/{wordCount}`. */
private fun isGridRoute(route: String) = route.substringBefore('/') == RestoreSeedArgs::class.qualifiedName

/** The phrase lengths the SDK's `SeedPhrase` accepts. */
@Suppress("MagicNumber")
internal val WORD_COUNTS = listOf(12, 18, 24)

/**
 * Phrases made in Zodl have 24 words. The choice isn't remembered, so coming back from the grid shows this again.
 */
internal const val DEFAULT_WORD_COUNT = 24
