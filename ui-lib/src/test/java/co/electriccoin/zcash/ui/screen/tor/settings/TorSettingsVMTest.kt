package co.electriccoin.zcash.ui.screen.tor.settings

import co.electriccoin.zcash.ui.common.usecase.OptInExchangeRateAndTorUseCase
import io.mockk.coVerify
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** MOB-1934: Save is there for a changed choice, and for either choice while Tor is off only for the session. */
@OptIn(ExperimentalCoroutinesApi::class)
class TorSettingsVMTest {
    private val torEnabled = MutableStateFlow<Boolean?>(true)
    private val isOffForSession = MutableStateFlow(false)
    private val optIn = mockk<OptInExchangeRateAndTorUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun onlyAChangeCanBeSaved() =
        runTest {
            for (isEnabled in listOf(true, false)) {
                torEnabled.value = isEnabled
                val state = state()

                assertFalse(state.canSave(isOptInSelected = isEnabled))
                assertTrue(state.canSave(isOptInSelected = !isEnabled))
            }
        }

    @Test
    fun eitherChoiceCanBeSavedWhileTorIsOffForTheSession() =
        runTest {
            torEnabled.value = false
            isOffForSession.value = true
            val state = state()

            assertTrue(state.isOptedIn, "the saved setting is preselected")
            assertTrue(state.canSave(isOptInSelected = false))
            assertTrue(state.canSave(isOptInSelected = true))

            state.onSaveClick(true)
            runCurrent()
            coVerify(exactly = 1) { optIn(true) }
            state.onSaveClick(false)
            runCurrent()
            coVerify(exactly = 1) { optIn(false) }
        }

    private fun TestScope.state(): TorSettingsState {
        val vm =
            TorSettingsVM(
                isTorEnabledStorageProvider =
                    mockk {
                        every { observe() } returns torEnabled
                        every { observeIsOffForSession() } returns isOffForSession
                    },
                navigationRouter = mockk(),
                optInExchangeRateAndTor = optIn,
            )
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return requireNotNull(vm.state.value)
    }
}
