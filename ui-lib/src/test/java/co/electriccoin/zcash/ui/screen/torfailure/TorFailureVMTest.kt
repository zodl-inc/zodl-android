package co.electriccoin.zcash.ui.screen.torfailure

import androidx.lifecycle.ViewModelStore
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepositoryImpl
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
import kotlinx.coroutines.test.StandardTestDispatcher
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
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class TorFailureVMTest {
    private val torProvider = mockk<IsTorEnabledStorageProvider>(relaxed = true)
    private val synchronizerProvider = mockk<SynchronizerProvider>(relaxed = true)
    private val torState = MutableStateFlow(TorCheckState.FAILING)
    private val torFailureRepository =
        mockk<TorFailureRepository>(relaxed = true) { every { state } returns torState }
    private val migrationSendRepository = MigrationSendRepositoryImpl()
    private val inTransaction = MutableStateFlow(false)
    private val locked = MutableStateFlow(false)
    private val isPrivateConnection = MutableSharedFlow<Boolean>()
    private var onTop: KClass<*> = TorFailureArgs::class
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { onTop }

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
        runTest {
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
        runTest {
            val vm = vm()
            runCurrent()
            assertEquals(torOffWarning(isPrivateConnection = false), vm.state.value.warning, "not known yet")

            for (isPrivate in listOf(true, false, true)) {
                isPrivateConnection.emit(isPrivate)
                runCurrent()
                assertEquals(torOffWarning(isPrivate), vm.state.value.warning)
            }
        }

    @Test
    fun turningTorOffStoresTheSettingAndClosesTheSheet() =
        runTest {
            val vm = vm()

            vm.state.value.turnOffButton
                .onClick()
            runCurrent()

            coVerify(exactly = 1) { torProvider.store(false) }
            verify(exactly = 0) { torProvider.turnOffForSession() }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    @Test
    fun aSheetThatIsGoneStillTurnsTorOff() =
        runTest {
            var isStored = false
            coEvery { torProvider.store(false) } coAnswers {
                delay(1.seconds)
                isStored = true
            }
            val vm = vm()
            val store = ViewModelStore().apply { put("vm", vm) }

            vm.state.value.turnOffButton
                .onClick()
            runCurrent()
            store.clear()
            advanceTimeBy(2.seconds)

            assertTrue(isStored)
        }

    @Test
    fun retryingReconnectsAndChecksTorAgain() =
        runTest {
            val vm = vm()

            vm.state.value.retryButton
                .onClick()
            runCurrent()

            verifyOrder {
                synchronizerProvider.resetSynchronizer()
                torFailureRepository.retry()
            }
            coVerify(exactly = 0) { torProvider.store(any()) }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    @Test
    fun aStartingTransactionClosesTheSheetAndDisablesItsActions() =
        runTest {
            val vm = vm()
            runCurrent()
            assertEquals(emptyList(), commands)

            inTransaction.value = true
            runCurrent()
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
            verify(exactly = 0) { torFailureRepository.onPromptDismissed() }

            vm.state.value.turnOffButton
                .onClick()
            vm.state.value.retryButton
                .onClick()
            runCurrent()

            coVerify(exactly = 0) { torProvider.store(any()) }
            verify(exactly = 0) { synchronizerProvider.resetSynchronizer() }
            verify(exactly = 0) { torFailureRepository.retry() }
        }

    @Test
    fun aMigrationSendClosesTheSheetAndDisablesItsActions() =
        runTest {
            val vm = vm()
            runCurrent()
            migrationSendRepository.hold(this)
            runCurrent()
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)

            vm.state.value.turnOffButton
                .onClick()
            runCurrent()
            coVerify(exactly = 0) { torProvider.store(any()) }
        }

    @Test
    fun aLockedAppIgnoresTheSheet() =
        runTest {
            val state = vm().state.value
            locked.value = true

            state.turnOffButton.onClick()
            state.retryButton.onClick()
            state.back.onBack()
            runCurrent()

            coVerify(exactly = 0) { torProvider.store(any()) }
            verify(exactly = 0) { synchronizerProvider.resetSynchronizer() }
            verify(exactly = 0) { torFailureRepository.retry() }
            verify(exactly = 0) { torFailureRepository.onPromptDismissed() }
        }

    @Test
    fun aTorThatRecoveredBeforeTheTapStaysOn() =
        runTest {
            for (state in listOf(TorCheckState.IDLE, TorCheckState.CHECKING)) {
                torState.value = state
                vm()
                    .state.value.turnOffButton
                    .onClick()
                runCurrent()
            }

            coVerify(exactly = 0) { torProvider.store(any()) }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back, NavigationCommand.Back), commands)
        }

    @Test
    fun backClosesOnlyTheSheetItself() =
        runTest {
            val vm = vm()

            vm.state.value.back
                .onBack()
            verify(exactly = 1) { torFailureRepository.onPromptDismissed() }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)

            onTop = HomeArgs::class
            vm.state.value.back
                .onBack()
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    private fun vm() =
        TorFailureVM(
            isTorEnabledStorageProvider = torProvider,
            synchronizerProvider = synchronizerProvider,
            torFailureRepository = torFailureRepository,
            getSendInProgress =
                GetSendInProgressUseCase(
                    automaticServerRepository = mockk { every { isTransactionInProgress } returns inTransaction },
                    migrationSendRepository = migrationSendRepository
                ),
            appAccessLockProvider = mockk { every { isLocked } returns locked },
            navigationRouter = navigationRouter,
            getPrivateConnectionInUse = mockk { every { observe() } returns isPrivateConnection },
        )
}
