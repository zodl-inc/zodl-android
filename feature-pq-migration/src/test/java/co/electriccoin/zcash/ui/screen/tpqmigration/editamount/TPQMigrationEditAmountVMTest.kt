package co.electriccoin.zcash.ui.screen.tpqmigration.editamount

import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.FiatCurrencyConversion
import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.TEST_MIN_MOVABLE
import co.electriccoin.zcash.ui.common.migration.MigrationNavigator
import co.electriccoin.zcash.ui.common.minMovableFrom
import co.electriccoin.zcash.ui.common.minMovableRefusing
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepositoryImpl
import co.electriccoin.zcash.ui.common.spendablePoolsOf
import co.electriccoin.zcash.ui.common.testPools
import co.electriccoin.zcash.ui.common.usecase.GetSpendableBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQMinMovableUseCase
import co.electriccoin.zcash.ui.common.usecase.TPQMovePrice
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.NumberTextFieldInnerState
import co.electriccoin.zcash.ui.design.util.TickerLocation
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class TPQMigrationEditAmountVMTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val repository = TPQMigrationSelectionRepositoryImpl()
    private val migrationNavigator = mockk<MigrationNavigator>(relaxed = true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun rate(price: Double?) =
        mockk<ExchangeRateRepository> {
            every { state } returns
                MutableStateFlow<ExchangeRateState>(
                    if (price == null) {
                        ExchangeRateState.OptedOut
                    } else {
                        ExchangeRateState.Data(
                            isLoading = false,
                            currencyConversion = FiatCurrencyConversion(Clock.System.now(), price),
                            onRefresh = {}
                        )
                    }
                )
        }

    private fun swapAsset(price: Double): SwapAsset {
        val asset = mockk<SwapAsset>(relaxed = true)
        every { asset.usdPrice } returns BigDecimal(price)
        return asset
    }

    private fun swap(usdPrice: Double?) =
        mockk<SwapRepository>(relaxed = true) {
            every { assets } returns MutableStateFlow(SwapAssetsData(zecAsset = usdPrice?.let(::swapAsset)))
        }

    /**
     * Default fake balances: Orchard 3.1 ZEC, Sapling 2.813 ZEC, Ironwood 0. [price] is the currency conversion
     * setting; [swapPrice] is the swap catalog (the Pay screen's source), which wins when present.
     */
    private fun TestScope.vm(
        sdk: GetSpendableBalancePoolsUseCase = spendablePoolsOf(),
        price: Double? = 250.0,
        swapPrice: Double? = null,
        minMovable: Flow<Zatoshi> = MutableStateFlow(TEST_MIN_MOVABLE),
        getTPQMinMovable: GetTPQMinMovableUseCase = minMovableFrom(minMovable),
        exchangeRateRepository: ExchangeRateRepository = rate(price)
    ): TPQMigrationEditAmountVM {
        val vm =
            TPQMigrationEditAmountVM(
                router,
                repository,
                sdk,
                exchangeRateRepository,
                swap(swapPrice),
                migrationNavigator,
                getTPQMinMovable
            )
        backgroundScope.launch { vm.state.collect() }
        return vm
    }

    private fun TPQMigrationEditAmountVM.current() = assertNotNull(state.value)

    private fun TPQMigrationEditAmountVM.pool() = assertNotNull(current().pool)

    private fun TPQMigrationEditAmountVM.warning() = assertNotNull(current().warning)

    private fun zec(value: String) = NumberTextFieldInnerState.fromAmount(BigDecimal(value))

    private fun balances(
        orchard: Long = 0,
        sapling: Long = 0,
        ironwood: Long = 0
    ) = spendablePoolsOf(testPools(transparent = 0L, orchard = orchard, sapling = sapling, ironwood = ironwood))

    @Test
    fun chipsAppearOnlyForPoolsWithFundsAndZeroPoolsAreNotShown() =
        runTest(UnconfinedTestDispatcher()) {
            val state = vm().current()

            assertEquals(2, state.pools.size)
            assertTrue(state.pools[0].isSelected)
            assertFalse(state.pools[1].isSelected)
        }

    @Test
    fun aSinglePoolHasNoChips() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))

            assertTrue(vm.current().pools.isEmpty())
            assertNotNull(vm.current().pool)
        }

    @Test
    fun selectingAChipSwitchesTheEditedPool() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            vm
                .current()
                .pools[1]
                .chip
                .onClick()

            assertTrue(vm.current().pools[1].isSelected)
            assertEquals(281_300_000L, vm.pool().maxChip.let { 281_300_000L })
        }

    @Test
    fun typingZecFillsTheFiatFieldAndTypingFiatFillsZec() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            vm.pool().zecField.onValueChange(zec("1"))
            assertEquals(
                0,
                BigDecimal("250.00").compareTo(
                    vm
                        .pool()
                        .fiatField
                        .innerState.amount
                )
            )

            vm.pool().fiatField.onValueChange(zec("125"))
            assertEquals(
                0,
                BigDecimal("0.5").compareTo(
                    vm
                        .pool()
                        .zecField.innerState.amount
                )
            )
        }

    @Test
    fun theFiatFieldIsShownWithoutAnyPriceButEmptyAndDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val pool = vm(price = null, swapPrice = null).pool()

            assertFalse(pool.fiatField.isEnabled)
            assertNull(pool.fiatField.innerState.amount)
        }

    @Test
    fun aPauseOfCurrencyConversionDropsTheFiatTextAndKeepsTheAmount() =
        runTest(UnconfinedTestDispatcher()) {
            val exchangeRate = MutableStateFlow(rate(250.0).state.value)
            val vm = vm(exchangeRateRepository = mockk { every { state } returns exchangeRate })
            vm.pool().fiatField.onValueChange(zec("125"))

            exchangeRate.value = ExchangeRateState.Paused

            val pool = vm.pool()
            assertFalse(pool.fiatField.isEnabled)
            assertNull(pool.fiatField.innerState.amount)
            assertEquals(0, BigDecimal("0.5").compareTo(pool.zecField.innerState.amount))

            pool.zecField.onValueChange(zec("1"))
            exchangeRate.value = rate(250.0).state.value
            val resumed = vm.pool().fiatField.innerState
            assertEquals(0, BigDecimal("250").compareTo(resumed.amount), "not the 125 from before the pause")
        }

    @Test
    fun theFiatFieldUsesTheSwapUsdPriceWithoutCurrencyConversion() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(price = null, swapPrice = 40.0)

            vm.pool().zecField.onValueChange(zec("0.5"))

            assertTrue(vm.pool().fiatField.isEnabled)
            assertEquals(
                0,
                BigDecimal("20.00").compareTo(
                    vm
                        .pool()
                        .fiatField.innerState.amount
                )
            )
        }

    @Test
    fun theSwapPriceWinsOverTheCurrencyConversionPrice() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(price = 250.0, swapPrice = 40.0)

            vm.pool().zecField.onValueChange(zec("1"))

            assertEquals(
                0,
                BigDecimal("40.00").compareTo(
                    vm
                        .pool()
                        .fiatField.innerState.amount
                )
            )
        }

    @Test
    fun withoutASwapPriceTheCurrencyConversionPriceIsUsed() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(price = 250.0, swapPrice = null)

            vm.pool().zecField.onValueChange(zec("1"))

            assertEquals(
                0,
                BigDecimal("250.00").compareTo(
                    vm
                        .pool()
                        .fiatField.innerState.amount
                )
            )
        }

    @Test
    fun amountAboveTheSpendableBalanceIsAnErrorAndDisablesDone() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            vm.pool().zecField.onValueChange(zec("3.2"))

            assertTrue(vm.pool().isError)
            assertTrue(vm.pool().zecField.isError)
            assertFalse(vm.current().doneButton.isEnabled)

            vm.pool().maxChip.onClick()
            assertFalse(vm.pool().isError)
            assertTrue(vm.current().doneButton.isEnabled)
        }

    @Test
    fun aBalanceWithSevenDecimalsOpensTheCardWithoutAnError() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(sdk = balances(orchard = 397_221_380L))

            val field = vm.pool().zecField.innerState
            assertEquals(0, BigDecimal("3.9722138").compareTo(field.amount))
            assertFalse(vm.pool().isError)
            assertFalse(vm.pool().zecField.isError)
            assertTrue(vm.current().doneButton.isEnabled)

            vm.pool().maxChip.onClick()
            assertEquals(
                0,
                BigDecimal("3.9722138").compareTo(
                    vm
                        .pool()
                        .zecField.innerState.amount
                )
            )
            assertFalse(vm.pool().isError)
        }

    @Test
    fun clearingThePoolCheckboxMovesNothingFromIt() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            vm.pool().onIncludedClick()

            assertFalse(vm.pool().isIncluded)
            assertFalse(vm.pool().zecField.isEnabled)
            assertTrue(vm.current().useFullBalanceButton != null)

            vm.current().doneButton.onClick()
            assertEquals(Zatoshi(0L), repository.selection.value.customAmounts[TransactionPool.ORCHARD])
        }

    @Test
    fun tickingAClearedPoolRestoresItsWholeBalance() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            vm.pool().onIncludedClick()

            vm.pool().onIncludedClick()

            assertTrue(vm.pool().isIncluded)
            assertNull(vm.current().useFullBalanceButton)
        }

    @Test
    fun useFullBalanceAppearsWhileMovingLessAndResetsEverything() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            assertNull(vm.current().useFullBalanceButton)

            vm.pool().zecField.onValueChange(zec("1"))
            val button = assertNotNull(vm.current().useFullBalanceButton)
            button.onClick()

            assertNull(vm.current().useFullBalanceButton)
            assertEquals(
                0,
                BigDecimal("3.1").compareTo(
                    vm
                        .pool()
                        .zecField.innerState.amount
                )
            )
        }

    @Test
    fun everyPoolHasItsOwnWarning() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L, sapling = 281_300_000L, ironwood = 10_000_000L))

            assertEquals(stringRes(R.string.pqMigration_editAmount_orchardWarning), vm.warning().text)
            vm
                .current()
                .pools[1]
                .chip
                .onClick()
            assertEquals(stringRes(R.string.pqMigration_editAmount_saplingWarning), vm.warning().text)
            assertNull(vm.warning().button)
            vm
                .current()
                .pools[2]
                .chip
                .onClick()
            assertEquals(stringRes(R.string.pqMigration_editAmount_ironwoodNote), vm.warning().text)
            assertNull(vm.warning().button)
        }

    @Test
    fun openingTheDrawerRefreshesTheSwapCatalogOnceAndClosingItStopsTheRefresh() =
        runTest(UnconfinedTestDispatcher()) {
            var isCancelled = false
            val swap = swap(usdPrice = null)
            coEvery { swap.requestRefreshAssetsOnce() } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    isCancelled = true
                }
            }
            val vm =
                TPQMigrationEditAmountVM(
                    router,
                    repository,
                    spendablePoolsOf(),
                    rate(250.0),
                    swap,
                    migrationNavigator,
                    minMovableFrom(MutableStateFlow(TEST_MIN_MOVABLE))
                )

            coVerify(exactly = 1) { swap.requestRefreshAssetsOnce() }
            verify(exactly = 0) { swap.requestRefreshAssets() }

            vm.viewModelScope.cancel()

            assertTrue(isCancelled)
        }

    @Test
    fun aSinglePoolCardIsCalledShieldedAndNamesThePoolNextToTheSpendableAmount() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))

            assertEquals(stringRes(R.string.pqMigration_selectFunds_shielded), vm.pool().name)
            assertEquals(
                stringRes(
                    R.string.pqMigration_editAmount_spendableIn,
                    stringRes(Zatoshi(310_000_000L)),
                    stringRes(R.string.balance_breakdown_pool_orchard)
                ),
                vm.pool().spendable
            )
        }

    /** The total counts 1 ZEC from Orchard (the last valid amount) and the whole 2.813 ZEC of Sapling. */
    @Test
    fun anAmountAboveTheBalanceIsAnErrorAndTheTotalKeepsTheLastValidAmount() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            vm.pool().zecField.onValueChange(zec("1"))

            vm.pool().zecField.onValueChange(zec("4"))

            assertTrue(vm.pool().isError)
            assertNotNull(vm.pool().zecField.explicitError)
            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(
                stringRes(
                    R.string.pqMigration_editAmount_moving,
                    stringRes(Zatoshi(381_300_000L), TickerLocation.HIDDEN),
                    stringRes(Zatoshi(591_300_000L))
                ),
                vm.current().moving
            )
        }

    @Test
    fun doneStoresOnlyThePoolsThatMoveLessThanTheirBalance() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            vm.pool().zecField.onValueChange(zec("1"))
            vm
                .current()
                .pools[1]
                .chip
                .onClick()
            vm.pool().zecField.onValueChange(zec("2.813"))

            vm.current().doneButton.onClick()

            assertEquals(
                mapOf(TransactionPool.ORCHARD to Zatoshi(100_000_000L)),
                repository.selection.value.customAmounts
            )
            verify(exactly = 1) { router.back() }
        }

    @Test
    fun backDiscardsTheDraft() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            vm.pool().zecField.onValueChange(zec("1"))

            vm.current().back.onBack()

            assertEquals(emptyMap(), repository.selection.value.customAmounts)
            verify(exactly = 1) { router.back() }
        }

    @Test
    fun useFullBalanceAlsoClearsAnAmountSavedEarlier() =
        runTest(UnconfinedTestDispatcher()) {
            val first = vm()
            first.pool().zecField.onValueChange(zec("1"))
            first.current().doneButton.onClick()
            assertEquals(Zatoshi(100_000_000L), repository.selection.value.customAmounts[TransactionPool.ORCHARD])

            val reopened = vm()
            val button = assertNotNull(reopened.current().useFullBalanceButton)
            button.onClick()

            assertNull(reopened.current().useFullBalanceButton)
            assertEquals(
                0,
                BigDecimal("3.1").compareTo(
                    reopened
                        .pool()
                        .zecField.innerState.amount
                )
            )
        }

    @Test
    fun anEmptyAmountOnATickedPoolDisablesDoneInsteadOfMovingZero() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            vm.pool().zecField.onValueChange(NumberTextFieldInnerState())

            assertFalse(vm.current().doneButton.isEnabled)
        }

    private fun minimumOf(min: Zatoshi) = stringRes(R.string.pqMigration_editAmount_minimum, stringRes(min))

    @Test
    fun aShieldedAmountBelowTheMinimumDisablesDoneAndSaysTheMinimum() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))

            vm.pool().zecField.onValueChange(zec("0.00054999"))

            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(minimumOf(TEST_MIN_MOVABLE), vm.current().minimumError)
            assertNotNull(vm.pool().zecField.explicitError)
        }

    @Test
    fun aShieldedAmountAtTheMinimumCanBeDone() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))

            vm.pool().zecField.onValueChange(zec("0.00055"))

            assertTrue(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
            assertNull(vm.pool().zecField.explicitError)
        }

    @Test
    fun theMinimumIsCheckedWithoutTheTransparentBalance() =
        runTest(UnconfinedTestDispatcher()) {
            val vm =
                vm(spendablePoolsOf(testPools(transparent = 100_000_000L, orchard = 310_000_000L, sapling = 0L)))

            vm.pool().zecField.onValueChange(zec("0.0001"))

            assertFalse(vm.current().doneButton.isEnabled)
            assertNotNull(vm.current().minimumError)
        }

    @Test
    fun theMinimumAddsUpTheShieldedPools() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()

            vm.pool().zecField.onValueChange(zec("0.0003"))
            vm
                .current()
                .pools[1]
                .chip
                .onClick()
            vm.pool().zecField.onValueChange(zec("0.0003"))

            assertTrue(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
        }

    @Test
    fun theMinimumFollowsTheCurrentThreshold() =
        runTest(UnconfinedTestDispatcher()) {
            val minMovable = MutableStateFlow(TEST_MIN_MOVABLE)
            val vm = vm(balances(orchard = 310_000_000L), minMovable = minMovable)
            vm.pool().zecField.onValueChange(zec("0.0006"))
            assertTrue(vm.current().doneButton.isEnabled)

            val raised = Zatoshi(70_000L)
            minMovable.value = raised

            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(minimumOf(raised), vm.current().minimumError)
        }

    @Test
    fun theFullShieldedBalanceShowsNoMinimum() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(vm().current().minimumError)
        }

    @Test
    fun anAmountAboveTheBalanceShowsItsOwnErrorInsteadOfTheMinimum() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))
            vm.pool().zecField.onValueChange(zec("0.0001"))

            vm.pool().zecField.onValueChange(zec("5"))

            assertTrue(vm.pool().isError)
            assertFalse(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
        }

    @Test
    fun anEmptyAmountShowsNoMinimum() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))
            vm.pool().zecField.onValueChange(zec("0.0001"))

            vm.pool().zecField.onValueChange(NumberTextFieldInnerState())

            assertFalse(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
        }

    @Test
    fun aTickedPoolTypedDownToZeroShowsTheThresholdAndKeepsDoneDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val getTPQMinMovable = minMovableFrom(MutableStateFlow(TEST_MIN_MOVABLE))
            val vm = vm(balances(orchard = 310_000_000L), getTPQMinMovable = getTPQMinMovable)

            vm.pool().zecField.onValueChange(zec("0"))

            assertTrue(vm.pool().isIncluded)
            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(minimumOf(TEST_MIN_MOVABLE), vm.current().minimumError)
            verify(exactly = 0) { getTPQMinMovable.observePrice(emptyMap()) }
        }

    @Test
    fun noTickedPoolShowsNoMinimumAndKeepsDoneDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(balances(orchard = 310_000_000L))

            vm.pool().onIncludedClick()

            assertFalse(vm.pool().isIncluded)
            assertFalse(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
        }

    @Test
    fun oneTickedPoolBelowTheMinimumStillShowsIt() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            vm.pool().onIncludedClick()
            vm
                .current()
                .pools[1]
                .chip
                .onClick()

            vm.pool().zecField.onValueChange(zec("0.0001"))

            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(minimumOf(TEST_MIN_MOVABLE), vm.current().minimumError)
        }

    @Test
    fun anInvalidAmountBehindAnotherChipDoesNotHideTheMinimum() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            vm.pool().zecField.onValueChange(zec("0.0001"))
            vm.pool().zecField.onValueChange(zec("5"))
            assertTrue(vm.pool().isError)

            vm
                .current()
                .pools[1]
                .chip
                .onClick()
            vm.pool().zecField.onValueChange(zec("0.0001"))

            assertFalse(vm.pool().isError)
            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(minimumOf(TEST_MIN_MOVABLE), vm.current().minimumError)
        }

    @Test
    fun theMinimumIsAskedForExactlyTheShieldedAmountsBeingMoved() =
        runTest(UnconfinedTestDispatcher()) {
            val getTPQMinMovable = minMovableFrom(MutableStateFlow(TEST_MIN_MOVABLE))
            val vm = vm(getTPQMinMovable = getTPQMinMovable)

            vm.pool().zecField.onValueChange(zec("0.001"))

            verify {
                getTPQMinMovable.observePrice(
                    mapOf(
                        TransactionPool.ORCHARD to TPQDraw.Amount(Zatoshi(100_000L)),
                        TransactionPool.SAPLING to TPQDraw.All
                    )
                )
            }
        }

    @Test
    fun theMinimumComesFromTheMoveFeeOfTheAmounts() =
        runTest(UnconfinedTestDispatcher()) {
            val minimum = Zatoshi(60_000L)
            val vm =
                vm(
                    balances(orchard = 310_000_000L),
                    getTPQMinMovable = minMovableFrom(MutableStateFlow(TEST_MIN_MOVABLE)) { MutableStateFlow(minimum) }
                )

            vm.pool().zecField.onValueChange(zec("0.00055"))
            assertFalse(vm.current().doneButton.isEnabled)
            assertEquals(minimumOf(minimum), vm.current().minimumError)

            vm.pool().zecField.onValueChange(zec("0.0006"))
            assertTrue(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
        }

    @Test
    fun anAmountTheSdkRefusesAsTooLargeShowsTheMessageAndKeepsDoneDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val vm =
                vm(
                    balances(orchard = 310_000_000L),
                    getTPQMinMovable =
                        minMovableRefusing(TEST_MIN_MOVABLE) { it[TransactionPool.ORCHARD] == TPQDraw.All }
                )

            assertEquals(stringRes(R.string.pqMigration_editAmount_tooLarge), vm.current().tooLargeError)
            assertFalse(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)

            vm.pool().zecField.onValueChange(zec("0.0006"))

            assertNull(vm.current().tooLargeError)
            assertTrue(vm.current().doneButton.isEnabled)
        }

    @Test
    fun aMoveTheSdkCannotPriceKeepsDoneDisabledWithoutAMinimum() =
        runTest(UnconfinedTestDispatcher()) {
            val vm =
                vm(
                    balances(orchard = 310_000_000L),
                    getTPQMinMovable = minMovableFrom(MutableStateFlow(TEST_MIN_MOVABLE)) { MutableStateFlow(null) }
                )

            assertFalse(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)
        }

    @Test
    fun doneWaitsForTheMinimumOfTheNewAmounts() =
        runTest(UnconfinedTestDispatcher()) {
            val pending = MutableSharedFlow<Zatoshi?>()
            val getTPQMinMovable =
                mockk<GetTPQMinMovableUseCase> {
                    every { observePrice(any()) } answers {
                        if (firstArg<Map<TransactionPool, TPQDraw>>()[TransactionPool.ORCHARD] == TPQDraw.All) {
                            flowOf(TPQMovePrice.Minimum(TEST_MIN_MOVABLE))
                        } else {
                            pending.map { it?.let(TPQMovePrice::Minimum) ?: TPQMovePrice.Unpriced }
                        }
                    }
                }
            val vm = vm(balances(orchard = 310_000_000L), getTPQMinMovable = getTPQMinMovable)
            assertTrue(vm.current().doneButton.isEnabled)

            vm.pool().zecField.onValueChange(zec("0.0006"))
            assertFalse(vm.current().doneButton.isEnabled)
            assertNull(vm.current().minimumError)

            pending.emit(TEST_MIN_MOVABLE)
            assertTrue(vm.current().doneButton.isEnabled)
        }
}
