package co.electriccoin.zcash.ui.screen.torfailure

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.TorCheckState
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.usecase.GetSendInProgressUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.ifOnTop
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The sheet for a Tor that can't connect. Both of its actions rebuild the Synchronizer, which must not happen during a
 * transaction or a migration send, so the sheet closes when one starts and its actions do nothing while one is in
 * progress. Nor do they while the app is locked: the sheet can still be on its way out above the lock then.
 *
 * Every way out closes the sheet only while it is on top: ending the failure also makes the prompt close it, and a
 * second pop would leave the screen below.
 */
class TorFailureVM(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val synchronizerProvider: SynchronizerProvider,
    private val torFailureRepository: TorFailureRepository,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val appAccessLockProvider: AppAccessLockProvider,
    private val navigationRouter: NavigationRouter,
) : ViewModel() {
    val state: StateFlow<TorFailureState> =
        MutableStateFlow(
            TorFailureState.create(
                onTurnOffClick = ::onTurnOffClick,
                onRetryClick = ::onRetryClick,
                back = BackNavigation.PredictiveBack(::onBack),
            )
        )

    init {
        viewModelScope.launch {
            getSendInProgress.observe().first { it }
            close()
        }
    }

    /** Tor can recover just before the tap, with the sheet still on its way out: then it only closes. */
    private fun onTurnOffClick() =
        closeAfter {
            if (torFailureRepository.state.first() == TorCheckState.FAILING) {
                isTorEnabledStorageProvider.turnOffForSession()
            }
        }

    private fun onRetryClick() =
        closeAfter {
            synchronizerProvider.resetSynchronizer()
            torFailureRepository.retry()
        }

    /** Only the user closing the sheet ends the prompt; one closed by a send or the lock opens again after it. */
    private fun onBack() {
        if (!appAccessLockProvider.isLocked.value) torFailureRepository.onPromptDismissed()
        close()
    }

    private fun closeAfter(action: suspend () -> Unit) {
        viewModelScope.launch {
            if (!appAccessLockProvider.isLocked.value && !getSendInProgress()) {
                action()
                close()
            }
        }
    }

    private fun close() = navigationRouter.ifOnTop(TorFailureArgs::class, NavigationCommand.Back)
}
