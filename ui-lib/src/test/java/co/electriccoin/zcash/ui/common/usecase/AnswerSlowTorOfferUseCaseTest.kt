package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class AnswerSlowTorOfferUseCaseTest {
    private val repository = mockk<SlowTorOfferRepository>(relaxed = true) { every { onAnswered() } returns true }
    private val tor = mockk<IsTorEnabledStorageProvider>(relaxed = true)
    private val locked = MutableStateFlow(false)
    private var isSending = false

    private val answerOffer =
        AnswerSlowTorOfferUseCase(
            slowTorOfferRepository = repository,
            isTorEnabledStorageProvider = tor,
            getSendInProgress = mockk { coEvery { this@mockk() } answers { isSending } },
            appAccessLockProvider = mockk { every { isLocked } returns locked },
        )

    @Test
    fun keepingTorOnlyAnswersTheOffer() =
        runTest {
            answerOffer(SlowTorOfferAnswer.KEEP_TOR)

            verify(exactly = 1) { repository.onAnswered() }
            confirmVerified(tor)
        }

    @Test
    fun turningTorOffStoresTheSettingAfterTheAnswer() =
        runTest {
            answerOffer(SlowTorOfferAnswer.TURN_OFF)

            coVerifyOrder {
                repository.onAnswered()
                tor.store(false)
            }
            confirmVerified(tor)
        }

    @Test
    fun aLockedAppIgnoresEveryAnswer() =
        runTest {
            locked.value = true
            SlowTorOfferAnswer.entries.forEach { answerOffer(it) }

            verify(exactly = 0) { repository.onAnswered() }
            confirmVerified(tor)
        }

    @Test
    fun aSendAllowsOnlyToKeepTor() =
        runTest {
            isSending = true
            answerOffer(SlowTorOfferAnswer.TURN_OFF)
            verify(exactly = 0) { repository.onAnswered() }

            answerOffer(SlowTorOfferAnswer.KEEP_TOR)
            verify(exactly = 1) { repository.onAnswered() }
            confirmVerified(tor)
        }

    @Test
    fun anOfferThatIsAlreadyOverTurnsNothingOff() =
        runTest {
            every { repository.onAnswered() } returns false
            SlowTorOfferAnswer.entries.forEach { answerOffer(it) }

            confirmVerified(tor)
        }

    /** The sheet closes as soon as the offer is answered, and cancels the scope that the answer was given in. */
    @Test
    fun theAnswerIsAppliedAlsoWhenItsCallerIsGone() =
        runTest {
            var isStored = false
            coEvery { tor.store(false) } coAnswers {
                delay(1.seconds)
                isStored = true
            }
            val caller = launch(start = CoroutineStart.UNDISPATCHED) { answerOffer(SlowTorOfferAnswer.TURN_OFF) }
            caller.cancel()
            caller.join()

            assertTrue(isStored)
        }
}
