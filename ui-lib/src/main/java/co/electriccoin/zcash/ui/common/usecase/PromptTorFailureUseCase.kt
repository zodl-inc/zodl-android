package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.OnboardingGraph
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.error.SyncErrorArgs
import co.electriccoin.zcash.ui.screen.home.disconnected.WalletDisconnectedInfo
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import co.electriccoin.zcash.ui.screen.torfailure.TorFailureArgs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Opens the "Can't connect over Tor" sheet while [TorFailureRepository.prompt] asks for it, on whatever screen the
 * user is on, and closes it when that ends if it is still on top. Like the private connection prompt it waits
 * until the app is in the foreground and unlocked, and until no send, signing flow or migration send is in progress:
 * turning Tor off rebuilds the Synchronizer, and a migration send has its own Tor sheet. A send that starts and
 * an app that locks close the sheet, which has a window of its own above the lock; it opens again after them.
 */
class PromptTorFailureUseCase(
    private val torFailureRepository: TorFailureRepository,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val applicationStateProvider: ApplicationStateProvider,
    private val appAccessLockProvider: AppAccessLockProvider,
    private val navigationRouter: NavigationRouter,
) {
    suspend operator fun invoke() {
        torFailureRepository.prompt.collectLatest { prompt ->
            if (prompt != null) {
                while (true) {
                    combine(applicationStateProvider.isInForeground, canShow()) { foreground, canShow ->
                        foreground && canShow
                    }.first { it }
                    try {
                        if (showPrompt()) canShow().first { !it }
                    } finally {
                        navigationRouter.ifOnTop(TorFailureArgs::class, NavigationCommand.Back)
                    }
                }
            }
        }
    }

    private fun canShow() =
        combine(appAccessLockProvider.isLocked, getSendInProgress.observe()) { locked, sendInProgress ->
            !locked && !sendInProgress
        }

    /**
     * Takes the place of another sheet about the same connection, so that only one of them is ever open. False when
     * the UI is only being started: a command is lost before the navigation host is there, and a sheet above the
     * onboarding that the host starts with is lost when the wallet replaces it.
     */
    private suspend fun showPrompt(): Boolean {
        val shown = CompletableDeferred<Unit>()
        navigationRouter.custom { current ->
            val destination = current?.destination
            if (destination == null || destination.isOnboarding()) {
                null
            } else {
                shown.complete(Unit)
                destination.promptCommand()
            }
        }
        return withTimeoutOrNull(SHOW_TIMEOUT) { shown.await() } != null
    }

    private fun NavDestination.promptCommand() =
        when {
            hasRoute(TorFailureArgs::class) -> null
            isConnectionSheet() -> NavigationCommand.Replace(listOf(TorFailureArgs))
            else -> NavigationCommand.Forward(listOf(TorFailureArgs))
        }

    private fun NavDestination.isOnboarding() = parent?.route == OnboardingGraph::class.qualifiedName

    private fun NavDestination.isConnectionSheet() =
        listOf(
            OhttpUnavailableArgs::class,
            SyncErrorArgs::class,
            WalletDisconnectedInfo::class,
            SlowTorOfferArgs::class,
        ).any { hasRoute(it) }
}

/** After this the sheet is tried again. */
private val SHOW_TIMEOUT = 1.seconds
