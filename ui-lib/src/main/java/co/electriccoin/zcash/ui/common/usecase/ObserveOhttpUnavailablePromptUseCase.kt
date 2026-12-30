package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import cash.z.ecc.android.sdk.internal.Twig
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.privateconnection.RequestHealthDetection
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Opens the "private connection unavailable" prompt once per outage episode, on whatever screen the user is on.
 * An episode ends when [AutomaticServerRepository.ohttpUnavailable] turns false again, which also closes the
 * prompt if it is still on top; "Keep waiting" does not re-arm it. If the outage is confirmed while the app is in
 * the background, or while it waits for the user to pass app access authentication, the prompt waits until the
 * app is in the foreground and unlocked: it changes the network settings, so it must never be usable in front of
 * the lock screen. It also waits while a send or signing flow is in progress: the switch rebuilds the
 * Synchronizer, which the automatic lane never does mid-transaction. And with Tor on it waits
 * until Tor is known not to be the cause ([TorFailureRepository.isOhttpOutageConfirmed]): a failing Tor breaks the
 * private connection too, and has its own sheet (see [PromptTorFailureUseCase]). An open offer to turn off a slow Tor
 * is not covered either: the prompt waits until its sheet is gone.
 */
class ObserveOhttpUnavailablePromptUseCase(
    private val automaticServerRepository: AutomaticServerRepository,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val applicationStateProvider: ApplicationStateProvider,
    private val appAccessLockProvider: AppAccessLockProvider,
    private val navigationRouter: NavigationRouter,
    private val requestHealthDetection: RequestHealthDetection,
    private val torFailureRepository: TorFailureRepository,
    private val slowTorOfferRepository: SlowTorOfferRepository,
) {
    /**
     * Observes OHTTP unavailability and shows the prompt when appropriate.
     *
     * Uses `awaitCancellation()` to hold the episode open; `collectLatest` cancels this suspension
     * once the outage clears, which closes the prompt and allows the next outage to trigger a new one.
     */
    suspend operator fun invoke() {
        automaticServerRepository.ohttpUnavailable
            .catch { Twig.error(it) { "Private connection prompt: the outage signal failed" } }
            .collectLatest { unavailable ->
                if (unavailable) {
                    canShow().first { it }
                    try {
                        showPrompt()
                        awaitCancellation()
                    } finally {
                        if (requestHealthDetection.isEnabled()) closePrompt()
                    }
                }
            }
    }

    private fun canShow() =
        combine(
            applicationStateProvider.isInForeground,
            appAccessLockProvider.isLocked,
            getSendInProgress.observe(),
            torFailureRepository.isOhttpOutageConfirmed,
            slowTorOfferRepository.isOffered,
        ) { foreground, locked, sendInProgress, isConfirmed, isSlowTorOffered ->
            foreground && !locked && !sendInProgress && isConfirmed && !isSlowTorOffered
        }

    /** Closes the prompt only when it is the screen on top: a send flow pushed above it must not be popped. */
    private fun closePrompt() =
        navigationRouter.custom { current ->
            if (current?.destination?.hasRoute(OhttpUnavailableArgs::class) == true) {
                NavigationCommand.Back
            } else {
                null
            }
        }

    /**
     * The prompt can be left open while the gateway flaps and starts a new episode: never stack a second one. The offer
     * to turn off a slow Tor is over a moment before its sheet is gone, and the prompt must not open above it.
     *
     * The router drops commands, so this repeats until one of them has decided. A command that runs late, after another
     * one has decided or the episode is over, does nothing.
     */
    private suspend fun showPrompt() {
        val decision = CompletableDeferred<Unit>()
        try {
            do {
                canShow().first { it }
                navigationRouter.custom { current -> promptCommand(current?.destination, decision) }
            } while (withTimeoutOrNull(SHOW_RETRY_SECONDS.seconds) { decision.await() } == null)
        } finally {
            decision.cancel()
        }
    }

    private fun promptCommand(
        current: NavDestination?,
        decision: CompletableDeferred<Unit>
    ): NavigationCommand? {
        val isPromptOpen = current?.hasRoute(OhttpUnavailableArgs::class) == true
        return when {
            current?.hasRoute(SlowTorOfferArgs::class) == true -> null
            !decision.complete(Unit) || isPromptOpen -> null
            else -> NavigationCommand.Forward(listOf(OhttpUnavailableArgs))
        }
    }
}

private const val SHOW_RETRY_SECONDS = 1
