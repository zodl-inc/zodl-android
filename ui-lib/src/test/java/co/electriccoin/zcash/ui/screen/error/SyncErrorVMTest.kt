package co.electriccoin.zcash.ui.screen.error

import co.electriccoin.zcash.ui.common.usecase.GetTorOffOfferUseCase
import co.electriccoin.zcash.ui.common.usecase.IsTorEnabledUseCase
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** MOB-3122: the error sheet offers to disable Tor only while that could help. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncErrorVMTest {
    private val torEnabled = MutableStateFlow(true)
    private val torOffOffer = MutableStateFlow(true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun anOnlinePhoneCanDisableTor() =
        runTest {
            val vm = vm()
            assertNull(vm.state.value.disableTor, "nothing is offered before the network is known")

            collect(vm)

            assertNotNull(vm.state.value.disableTor)
        }

    @Test
    fun anOfflinePhoneIsNotOfferedToDisableTor() =
        runTest {
            torOffOffer.value = false
            val vm = vm()
            collect(vm)

            assertNull(vm.state.value.disableTor)
        }

    @Test
    fun theOfferFollowsTheNetworkAndTheSetting() =
        runTest {
            val vm = vm()
            collect(vm)

            torOffOffer.value = false
            runCurrent()
            assertNull(vm.state.value.disableTor)

            torOffOffer.value = true
            runCurrent()
            assertNotNull(vm.state.value.disableTor)

            torEnabled.value = false
            runCurrent()
            assertNull(vm.state.value.disableTor)
        }

    private fun TestScope.collect(vm: SyncErrorVM) {
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
    }

    private fun vm() =
        SyncErrorVM(
            args = mockk(),
            navigationRouter = mockk(relaxed = true),
            sendEmailUseCase = mockk(),
            synchronizerProvider = mockk(relaxed = true),
            isTorEnabledUseCase = mockk<IsTorEnabledUseCase> { every { observe() } returns torEnabled },
            getTorOffOffer = mockk<GetTorOffOfferUseCase> { every { observe() } returns torOffOffer },
        )
}
