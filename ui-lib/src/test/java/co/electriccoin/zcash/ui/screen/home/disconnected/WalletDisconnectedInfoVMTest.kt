package co.electriccoin.zcash.ui.screen.home.disconnected

import androidx.lifecycle.ViewModelStore
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.usecase.GetSendInProgressUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTorOffOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.IsTorEnabledUseCase
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.chooseserver.ChooseServerArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The disconnected help sheet (MOB-3042): No Internet Connection for an offline phone, Can't Reach the Server for an
 * online one, which offers another server and, while Tor is on, turning Tor off for good. It names the
 * banner's problem.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletDisconnectedInfoVMTest {
    private val problem = MutableStateFlow<ConnectionProblem?>(ConnectionProblem.SERVER_UNREACHABLE)
    private val torEnabled = MutableStateFlow(false)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { WalletDisconnectedInfo::class }
    private val sendInProgress = MutableStateFlow(false)
    private val network = MutableStateFlow(NetworkState.ONLINE)
    private val torProvider = mockk<IsTorEnabledStorageProvider>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun anOfflinePhoneGetsTheOfflineHelp() =
        runTest {
            problem.value = ConnectionProblem.OFFLINE
            torEnabled.value = true
            val state = state(vm())

            assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), state.title)
            assertEquals(stringRes(R.string.smartBanner_help_diconnected_info), state.message)
            assertNull(state.torMessage, "Tor is no help to a phone with no internet")
            assertNull(state.secondaryButton)
            assertEquals(stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok), state.primaryButton.text)
        }

    @Test
    fun anOnlinePhoneWithoutTorGetsCanNotReachTheServer() =
        runTest {
            val state = state(vm())

            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), state.title)
            assertEquals(stringRes(R.string.smartBanner_help_serverUnreachable_info), state.message)
            assertNull(state.torMessage)
            assertEquals(stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok), state.primaryButton.text)
            assertEquals(stringRes(R.string.sync_error_switch_server), assertNotNull(state.secondaryButton).text)
        }

    @Test
    fun withTorOnTheSheetOffersToTurnItOffAndDoesSo() =
        runTest {
            torEnabled.value = true
            val state = state(vm())

            assertEquals(stringRes(R.string.smartBanner_help_serverUnreachable_tor), state.torMessage)
            assertEquals(stringRes(R.string.smartBanner_help_serverUnreachable_turnOffTor), state.primaryButton.text)

            state.primaryButton.onClick()
            coVerify(exactly = 1) { torProvider.store(false) }
            assertEquals(listOf<NavigationCommand>(NavigationCommand.Back), commands)
        }

    @Test
    fun aSheetThatIsGoneStillTurnsTorOff() =
        runTest {
            torEnabled.value = true
            val gate = CompletableDeferred<Unit>()
            var isStored = false
            coEvery { torProvider.store(false) } coAnswers {
                gate.await()
                isStored = true
            }
            val vm = vm()
            val store = ViewModelStore().apply { put("vm", vm) }

            state(vm).primaryButton.onClick()
            store.clear()
            gate.complete(Unit)

            assertTrue(isStored)
        }

    @Test
    fun torIsNotOfferedToBeTurnedOffDuringASend() =
        runTest {
            torEnabled.value = true
            sendInProgress.value = true
            val vm = vm()
            val sending = state(vm)

            assertNull(sending.torMessage)
            assertEquals(stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok), sending.primaryButton.text)

            sendInProgress.value = false
            assertEquals(stringRes(R.string.smartBanner_help_serverUnreachable_tor), state(vm).torMessage)
        }

    @Test
    fun torIsNotOfferedToBeTurnedOffOnAnUnvalidatedNetwork() =
        runTest {
            torEnabled.value = true
            val vm = vm()
            val turnOffButton = state(vm).primaryButton
            assertEquals(stringRes(R.string.smartBanner_help_serverUnreachable_turnOffTor), turnOffButton.text)

            network.value = NetworkState.UNCONFIRMED
            assertNull(state(vm).torMessage)
            assertEquals(
                stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok),
                state(vm).primaryButton.text
            )

            turnOffButton.onClick()
            coVerify(exactly = 0) { torProvider.store(any()) }
            assertEquals(emptyList(), commands)
        }

    @Test
    fun aSendThatBeginsRightBeforeTheTapKeepsTorOn() =
        runTest {
            torEnabled.value = true
            val turnOffButton = state(vm()).primaryButton
            assertEquals(stringRes(R.string.smartBanner_help_serverUnreachable_turnOffTor), turnOffButton.text)

            sendInProgress.value = true
            turnOffButton.onClick()

            coVerify(exactly = 0) { torProvider.store(any()) }
            assertEquals(emptyList(), commands)
        }

    @Test
    fun switchServerOpensTheServerList() =
        runTest {
            assertNotNull(state(vm()).secondaryButton).onClick()

            verify { navigationRouter.forward(ChooseServerArgs) }
        }

    @Test
    fun theSheetFollowsTheProblem() =
        runTest {
            val vm = vm()
            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), state(vm).title)

            problem.value = ConnectionProblem.OFFLINE
            assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), state(vm).title)
        }

    @Test
    fun theSheetKeepsItsProblemOnceItClears() =
        runTest {
            problem.value = ConnectionProblem.OFFLINE
            val vm = vm()
            assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), state(vm).title)

            problem.value = null
            assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), state(vm).title)
            verify(exactly = 0) { navigationRouter.back() }
        }

    @Test
    fun theSheetAndTheBannerShareTheTitle() =
        runTest {
            for (next in ConnectionProblem.entries) {
                problem.value = next
                assertEquals(WalletDisconnectedMessageState.create(next) {}.title, state(vm()).title, "$next")
            }
        }

    @Test
    fun theBannerNamesTheProblem() {
        val offline = WalletDisconnectedMessageState.create(ConnectionProblem.OFFLINE) {}
        assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), offline.title)
        assertEquals(stringRes(R.string.smartBanner_content_disconnected_info), offline.subtitle)

        val unreachable = WalletDisconnectedMessageState.create(ConnectionProblem.SERVER_UNREACHABLE) {}
        assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), unreachable.title)
        assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_info), unreachable.subtitle)
    }

    @Test
    fun aProblemThatClearedBeforeTheSheetOpenedShowsTheTappedVariant() =
        runTest {
            problem.value = null

            val offline = vm(isOffline = true)
            assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), offline.state.value.title)
            assertEquals(stringRes(R.string.smartBanner_content_disconnected_title), state(offline).title)

            val unreachable = vm(isOffline = false)
            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), unreachable.state.value.title)
            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), state(unreachable).title)
        }

    @Test
    fun aTappedVariantGivesWayToTheCurrentProblem() =
        runTest {
            problem.value = null
            val vm = vm(isOffline = true)
            problem.value = ConnectionProblem.SERVER_UNREACHABLE

            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), state(vm).title)
        }

    @Test
    fun theSheetHasAStateBeforeTheTorSettingIsRead() =
        runTest {
            val vm = vm(isOffline = false, tor = emptyFlow())

            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), state(vm).title)
        }

    @Test
    fun theSheetHasAStateBeforeItIsKnownWhetherASendIsInProgress() =
        runTest {
            torEnabled.value = true
            val state = state(vm(sending = emptyFlow()))

            assertEquals(stringRes(R.string.smartBanner_content_serverUnreachable_title), state.title)
            assertNull(state.torMessage)
        }

    private fun vm(
        isOffline: Boolean = problem.value == ConnectionProblem.OFFLINE,
        tor: Flow<Boolean> = torEnabled,
        sending: Flow<Boolean> = sendInProgress
    ) =
        WalletDisconnectedInfoVM(
            args = WalletDisconnectedInfo(isOffline),
            walletConnectionStatusRepository =
                mockk<WalletConnectionStatusRepository> {
                    every { this@mockk.problem } returns this@WalletDisconnectedInfoVMTest.problem
                },
            isTorEnabledUseCase = mockk<IsTorEnabledUseCase> { every { observe() } returns tor },
            navigationRouter = navigationRouter,
            isTorEnabledStorageProvider = torProvider,
            getSendInProgress =
                mockk<GetSendInProgressUseCase> {
                    every { observe() } returns sending
                    coEvery { this@mockk.invoke() } answers { sendInProgress.value }
                },
            getTorOffOffer = GetTorOffOfferUseCase(mockk { every { observeNetworkState() } returns network }),
        )

    private fun TestScope.state(vm: WalletDisconnectedInfoVM): WalletDisconnectedInfoState {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm.state.value
    }
}
