package co.electriccoin.zcash.ui.screen.exchangerate

import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.exchangerate.optin.ExchangeRateOptInVM
import co.electriccoin.zcash.ui.screen.exchangerate.settings.ExchangeRateSettingsVM
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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

/** What the settings and the opt-in screen say about where currency conversion works. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExchangeRateInfoVMTest {
    private val saved = MutableStateFlow<Boolean?>(true)
    private val allowed = MutableStateFlow(true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun settingsFollowAPauseWhileTheyAreOpen() =
        runTest {
            val vm = settingsVM()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            assertEquals(WORKS, assertNotNull(vm.state.value).info)

            allowed.value = false
            assertEquals(PAUSED, assertNotNull(vm.state.value).info)

            allowed.value = true
            assertEquals(WORKS, assertNotNull(vm.state.value).info)
        }

    @Test
    fun settingsGoByTheSavedChoiceNotByTheSelectedOne() =
        runTest {
            allowed.value = false
            saved.value = false
            val vm = settingsVM()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

            assertNotNull(vm.state.value).isOptedIn.onClick()
            assertEquals(true, assertNotNull(vm.state.value).isOptedIn.isChecked)
            assertEquals(WORKS, assertNotNull(vm.state.value).info)

            saved.value = true
            assertNotNull(vm.state.value).isOptedOut.onClick()
            assertEquals(PAUSED, assertNotNull(vm.state.value).info)
        }

    @Test
    fun theOptInSaysWhereItWorksOnlyWhileItWouldNot() =
        runTest {
            val vm =
                ExchangeRateOptInVM(
                    optInExchangeRate = mockk(),
                    navigationRouter = mockk(),
                    preferredFiatProvider = mockk { coEvery { get() } returns null },
                    navigateToSelectFiatCurrency = mockk(),
                    isCurrencyConversionAllowedProvider = mockk { every { observe() } returns allowed },
                )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            assertNull(assertNotNull(vm.state.value).info)

            allowed.value = false
            assertEquals(WORKS, assertNotNull(vm.state.value).info)
        }

    private fun settingsVM() =
        ExchangeRateSettingsVM(
            isCurrencyConversionAllowedProvider = mockk { every { observe() } returns allowed },
            navigationRouter = mockk(),
            optInExchangeRate = mockk(),
            isExchangeRateEnabledStorageProvider =
                mockk {
                    every { observe() } returns saved
                    coEvery { get() } answers { saved.value }
                },
            preferredFiatProvider = mockk { coEvery { get() } returns null },
            navigateToSelectFiatCurrency = mockk(),
        )

    private companion object {
        val WORKS = stringRes(R.string.currencyConversion_infoWorks)
        val PAUSED = stringRes(R.string.currencyConversion_infoPaused)
    }
}
