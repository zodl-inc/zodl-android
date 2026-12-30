package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.AppAccessLockProvider
import co.electriccoin.zcash.ui.common.provider.IsSlowTorOfferAnsweredStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

enum class SlowTorOfferAnswer { KEEP_TOR, TURN_OFF_FOR_SESSION, TURN_OFF_FOR_GOOD }

/**
 * Applies the answer to the slow Tor offer. Nothing happens while the app is locked, once the offer is over, or when
 * Tor is to be turned off during a send, because that rebuilds the Synchronizer.
 *
 * It can't be cancelled: the sheet closes as soon as the offer is answered, and with it goes the scope of its caller.
 */
class AnswerSlowTorOfferUseCase(
    private val slowTorOfferRepository: SlowTorOfferRepository,
    private val isSlowTorOfferAnsweredStorageProvider: IsSlowTorOfferAnsweredStorageProvider,
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val setTorEnabled: SetTorEnabledUseCase,
    private val getSendInProgress: GetSendInProgressUseCase,
    private val appAccessLockProvider: AppAccessLockProvider,
) {
    suspend operator fun invoke(answer: SlowTorOfferAnswer) =
        withContext(NonCancellable) {
            if (canAnswer(answer) && slowTorOfferRepository.onAnswered()) {
                isSlowTorOfferAnsweredStorageProvider.store(true)
                when (answer) {
                    SlowTorOfferAnswer.KEEP_TOR -> Unit
                    SlowTorOfferAnswer.TURN_OFF_FOR_SESSION -> isTorEnabledStorageProvider.turnOffForSession()
                    SlowTorOfferAnswer.TURN_OFF_FOR_GOOD -> setTorEnabled(false)
                }
            }
        }

    private suspend fun canAnswer(answer: SlowTorOfferAnswer) =
        !appAccessLockProvider.isLocked.value && (answer == SlowTorOfferAnswer.KEEP_TOR || !getSendInProgress())
}
