package co.electriccoin.zcash.ui.screen.torfailure

import androidx.lifecycle.ViewModelStore
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SlowTorOfferRepository
import co.electriccoin.zcash.ui.common.repository.TorCheckState
import co.electriccoin.zcash.ui.common.repository.TorFailureRepository
import co.electriccoin.zcash.ui.common.usecase.GetSendInProgressUseCase
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class TorFailureVMTest {
    private val torProvider = mockk<IsTorEnabledStorageProvider>(relaxed = true)
    private val synchronizerProvider = mockk<SynchronizerProvider>(relaxed = true)
    private val torState = MutableStateFlow(TorCheckState.FAILING)
    private val torFailureRepository =
        mockk<TorFailureRepository>(relaxed = true) {
            every { state } returns torState
            every { prompt } returns torState.map { state -> 0.takeIf { state == TorCheckState.FAILING } }
            every { retry() } answers { torState.value = TorCheckState.CHECKING }
        }
    private val offered = MutableStateFlow(false)
    private var isStarting = false
    private val slowTorOfferRepository =
        mockk<SlowTorOfferRepository>(relaxed = true) {
            every { isOffered } returns offered
            every { isTorStarting } answers { isStarting }
            every { startOver() } answers { offered.value = false }
            every { onAnswered() } answers { offered.value = false }
        }
    private val migrationSendRepository = MigrationSendRepositoryImpl()
    private val inTransaction = MutableStateFlow(false)
    private val locked = MutableStateFlow(false)
    private val isPrivateConnection = MutableSharedFlow<Boolean>()
    private var onTop: KClass<*> = TorFailureArgs::class
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { onTop }
    private val store = ViewModelStore()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun turningTorOffIsThePrimaryButtonAndRetryingTheSecondaryOne() =
        runVmTest {
            val state = vm().state.value

            assertEquals(stringRes(R.string.torFailureSheet_title), state.title)
            assertEquals(stringRes(R.string.torFailureSheet_body), state.body)
            assertEquals(stringRes(R.string.torFailureSheet_retry), state.retryButton.text)
            assertEquals(ButtonStyle.SECONDARY, state.retryButton.style)
            assertEquals(stringRes(R.string.torFailureSheet_turnOff), state.turnOffButton.text)
            assertEquals(ButtonStyle.PRIMARY, state.turnOffButton.style)
        }

    @Test
    fun theWarningFollowsTheServerInUse() =
        runVmTest {
            val vm = vm()
            assertEquals(torOffWarning(isPrivateConnection = false), vm.state.value.warning, "not known yet")

            for (isPrivate in listOf(true, false, true)) {
                isPrivateConnection.emit(isPrivate)
                runCurrent()
                assertEquals(torOffWarning(isPrivate), vm.state.value.warning)
            }
        }

    @Test
    fun turningTorOffStoresTheSettingForEitherReason() =
        runVmTest {
            for (isSlow in listOf(false, true)) {
                if (isSlow) slowTor(isTorStarting = false)
                vm()
                    .state.value.turnOffButton
                    .onClick()
                runCurrent()
            }

            coVerify(exactly = 2) { torProvider.store(false) }
            verify(exactly = 2) { slowTorOfferRepository.startOver() }
            verify(exactly = 0) { synchronizerProvider.resetSynchronizer() }
        }

    /** The answer ends the offer, which closes the sheet and cancels its scope. */
    @Test
    fun aSheetThatIsGoneStillTurnsTorOff() =
        runVmTest {
            var isStored = false
            coEvery { torProvider.store(false) } coAnswers {
                delay(1.seconds)
                isStored = true
            }
            vm()
                .state.value.turnOffButton
                .onClick()
            runCurrent()
            store.clear()
            advanceTimeBy(2.seconds)

            assertTrue(isStored)
            verify(exactly = 1) { slowTorOfferRepository.startOver() }
        }

    @Test
    fun retryingAFailingTorReconnectsAndStartsBothChecksOver() =
        runVmTest {
            retry()

            verifyOrder {
                synchronizerProvider.resetSynchronizer()
                torFailureRepository.retry()
                slowTorOfferRepository.startOver()
            }
            coVerify(exactly = 0) { torProvider.store(any()) }
            assertEquals(BACK, commands)
        }

    @Test
    fun retryingASlowSyncReconnects() =
        runVmTest {
            slowTor(isTorStarting = false)
            retry()

            verifyOrder {
                synchronizerProvider.resetSynchronizer()
                torFailureRepository.retry()
                slowTorOfferRepository.startOver()
            }
            assertEquals(BACK, commands)
        }

    @Test
    fun retryingATorThatIsStillStartingLeavesItAlone() =
        runVmTest {
            slowTor(isTorStarting = true)
            retry()

            verify(exactly = 0) { synchronizerProvider.resetSynchronizer() }
            verify(exactly = 0) { torFailureRepository.retry() }
            verify(exactly = 1) { slowTorOfferRepository.startOver() }
            assertEquals(BACK, commands)
        }

    @Test
    fun closingTheSheetAnswersBothReasonsAndKeepsTor() =
        runVmTest {
            for (isTorStarting in listOf(true, false)) {
                slowTor(isTorStarting)
                vm()
                    .state.value.back
                    .onBack()
                verify(exactly = 1) { torFailureRepository.onPromptDismissed(isTorStarting) }
            }
            verify(exactly = 2) { slowTorOfferRepository.onAnswered() }

            coVerify(exactly = 0) { torProvider.store(any()) }
            verify(exactly = 0) { synchronizerProvider.resetSynchronizer() }
        }

    @Test
    fun theSheetClosesOnceItsReasonIsOver() =
        runVmTest {
            vm()
            advanceTimeBy(60.seconds)
            assertEquals(emptyList(), commands)

            torState.value = TorCheckState.IDLE
            runCurrent()
            assertEquals(BACK, commands)
        }

    /** The offer ends because Tor fails, and here the prompt has not told so yet. */
    @Test
    fun aTorThatFailsUnderAnOpenOfferKeepsTheSheet() =
        runVmTest {
            slowTor(isTorStarting = true)
            every { torFailureRepository.prompt } returns MutableStateFlow(null)
            vm()
            every { torFailureRepository.prompt } returns MutableStateFlow(0)
            offered.value = false
            advanceTimeBy(60.seconds)
            assertEquals(emptyList(), commands)
        }

    @Test
    fun aRestoredSheetWithoutAReasonCloses() =
        runVmTest {
            torState.value = TorCheckState.IDLE
            vm()
            assertEquals(BACK, commands)
        }

    @Test
    fun nothingElseIsPopped() =
        runVmTest {
            onTop = HomeArgs::class
            torState.value = TorCheckState.IDLE
            vm()
            advanceTimeBy(5.seconds)
            assertEquals(emptyList(), commands)
        }

    @Test
    fun aDroppedCloseIsRepeated() =
        runVmTest {
            every { navigationRouter.custom(any()) } returns Unit
            torState.value = TorCheckState.IDLE
            vm()
            val later = navigationRouter.recordCustomCommands { onTop }
            advanceTimeBy(1001.milliseconds)
            assertEquals(BACK, later)
        }

    /** Another navigation took the sheet away. */
    @Test
    fun aSheetThatIsGoneClosesItsOffer() =
        runVmTest {
            vm()
            verify(exactly = 0) { slowTorOfferRepository.onClosed() }
            store.clear()
            verify(exactly = 1) { slowTorOfferRepository.onClosed() }
        }

    @Test
    fun aStartingTransactionClosesTheSheetAndDisablesItsButtons() =
        runVmTest {
            val state = vm().state.value
            assertEquals(emptyList(), commands)

            inTransaction.value = true
            runCurrent()
            assertEquals(BACK, commands)
            verify(exactly = 0) { torFailureRepository.onPromptDismissed(any()) }

            state.turnOffButton.onClick()
            state.retryButton.onClick()
            runCurrent()
            assertNothingChanged()
        }

    @Test
    fun aMigrationSendClosesTheSheetAndDisablesItsButtons() =
        runVmTest {
            val state = vm().state.value
            migrationSendRepository.hold(this)
            runCurrent()
            assertEquals(BACK, commands)

            state.turnOffButton.onClick()
            state.retryButton.onClick()
            runCurrent()
            assertNothingChanged()
        }

    @Test
    fun aLockClosesTheSheetAndDisablesItsAnswers() =
        runVmTest {
            val state = vm().state.value
            locked.value = true
            runCurrent()
            assertEquals(BACK, commands)

            state.turnOffButton.onClick()
            state.retryButton.onClick()
            state.back.onBack()
            runCurrent()

            assertNothingChanged()
            verify(exactly = 0) { torFailureRepository.onPromptDismissed(any()) }
            verify(exactly = 0) { slowTorOfferRepository.onAnswered() }
        }

    @Test
    fun aTorThatRecoveredBeforeTheTapStaysOnAndIsNotRestarted() =
        runVmTest {
            for (state in listOf(TorCheckState.IDLE, TorCheckState.CHECKING)) {
                torState.value = state
                with(vm().state.value) {
                    turnOffButton.onClick()
                    retryButton.onClick()
                }
                runCurrent()
            }

            assertNothingChanged()
        }

    private fun assertNothingChanged() {
        coVerify(exactly = 0) { torProvider.store(any()) }
        verify(exactly = 0) { synchronizerProvider.resetSynchronizer() }
        verify(exactly = 0) { torFailureRepository.retry() }
        verify(exactly = 0) { slowTorOfferRepository.startOver() }
    }

    private fun slowTor(isTorStarting: Boolean) {
        torState.value = TorCheckState.IDLE
        offered.value = true
        isStarting = isTorStarting
    }

    private fun TestScope.retry() {
        vm()
            .state.value.retryButton
            .onClick()
        runCurrent()
    }

    /** The view model repeats its close until it is cleared, so it must be before the test waits for its coroutines. */
    private fun runVmTest(block: suspend TestScope.() -> Unit) =
        runTest {
            block()
            store.clear()
        }

    private fun TestScope.vm(): TorFailureVM {
        val vm =
            TorFailureVM(
                isTorEnabledStorageProvider = torProvider,
                synchronizerProvider = synchronizerProvider,
                torFailureRepository = torFailureRepository,
                slowTorOfferRepository = slowTorOfferRepository,
                getSendInProgress =
                    GetSendInProgressUseCase(
                        automaticServerRepository = mockk { every { isTransactionInProgress } returns inTransaction },
                        migrationSendRepository = migrationSendRepository
                    ),
                appAccessLockProvider = mockk { every { isLocked } returns locked },
                navigationRouter = navigationRouter,
                getPrivateConnectionInUse = mockk { every { observe() } returns isPrivateConnection },
            )
        store.put("vm", vm)
        runCurrent()
        return vm
    }

    private companion object {
        val BACK = listOf<NavigationCommand>(NavigationCommand.Back)
    }
}
