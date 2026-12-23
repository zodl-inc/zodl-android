package co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds

import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.TEST_MIN_MOVABLE
import co.electriccoin.zcash.ui.common.minMovableFrom
import co.electriccoin.zcash.ui.common.minMovableOf
import co.electriccoin.zcash.ui.common.minMovableRefusing
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TPQSelection
import co.electriccoin.zcash.ui.common.spendablePoolsOf
import co.electriccoin.zcash.ui.common.testPools
import co.electriccoin.zcash.ui.common.usecase.CreateTPQMigrationProposalUseCase
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.tpqmigration.editamount.TPQMigrationEditAmountArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.help.TPQMigrationHelpArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TPQMigrationSelectFundsVMTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val repository = TPQMigrationSelectionRepositoryImpl()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private val createProposal = mockk<CreateTPQMigrationProposalUseCase>(relaxed = true)

    private fun vm() = TPQMigrationSelectFundsVM(router, repository, spendablePoolsOf(), createProposal, minMovableOf())

    @Test
    fun startsWithTransparentCheckedShieldedUncheckedAndNoEditButton() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            val state = assertNotNull(vm.state.value)
            assertTrue(state.transparent().isChecked)
            assertFalse(state.shielded().isChecked)
            assertNull(state.transparent().editAmountButton)
            assertNull(state.shielded().editAmountButton)
            assertEquals(1, state.notes.size)
            assertTrue(state.notes.none { it.isWarning })
            assertTrue(state.reviewButton.isEnabled)
        }

    @Test
    fun checkingShieldedShowsEditAmountAndDisclaimer() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            assertNotNull(vm.state.value).shielded().onClick()

            val state = assertNotNull(vm.state.value)
            assertTrue(state.shielded().isChecked)
            assertNotNull(state.shielded().editAmountButton)
            assertTrue(state.notes.any { it.isWarning })
            assertNull(state.transparent().editAmountButton)
        }

    @Test
    fun theShieldedCardIsDimmedOnlyWhileItIsUnticked() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            val unticked = assertNotNull(vm.state.value)
            assertTrue(unticked.shielded().isDimmed)
            assertFalse(unticked.transparent().isDimmed)

            unticked.shielded().onClick()

            val ticked = assertNotNull(vm.state.value)
            assertFalse(ticked.shielded().isDimmed)
            assertFalse(ticked.transparent().isDimmed)

            ticked.transparent().onClick()

            assertFalse(assertNotNull(vm.state.value).transparent().isDimmed)
        }

    @Test
    fun reviewIsDisabledWhenNothingIsSelected() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            assertNotNull(vm.state.value).transparent().onClick()

            val state = assertNotNull(vm.state.value)
            assertFalse(state.reviewButton.isEnabled)
            assertEquals(stringRes(R.string.pqMigration_selectFunds_zeroTotal), state.total)
        }

    @Test
    fun editAmountOpensTheDrawer() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }
            assertNotNull(vm.state.value).shielded().onClick()

            assertNotNull(assertNotNull(vm.state.value).shielded().editAmountButton).onClick()

            verify(exactly = 1) { router.forward(TPQMigrationEditAmountArgs) }
        }

    @Test
    fun helpButtonOpensTheHelpSheet() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            assertNotNull(vm.state.value).helpButton.onClick()

            verify(exactly = 1) { router.forward(TPQMigrationHelpArgs) }
        }

    @Test
    fun reviewBuildsTheProposal() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            assertNotNull(vm.state.value).reviewButton.onClick()

            coVerify(exactly = 1) { createProposal() }
        }

    @Test
    fun backIsAPlainPopWhileNoProposalIsBuilt() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }

            assertIs<BackNavigation.PredictiveBack>(assertNotNull(vm.state.value).back).onBack()

            verify(exactly = 1) { router.back() }
        }

    @Test
    fun backWhileTheProposalIsBuiltCancelsIt() =
        runTest(UnconfinedTestDispatcher()) {
            var isCancelled = false
            coEvery { createProposal() } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    isCancelled = true
                }
            }
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }
            assertNotNull(vm.state.value).reviewButton.onClick()

            assertIs<BackNavigation.BackHandler>(assertNotNull(vm.state.value).back).onBack()

            assertTrue(isCancelled)
            verify(exactly = 1) { router.back() }
        }

    /** A sheet opened meanwhile would cover this screen, and the finished review would open nothing. */
    @Test
    fun helpAndEditAmountAreIgnoredWhileTheProposalIsBuilt() =
        runTest(UnconfinedTestDispatcher()) {
            val isBuilt = CompletableDeferred<Unit>()
            coEvery { createProposal() } coAnswers { isBuilt.await() }
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }
            repository.onShieldedToggled()
            assertNotNull(vm.state.value).reviewButton.onClick()

            assertNotNull(vm.state.value).helpButton.onClick()
            assertNotNull(assertNotNull(vm.state.value).shielded().editAmountButton).onClick()
            verify(exactly = 0) { router.forward(*anyVararg()) }

            isBuilt.complete(Unit)
            assertNotNull(vm.state.value).helpButton.onClick()
            verify(exactly = 1) { router.forward(TPQMigrationHelpArgs) }
        }

    @Test
    fun theSelectionSurvivesTheReviewAndBackIsAPlainPopAgain() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm()
            backgroundScope.launch { vm.state.collect() }
            repository.onShieldedToggled()

            assertNotNull(vm.state.value).reviewButton.onClick()

            assertTrue(repository.selection.value.includeShielded)
            assertIs<BackNavigation.PredictiveBack>(assertNotNull(vm.state.value).back)
        }

    private fun TPQMigrationSelectFundsState.transparent() = assertNotNull(transparent)

    private fun TPQMigrationSelectFundsState.shielded() = assertNotNull(shielded)

    private fun orchard() = stringRes(R.string.balance_breakdown_pool_orchard)

    private fun sapling() = stringRes(R.string.balance_breakdown_pool_sapling)

    private fun ironwood() = stringRes(R.string.balance_breakdown_pool_ironwood)

    private fun vmWith(
        transparent: Long = 10_000_000L,
        orchard: Long = 0L,
        sapling: Long = 0L,
        ironwood: Long = 0L
    ) = TPQMigrationSelectFundsVM(
        router,
        repository,
        spendablePoolsOf(
            testPools(transparent = transparent, orchard = orchard, sapling = sapling, ironwood = ironwood)
        ),
        createProposal,
        minMovableOf()
    )

    private fun TestScope.stateOf(vm: TPQMigrationSelectFundsVM): TPQMigrationSelectFundsState {
        backgroundScope.launch { vm.state.collect() }
        return assertNotNull(vm.state.value)
    }

    @Test
    fun aRowWithNoBalanceIsNotShown() =
        runTest(UnconfinedTestDispatcher()) {
            val state = stateOf(vmWith(transparent = 0L, orchard = 100_000_000L))

            assertNull(state.transparent)
            assertNotNull(state.shielded)
        }

    @Test
    fun anUnknownSpendableTransparentValueHidesTheTransparentRow() =
        runTest(UnconfinedTestDispatcher()) {
            val unknown = testPools(orchard = 100_000_000L).copy(transparent = null, total = Zatoshi(100_000_000L))
            val vm =
                TPQMigrationSelectFundsVM(router, repository, spendablePoolsOf(unknown), createProposal, minMovableOf())

            val state = stateOf(vm)

            assertNull(state.transparent)
            assertNotNull(state.shielded)
        }

    @Test
    fun theTransparentRowShowsFromTheThresholdOn() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(stateOf(vmWith(transparent = TEST_MIN_MOVABLE.value - 1, orchard = 100_000_000L)).transparent)
            repository.clear()

            val state = stateOf(vmWith(transparent = TEST_MIN_MOVABLE.value))

            assertTrue(state.transparent().isChecked)
            assertTrue(state.reviewButton.isEnabled)
        }

    @Test
    fun theShieldedRowShowsFromTheThresholdOn() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(stateOf(vmWith(orchard = TEST_MIN_MOVABLE.value - 1)).shielded)
            assertNotNull(stateOf(vmWith(orchard = TEST_MIN_MOVABLE.value)).shielded)
        }

    @Test
    fun theShieldedRowCountsSaplingOrchardAndIronwoodTogether() =
        runTest(UnconfinedTestDispatcher()) {
            val part = TEST_MIN_MOVABLE.value / 3 + 1

            val state = stateOf(vmWith(orchard = part, sapling = part, ironwood = part))

            assertEquals(stringRes(Zatoshi(3 * part)), state.shielded().amount)
        }

    @Test
    fun aDustOnlyWalletShowsNoRowAndCannotReview() =
        runTest(UnconfinedTestDispatcher()) {
            val state = stateOf(vmWith(transparent = TEST_MIN_MOVABLE.value - 1, orchard = TEST_MIN_MOVABLE.value - 1))

            assertNull(state.transparent)
            assertNull(state.shielded)
            assertFalse(state.reviewButton.isEnabled)
            assertEquals(stringRes(R.string.pqMigration_selectFunds_zeroTotal), state.total)
        }

    @Test
    fun rowsFollowTheCurrentThreshold() =
        runTest(UnconfinedTestDispatcher()) {
            val minMovable = MutableStateFlow(TEST_MIN_MOVABLE)
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(testPools(transparent = TEST_MIN_MOVABLE.value)),
                    createProposal,
                    minMovableFrom(minMovable)
                )
            assertNotNull(stateOf(vm).transparent)

            minMovable.value = Zatoshi(TEST_MIN_MOVABLE.value + 1)

            assertNull(assertNotNull(vm.state.value).transparent)
        }

    @Test
    fun withoutTheTransparentRowNothingStartsTickedAndReviewWaitsForShielded() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vmWith(transparent = TEST_MIN_MOVABLE.value - 1, orchard = 100_000_000L)
            val state = stateOf(vm)

            assertFalse(state.shielded().isChecked)
            assertFalse(state.reviewButton.isEnabled)

            state.shielded().onClick()

            val ticked = assertNotNull(vm.state.value)
            assertTrue(ticked.reviewButton.isEnabled)
            assertEquals(stringRes(Zatoshi(100_000_000L)), ticked.total)
            val pools = testPools(transparent = TEST_MIN_MOVABLE.value - 1, orchard = 100_000_000L, sapling = 0L)
            assertEquals(
                mapOf(TransactionPool.ORCHARD to TPQDraw.All),
                repository.selection.value.toSources(pools, TEST_MIN_MOVABLE)
            )
        }

    @Test
    fun aTransparentRowThatAppearsWhenTheThresholdDropsShowsTicked() =
        runTest(UnconfinedTestDispatcher()) {
            val minMovable = MutableStateFlow(Zatoshi(TEST_MIN_MOVABLE.value * 5))
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(testPools(transparent = TEST_MIN_MOVABLE.value, orchard = 100_000_000L)),
                    createProposal,
                    minMovableFrom(minMovable)
                )
            val before = stateOf(vm)
            assertNull(before.transparent)
            assertFalse(before.reviewButton.isEnabled)

            minMovable.value = TEST_MIN_MOVABLE

            val after = assertNotNull(vm.state.value)
            assertTrue(after.transparent().isChecked)
            assertFalse(after.shielded().isChecked)
            assertTrue(after.reviewButton.isEnabled)
        }

    @Test
    fun tickingShieldedSelectsAllOfItIronwoodIncluded() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vmWith(transparent = 0L, orchard = 100_000_000L, ironwood = 50_000_000L)

            stateOf(vm).shielded().onClick()

            val state = assertNotNull(vm.state.value)
            assertEquals(emptyMap(), repository.selection.value.customAmounts)
            assertEquals(stringRes(Zatoshi(150_000_000L)), state.shielded().amount)
            assertEquals(stringRes(Zatoshi(150_000_000L)), state.total)
        }

    @Test
    fun aSmallCustomAmountKeepsReviewDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            repository.selection.value = TPQSelection(includeTransparent = false, includeShielded = true)
            repository.setShieldedAmount(TransactionPool.ORCHARD, Zatoshi(TEST_MIN_MOVABLE.value - 1))

            val state = stateOf(vmWith(transparent = 0L, orchard = 100_000_000L))

            assertEquals(stringRes(Zatoshi(TEST_MIN_MOVABLE.value - 1)), state.total)
            assertFalse(state.reviewButton.isEnabled)
        }

    @Test
    fun theCaptionNamesThePoolsThatHoldFunds() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(
                stringRes(R.string.pqMigration_selectFunds_inPool, ironwood()),
                stateOf(vmWith(ironwood = 206_800_000L)).shielded().caption
            )
            assertEquals(
                stringRes(R.string.pqMigration_selectFunds_inTwoPools, orchard(), ironwood()),
                stateOf(vmWith(orchard = 100_000_000L, ironwood = 100_000_000L)).shielded().caption
            )
            assertEquals(
                stringRes(R.string.pqMigration_selectFunds_inPools, 3),
                stateOf(vmWith(orchard = 100_000_000L, sapling = 100_000_000L, ironwood = 100_000_000L))
                    .shielded()
                    .caption
            )
        }

    @Test
    fun afterDoneTheShieldedCardShowsHowMuchMovesOfTheWhole() =
        runTest(UnconfinedTestDispatcher()) {
            repository.selection.value = TPQSelection(includeTransparent = true, includeShielded = true)
            repository.setShieldedAmount(TransactionPool.ORCHARD, Zatoshi(100_000_000L))

            val state = stateOf(vmWith(orchard = 310_000_000L, sapling = 100_000_000L))

            val shielded = state.shielded()
            assertEquals(stringRes(Zatoshi(200_000_000L)), shielded.amount)
            assertEquals(
                stringRes(R.string.pqMigration_selectFunds_ofTotal, stringRes(Zatoshi(410_000_000L))),
                shielded.caption
            )
            assertEquals(stringRes(Zatoshi(210_000_000L)), state.total)
        }

    @Test
    fun reviewNeedsTheMinimumOfExactlyTheTickedSources() =
        runTest(UnconfinedTestDispatcher()) {
            val getTPQMinMovable =
                minMovableFrom(flowOf(TEST_MIN_MOVABLE)) { flowOf(Zatoshi(TEST_MIN_MOVABLE.value + 1)) }
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(testPools(transparent = TEST_MIN_MOVABLE.value, orchard = 0L, sapling = 0L)),
                    createProposal,
                    getTPQMinMovable
                )

            val state = stateOf(vm)

            assertTrue(state.transparent().isChecked)
            assertFalse(state.reviewButton.isEnabled)
            verify { getTPQMinMovable.observePrice(mapOf(TransactionPool.TRANSPARENT to TPQDraw.All), any()) }
        }

    @Test
    fun aMoveTheSdkCannotPriceKeepsReviewDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(),
                    createProposal,
                    minMovableFrom(flowOf(TEST_MIN_MOVABLE)) { flowOf(null) }
                )

            val state = stateOf(vm)

            assertTrue(state.transparent().isChecked)
            assertFalse(state.reviewButton.isEnabled)
        }

    @Test
    fun aSelectionTheSdkRefusesAsTooLargeShowsTheMessageAndKeepsReviewDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(),
                    createProposal,
                    minMovableRefusing(TEST_MIN_MOVABLE) { it[TransactionPool.ORCHARD] == TPQDraw.All }
                )
            val tooLarge = stringRes(R.string.pqMigration_selectFunds_tooLarge)
            val before = stateOf(vm)
            assertFalse(before.notes.any { it.text == tooLarge })
            assertTrue(before.reviewButton.isEnabled)

            before.shielded().onClick()

            val after = assertNotNull(vm.state.value)
            assertTrue(after.notes.any { it.text == tooLarge && it.isWarning })
            assertFalse(after.reviewButton.isEnabled)
        }

    @Test
    fun theTooLargeMessageGoesAwayOnceTheSelectionShrinks() =
        runTest(UnconfinedTestDispatcher()) {
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(),
                    createProposal,
                    minMovableRefusing(TEST_MIN_MOVABLE) { it[TransactionPool.ORCHARD] == TPQDraw.All }
                )
            val tooLarge = stringRes(R.string.pqMigration_selectFunds_tooLarge)
            stateOf(vm).shielded().onClick()
            assertTrue(assertNotNull(vm.state.value).notes.any { it.text == tooLarge })

            repository.setShieldedAmount(TransactionPool.ORCHARD, Zatoshi(TEST_MIN_MOVABLE.value * 10))

            val shrunk = assertNotNull(vm.state.value)
            assertFalse(shrunk.notes.any { it.text == tooLarge })
            assertTrue(shrunk.reviewButton.isEnabled)
        }

    @Test
    fun anAnswerForTheOldSourcesIsIgnoredOnceTheSelectionChanges() =
        runTest(UnconfinedTestDispatcher()) {
            val transparentOnly = mapOf(TransactionPool.TRANSPARENT to TPQDraw.All)
            val vm =
                TPQMigrationSelectFundsVM(
                    router,
                    repository,
                    spendablePoolsOf(),
                    createProposal,
                    minMovableFrom(flowOf(TEST_MIN_MOVABLE)) { sources ->
                        if (sources == transparentOnly) flowOf(TEST_MIN_MOVABLE) else MutableSharedFlow()
                    }
                )
            val before = stateOf(vm)
            assertTrue(before.reviewButton.isEnabled)

            before.shielded().onClick()

            val after = assertNotNull(vm.state.value)
            assertTrue(after.shielded().isChecked)
            assertFalse(after.reviewButton.isEnabled)
        }
}
