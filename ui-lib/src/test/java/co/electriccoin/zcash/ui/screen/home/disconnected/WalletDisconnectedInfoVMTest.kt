package co.electriccoin.zcash.ui.screen.home.disconnected

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.usecase.IsTorEnabledUseCase
import co.electriccoin.zcash.ui.common.usecase.OptInExchangeRateAndTorUseCase
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.chooseserver.ChooseServerArgs
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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

/**
 * The disconnected help sheet (MOB-3042): No Internet Connection for an offline phone, Can't Reach the Server for an
 * online one, which offers another server and, while Tor is on, turning Tor off. It names the banner's problem.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletDisconnectedInfoVMTest {
    private val problem = MutableStateFlow<ConnectionProblem?>(ConnectionProblem.SERVER_UNREACHABLE)
    private val torEnabled = MutableStateFlow(false)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val optInExchangeRateAndTor = mockk<OptInExchangeRateAndTorUseCase>(relaxed = true)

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
            coVerify(exactly = 1) { optInExchangeRateAndTor(false) }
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

    private fun vm() =
        WalletDisconnectedInfoVM(
            walletConnectionStatusRepository =
                mockk<WalletConnectionStatusRepository> {
                    every { this@mockk.problem } returns this@WalletDisconnectedInfoVMTest.problem
                },
            isTorEnabledUseCase = mockk<IsTorEnabledUseCase> { every { observe() } returns torEnabled },
            navigationRouter = navigationRouter,
            optInExchangeRateAndTor = optInExchangeRateAndTor,
        )

    private fun TestScope.state(vm: WalletDisconnectedInfoVM): WalletDisconnectedInfoState {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return checkNotNull(vm.state.value)
    }
}
