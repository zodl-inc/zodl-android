package co.electriccoin.zcash.ui.screen.request.viewmodel

import cash.z.ecc.android.sdk.model.FiatCurrencyConversion
import co.electriccoin.zcash.ui.common.usecase.AccountIconFixtures
import co.electriccoin.zcash.ui.common.usecase.EditAccountFixtures
import co.electriccoin.zcash.ui.common.usecase.Zip321BuildUriUseCase
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressType
import co.electriccoin.zcash.ui.screen.request.model.AmountState
import co.electriccoin.zcash.ui.screen.request.model.OnAmount
import co.electriccoin.zcash.ui.screen.request.model.RequestCurrency
import co.electriccoin.zcash.ui.screen.request.model.RequestState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock

/** Digits typed in the currency are never read as ZEC, whenever the rate goes away. The rate is 50 a ZEC. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RequestVMPauseTest {
    private val rate =
        ExchangeRateState.Data(
            isLoading = false,
            currencyConversion = FiatCurrencyConversion(Clock.System.now(), priceOfZec = 50.0),
            onRefresh = {}
        )
    private val withoutRate = rate.copy(currencyConversion = null)
    private val exchangeRate = MutableStateFlow<ExchangeRateState>(rate)
    private val zip321 = mockk<Zip321BuildUriUseCase>(relaxed = true)
    private val states = mutableListOf<RequestState>()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aPauseTurnsTheTypedAmountIntoTheZecItWasWorth() =
        runTest {
            val vm = vm()
            typeInCurrency(vm)
            exchangeRate.value = ExchangeRateState.Paused

            assertEquals(RequestCurrency.ZEC, amount(vm).currency)
            assertEquals(0, BigDecimal("2.5").compareTo(BigDecimal(amount(vm).amount)))
            assertNoCurrencyWithoutARate()

            screen(vm).onDone()
            assertRequested("2.5", assertIs<RequestState.Memo>(vm.state.value).request.memoState.zecAmount)
        }

    @Test
    fun aPauseAfterTheRateIsGoneStillUsesTheLastOne() =
        runTest {
            val vm = vm()
            typeInCurrency(vm)
            exchangeRate.value = withoutRate
            exchangeRate.value = ExchangeRateState.Paused

            assertRequested("2.5", amount(vm).amount)
        }

    @Test
    fun aPauseWithoutAnyRateStartsFromAnEmptyZecAmount() =
        runTest {
            exchangeRate.value = withoutRate
            val vm = vm()
            vm.request.value =
                vm.request.value.copy(amountState = AmountState("125", RequestCurrency.FIAT, isValid = true))
            exchangeRate.value = ExchangeRateState.Paused

            assertEquals(AmountState("0", RequestCurrency.ZEC, isValid = null), amount(vm))
        }

    @Test
    fun typingGoesOnInZecAfterAPause() =
        runTest {
            val vm = vm()
            screen(vm).onSwitch(RequestCurrency.FIAT)
            exchangeRate.value = ExchangeRateState.Paused
            screen(vm).onAmount(OnAmount.Number(3))
            assertEquals(AmountState("3", RequestCurrency.ZEC, isValid = true), amount(vm))

            screen(vm).onDone()
            assertRequested("3", assertIs<RequestState.Memo>(vm.state.value).request.memoState.zecAmount)
        }

    /** The buttons of a screen drawn before the pause can still be tapped right after it. */
    @Test
    fun theSwitchOfAScreenFromBeforeThePauseDoesNothing() =
        runTest {
            val vm = vm()
            val before = screen(vm)
            exchangeRate.value = ExchangeRateState.Paused
            before.onSwitch(RequestCurrency.FIAT)

            assertEquals(RequestCurrency.ZEC, amount(vm).currency)
        }

    @Test
    fun withoutARateAnAmountInTheCurrencyNeitherGoesOnNorChanges() =
        runTest {
            for (type in listOf(ReceiveAddressType.Unified, ReceiveAddressType.Transparent)) {
                exchangeRate.value = rate
                val vm = vm(type)
                typeInCurrency(vm)
                exchangeRate.value = withoutRate
                screen(vm).onAmount(OnAmount.Number(9))
                screen(vm).onDone()

                assertEquals(AmountState("125", RequestCurrency.FIAT, isValid = true), amount(vm))
            }
            verify(exactly = 0) { zip321.invoke(any(), any(), any()) }
        }

    @Test
    fun withoutARateTheSwitchToZecTakesTheZecTheAmountWasWorth() =
        runTest {
            val vm = vm()
            typeInCurrency(vm)
            exchangeRate.value = withoutRate
            screen(vm).onSwitch(RequestCurrency.ZEC)
            assertEquals(RequestCurrency.ZEC, amount(vm).currency)
            assertRequested("2.5", amount(vm).amount)

            screen(vm).onAmount(OnAmount.Number(9))
            val typed = amount(vm)
            assertEquals(true, typed.isValid)
            assertRequested("2.5009", typed.amount)

            screen(vm).onDone()
            assertRequested("2.5009", assertIs<RequestState.Memo>(vm.state.value).request.memoState.zecAmount)
        }

    @Test
    fun withoutAnyRateTheSwitchToZecStartsFromAnEmptyAmount() =
        runTest {
            exchangeRate.value = withoutRate
            val vm = vm()
            vm.request.value =
                vm.request.value.copy(amountState = AmountState("125", RequestCurrency.FIAT, isValid = true))
            screen(vm).onSwitch(RequestCurrency.ZEC)

            assertEquals(AmountState("0", RequestCurrency.ZEC, isValid = null), amount(vm))
        }

    @Test
    fun withoutARateTheSwitchToTheCurrencyDoesNothing() =
        runTest {
            val vm = vm()
            screen(vm).onAmount(OnAmount.Number(3))
            exchangeRate.value = withoutRate
            screen(vm).onSwitch(RequestCurrency.FIAT)

            assertEquals(AmountState("3", RequestCurrency.ZEC, isValid = true), amount(vm))
        }

    @Test
    fun aPauseLeavesAnAmountThatIsAlreadyOnTheMemoStage() =
        runTest {
            val vm = vm()
            typeInCurrency(vm)
            screen(vm).onDone()
            val memo = assertIs<RequestState.Memo>(vm.state.value).request.memoState
            exchangeRate.value = ExchangeRateState.Paused

            assertEquals(memo, assertIs<RequestState.Memo>(vm.state.value).request.memoState)
            assertRequested("2.5", memo.zecAmount)
        }

    private fun screen(vm: RequestVM) = assertIs<RequestState.Amount>(vm.state.value)

    private fun amount(vm: RequestVM) = screen(vm).request.amountState

    private fun typeInCurrency(vm: RequestVM) {
        screen(vm).onSwitch(RequestCurrency.FIAT)
        for (digit in listOf(1, 2, 5)) screen(vm).onAmount(OnAmount.Number(digit))
        assertEquals(AmountState("125", RequestCurrency.FIAT, isValid = true), amount(vm))
    }

    private fun assertRequested(expected: String, actual: String) =
        assertEquals(0, BigDecimal(expected).compareTo(BigDecimal(actual)), actual)

    /** Not even for a moment, as the screen would show those digits as ZEC. */
    private fun assertNoCurrencyWithoutARate() =
        assertTrue(
            states.filterIsInstance<RequestState.Amount>().none {
                it.exchangeRateState !is ExchangeRateState.Data &&
                    it.request.amountState.currency == RequestCurrency.FIAT
            }
        )

    private fun TestScope.vm(type: ReceiveAddressType = ReceiveAddressType.Unified): RequestVM {
        val vm =
            RequestVM(
                addressTypeOrdinal = type.ordinal,
                application = RuntimeEnvironment.getApplication(),
                exchangeRateRepository = mockk { every { state } returns exchangeRate },
                getZcashCurrency = mockk(relaxed = true),
                zip321BuildUriUseCase = zip321,
                observeSelectedWalletAccount = mockk { every { require() } returns flowOf(EditAccountFixtures.zodl()) },
                navigationRouter = mockk(relaxed = true),
                shareQR = mockk(relaxed = true),
                observeAccountIcon = AccountIconFixtures.useCase(MutableStateFlow(emptyMap())),
                getTPQAddress = mockk(),
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { states += it } }
        return vm
    }
}
