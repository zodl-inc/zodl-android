package co.electriccoin.zcash.ui.common.usecase

import androidx.navigation.NavDestination.Companion.hasRoute
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferArgs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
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
            .collectLatest { canOpen ->
                while (canOpen) {
                    openOnHome()
                    delay(OPEN_RETRY_SECONDS.seconds)
                }
            }

    private suspend fun closeWhenHeldBack() =
        combine(slowTorOfferRepository.isOffered, canShow()) { isOffered, canShow -> isOffered && !canShow }
            .distinctUntilChanged()
            .collect { isHeldBack -> if (isHeldBack) slowTorOfferRepository.onClosed() }

    private fun canShow() =
        combine(appAccessLockProvider.isLocked, getSendInProgress.observe()) { isLocked, isSendInProgress ->
            !isLocked && !isSendInProgress
        }

    /** The offer counts as shown only when the command runs, because the router drops the ones nobody receives. */
    private fun openOnHome() =
        navigationRouter.custom { current ->
            if (current?.destination?.hasRoute(HomeArgs::class) == true && slowTorOfferRepository.onPresented()) {
                NavigationCommand.Forward(listOf(SlowTorOfferArgs))
            } else {
                null
            }
        }
}

private const val OPEN_RETRY_SECONDS = 1
