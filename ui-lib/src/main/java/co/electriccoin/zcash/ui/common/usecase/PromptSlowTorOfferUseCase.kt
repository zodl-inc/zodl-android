package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavDestination.Companion.hasRoute
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Opens the sheet that offers to turn off a slow Tor once [SlowTorOfferRepository.isReadyToShow] and Home is on top. It
 * is the least urgent of the connection sheets, so it never takes the place of another one. It waits until the app is
 * unlocked and no send is in progress, and either one ends an open offer.
 */
class PromptSlowTorOfferUseCase(
    private val slowTorOfferRepository: SlowTorOfferRepository,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val applicationStateProvider: ApplicationStateProvider,
    private val appAccessLockProvider: AppAccessLockProvider,
    private val navigationRouter: NavigationRouter,
) {
    suspend operator fun invoke() =
        coroutineScope {
            launch { openWhenReady() }
            launch { closeWhenHeldBack() }
        }

    private suspend fun openWhenReady() =
        combine(
            slowTorOfferRepository.isReadyToShow,
            applicationStateProvider.isInForeground,
            canShow(),
        ) { isReady, isInForeground, canShow -> isReady && isInForeground && canShow }
            .distinctUntilChanged()
            .collectLatest { canOpen -> if (canOpen) openOnHome() }

    private suspend fun closeWhenHeldBack() =
        combine(slowTorOfferRepository.isOffered, canShow()) { isOffered, canShow -> isOffered && !canShow }
            .distinctUntilChanged()
            .collect { isHeldBack -> if (isHeldBack) slowTorOfferRepository.onClosed() }

    private fun canShow() =
        combine(appAccessLockProvider.isLocked, getSendInProgress.observe()) { isLocked, isSendInProgress ->
            !isLocked && !isSendInProgress
        }

    /**
     * Asks again quickly only when the router dropped the command: each one makes the router forget the last command,
     * so a double tap would open a screen twice. Under another screen it waits for a screen to leave the back stack,
     * and listens for that before it asks, so that none is missed. It never returns by itself: once the offer is shown
     * it is no longer ready, which cancels this.
     */
    private suspend fun openOnHome() =
        coroutineScope {
            while (true) {
                val screenLeft =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        navigationRouter.observeRoutesLeftBackStack().first()
                    }
                val isHomeOnTop = withTimeoutOrNull(OPEN_RETRY_SECONDS.seconds) { tryToOpen().await() }
                if (isHomeOnTop == false) screenLeft.await() else screenLeft.cancel()
                if (isHomeOnTop == true) delay(OPEN_RETRY_SECONDS.seconds)
            }
        }

    /**
     * Whether Home is on top, once the command runs and there is any screen. The offer counts as shown only then,
     * because the router drops the commands that nobody receives.
     */
    private fun tryToOpen(): Deferred<Boolean> {
        val isHomeOnTop = CompletableDeferred<Boolean>()
        navigationRouter.custom { current ->
            val isHome = current?.destination?.hasRoute(HomeArgs::class) == true
            if (current != null) isHomeOnTop.complete(isHome)
            if (isHome && slowTorOfferRepository.onPresented()) {
                NavigationCommand.Forward(listOf(SlowTorOfferArgs))
            } else {
                null
            }
        }
        return isHomeOnTop
    }
}

private const val OPEN_RETRY_SECONDS = 1
