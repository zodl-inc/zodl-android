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

@OptIn(ExperimentalCoroutinesApi::class)
class TorSettingsVMTest {
    private val torEnabled = MutableStateFlow(true)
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
    fun theChoiceIsSaved() =
        runTest {
            state().onSaveClick(false)
            runCurrent()
            coVerify(exactly = 1) { optIn(false) }
        }

    private fun TestScope.state(): TorSettingsState {
        val vm =
            TorSettingsVM(
                isTorEnabledUseCase = mockk { every { observe() } returns torEnabled },
                navigationRouter = mockk(),
                optInExchangeRateAndTor = optIn,
            )
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return requireNotNull(vm.state.value)
    }
}
