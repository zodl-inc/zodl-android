package co.electriccoin.zcash.ui.screen.slowtoroffer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.IsSlowTorOfferAnsweredStorageProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorCheckState
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.usecase.AnswerSlowTorOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.PromptTorFailureUseCase
import co.electriccoin.zcash.ui.common.usecase.SlowTorOfferAnswer
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.ifOnTop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * The sheet that offers to turn off a slow Tor. It closes only because the offer is over: an answer ends it, and so do
 * a lock, a send, and a sync that is done. A sheet that is restored without an offer closes at once.
 */
class SlowTorOfferVM(
    private val isSlowTorOfferAnsweredStorageProvider: IsSlowTorOfferAnsweredStorageProvider,
    private val slowTorOfferRepository: SlowTorOfferRepository,
    private val torFailureRepository: TorFailureRepository,
    private val appAccessLockProvider: AppAccessLockProvider,
    private val answerSlowTorOffer: AnswerSlowTorOfferUseCase,
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    /** The flag is read only once: an answer changes it while the sheet is still on its way out. */
    val state: StateFlow<SlowTorOfferState?> =
        flow { emit(createState(isTurnOffForGoodOffered = isSlowTorOfferAnsweredStorageProvider.get())) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            slowTorOfferRepository.isOffered.first { !it }
            awaitTorFailureSheet()
            close()
        }
    }

    /** Another navigation can remove the sheet without an answer; an offer that nobody sees must not stay open. */
    override fun onCleared() = slowTorOfferRepository.onClosed()

    /** A Tor that fails ends the offer too, and [PromptTorFailureUseCase] then puts its own sheet in its place. */
    private suspend fun awaitTorFailureSheet() {
        if (torFailureRepository.state.first() == TorCheckState.FAILING) {
            withTimeoutOrNull(TOR_FAILURE_SHEET_TIMEOUT_SECONDS.seconds) { appAccessLockProvider.isLocked.first { it } }
        }
    }

    /** The router can drop a command, so this repeats until the sheet is gone, and this view model with it. */
    private suspend fun close() {
        while (true) {
            navigationRouter.ifOnTop(SlowTorOfferArgs::class, NavigationCommand.Back)
            delay(CLOSE_RETRY_SECONDS.seconds)
        }
    }

    private fun createState(isTurnOffForGoodOffered: Boolean) =
        SlowTorOfferState.create(
            isTurnOffForGoodOffered = isTurnOffForGoodOffered,
            onTurnOffForGoodClick = { answer(SlowTorOfferAnswer.TURN_OFF_FOR_GOOD) },
            onTurnOffClick = { answer(SlowTorOfferAnswer.TURN_OFF_FOR_SESSION) },
            onKeepClick = ::onBack,
            back = BackNavigation.PredictiveBack(::onBack),
        )

    private fun onBack() = answer(SlowTorOfferAnswer.KEEP_TOR)

    private fun answer(answer: SlowTorOfferAnswer) {
        viewModelScope.launch { answerSlowTorOffer(answer) }
    }
}

private const val TOR_FAILURE_SHEET_TIMEOUT_SECONDS = 2

private const val CLOSE_RETRY_SECONDS = 1
