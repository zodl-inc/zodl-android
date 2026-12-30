package co.electriccoin.zcash.ui.screen.torfailure

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorCheckState
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.usecase.GetPrivateConnectionInUseUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSendInProgressUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.ifOnTop
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

/**
 * The one sheet for a Tor that fails and for a Tor over which the start or the sync barely moves. It is open while
 * either of them is a reason for it. One that takes over from the other leaves it as it is, and every answer counts for
 * both. A sheet that is restored without a reason closes at once.
 *
 * Its buttons rebuild the Synchronizer, which must not happen during a transaction or a migration send, so the sheet
 * closes when one starts and the buttons do nothing while one is in progress. Nor do they while the app is locked: the
 * sheet can still be on its way out above the lock then.
 */
class TorFailureVM(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val synchronizerProvider: SynchronizerProvider,
    private val torFailureRepository: TorFailureRepository,
    private val slowTorOfferRepository: SlowTorOfferRepository,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val appAccessLockProvider: AppAccessLockProvider,
    private val navigationRouter: NavigationRouter,
    getPrivateConnectionInUse: GetPrivateConnectionInUseUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<TorFailureState> =
        getPrivateConnectionInUse
            .observe()
            .map(::createState)
            .stateIn(viewModelScope, SharingStarted.Eagerly, createState(isPrivateConnection = false))

    init {
        viewModelScope.launch { observeCanStayOpen().collectLatest { canStayOpen -> if (!canStayOpen) close() } }
    }

    /** Another navigation can remove the sheet without an answer; an offer that nobody sees must not stay open. */
    override fun onCleared() = slowTorOfferRepository.onClosed()

    /**
     * A Tor that fails ends the slow offer, and that can arrive before the prompt of the failure does. So the prompt is
     * read when the offer ends, and its flow only triggers.
     */
    private fun observeCanStayOpen() =
        combine(
            slowTorOfferRepository.isOffered,
            torFailureRepository.prompt,
            appAccessLockProvider.isLocked,
            getSendInProgress.observe(),
        ) { isOffered, _, isLocked, isSendInProgress ->
            !isLocked && !isSendInProgress && (isOffered || torFailureRepository.prompt.first() != null)
        }.distinctUntilChanged()

    /** The router can drop a command, so this repeats until the sheet is gone, and this view model with it. */
    private suspend fun close() {
        while (true) {
            navigationRouter.ifOnTop(TorFailureArgs::class, NavigationCommand.Back)
            delay(CLOSE_RETRY_SECONDS.seconds)
        }
    }

    private fun createState(isPrivateConnection: Boolean) =
        TorFailureState.create(
            isPrivateConnection = isPrivateConnection,
            onRetryClick = ::onRetryClick,
            onTurnOffClick = ::onTurnOffClick,
            back = predictiveBack,
        )

    private fun onTurnOffClick() = answer { isTorEnabledStorageProvider.store(false) }

    /** A Tor that is still starting goes on: a new start would only lose the time it has had. */
    private fun onRetryClick() =
        answer { isFailing ->
            if (isFailing || !slowTorOfferRepository.isTorStarting) {
                synchronizerProvider.resetSynchronizer()
                torFailureRepository.retry()
            }
        }

    /** Tor stays on. Only the user closing the sheet ends its prompt; one closed by a send or the lock opens again. */
    private fun onBack() {
        if (appAccessLockProvider.isLocked.value) return
        torFailureRepository.onPromptDismissed(isTorStarting = slowTorOfferRepository.isTorStarting)
        slowTorOfferRepository.onAnswered()
    }

    /**
     * Applies [action] and ends the reason for the sheet, which closes it. The reason can be over just before the tap,
     * with the sheet still on its way out: then nothing happens. The offer is read before the failure that ends it.
     *
     * It can't be cancelled: the sheet and this scope can be gone before it is done.
     */
    private fun answer(action: suspend (isFailing: Boolean) -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                if (!appAccessLockProvider.isLocked.value && !getSendInProgress()) {
                    val isOffered = slowTorOfferRepository.isOffered.first()
                    val isFailing = torFailureRepository.state.first() == TorCheckState.FAILING
                    if (isOffered || isFailing) {
                        action(isFailing)
                        slowTorOfferRepository.startOver()
                    }
                }
            }
        }
    }
}

private const val CLOSE_RETRY_SECONDS = 1
