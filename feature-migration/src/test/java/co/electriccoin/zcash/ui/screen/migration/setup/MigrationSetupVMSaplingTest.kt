package co.electriccoin.zcash.ui.screen.migration.setup

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.CustomNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.NavigationRouterImpl
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.entryOf
import co.electriccoin.zcash.ui.common.model.LceError
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationGateInfoUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationPrivacyOrReviewDestinationUseCase
import co.electriccoin.zcash.ui.common.usecase.GetOrchardBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibility
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibleException
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The Sapling entry offers only the single immediate transfer and re-checks the guard on open and on continue.
 *
 * Both checks suspend, and the back gesture or a prompt can change the top screen meanwhile. The tests run the real
 * [NavigationRouterImpl] over a fake back stack, so a late result shows up as what it does to that stack.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MigrationSetupVMSaplingTest {
    private val key = "account-key"
    private val saplingAvailable = Zatoshi(250_000_000L)
    private val account =
        mockk<ZodlAccount>(relaxed = true) {
            every { saplingBalance } returns
                mockk<WalletBalance>(relaxed = true) {
                    every { available } returns saplingAvailable
                }
        }
    private val setup = SaplingMigrationSetupArgs(key)
    private val review = MigrationPrivacyArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key)
    private val getOrchardBalance = mockk<GetOrchardBalanceUseCase>(relaxed = true)
    private val getGateInfo = mockk<GetMigrationGateInfoUseCase>(relaxed = true)
    private val destination =
        mockk<GetMigrationPrivacyOrReviewDestinationUseCase> {
            coEvery { this@mockk(MigrationMode.IMMEDIATE, key) } returns review
        }

    /** One entry per guard check, each held open until the test answers it. */
    private val checks = mutableListOf<CompletableDeferred<ZodlAccount>>()
    private val guard =
        mockk<SaplingMigrationGuard> {
            coEvery { requireEligible(key) } coAnswers {
                CompletableDeferred<ZodlAccount>().also { checks += it }.await()
            }
        }

    private val walletSnapshot = MutableStateFlow<WalletSnapshot?>(snapshot(Synchronizer.Status.SYNCED))
    private val backStack = MutableStateFlow(listOf(HomeArgs, setup))

    private var isHostStarted = false
    private lateinit var dispatcher: TestDispatcher
    private lateinit var router: NavigationRouter

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(InlineMainDispatcher(dispatcher))
        router = NavigationRouterImpl()
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun showsTheSaplingBalanceWithOnlyTheImmediateOptionSelectable() =
        runTest(dispatcher) {
            val vm = openedSetup()

            val content = assertNotNull(vm.state.value.content)
            assertEquals(stringRes(saplingAvailable), content.orchardBalance)
            assertTrue(content.isSapling)
            assertEquals(MigrationMode.IMMEDIATE, content.mode)
            assertEquals(
                MigrationSetupGate.ScheduledPaused(stringRes(R.string.migrationSetup_saplingAutomaticUnavailable)),
                content.gate,
            )
            coVerify(exactly = 0) { getOrchardBalance() }
            coVerify(exactly = 0) { getGateInfo() }
        }

    @Test
    fun theScheduledOptionCannotBePicked() =
        runTest(dispatcher) {
            val vm = openedSetup()

            vm.state.value.content!!
                .onModeChange(MigrationMode.AUTOMATIC)
            runCurrent()

            assertEquals(
                MigrationMode.IMMEDIATE,
                vm.state.value.content
                    ?.mode
            )
        }

    @Test
    fun continueReChecksTheGuardAndCarriesTheAccountKeyForward() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNext(vm)
            approve()

            assertEquals(2, checks.size)
            assertEquals(listOf(HomeArgs, setup, review), backStack.value)
            coVerify(exactly = 1) { destination(MigrationMode.IMMEDIATE, key) }
        }

    @Test
    fun aStaleEntryLeavesTheScreenOnOpen() =
        runTest(dispatcher) {
            val vm = setupVm()

            reject()

            assertNull(vm.state.value.content)
            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun anEntryThatWentStaleLeavesOnContinueInsteadOfReachingTheReview() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNext(vm)
            reject(SaplingMigrationIneligibility.MIGRATION_PENDING)

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
            coVerify(exactly = 0) { destination(any(), any()) }
        }

    @Test
    fun aLoadRejectionAfterABackSwipeDoesNotPopHome() =
        runTest(dispatcher) {
            setupVm()

            pop()
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
            assertEquals(1, checks.size)
        }

    @Test
    fun aLoadRejectionUnderAPromptIsCheckedAgainOnceThePromptCloses() =
        runTest(dispatcher) {
            setupVm()

            openPrompt()
            reject()
            assertEquals(listOf(HomeArgs, setup, ErrorDialog), backStack.value)
            assertEquals(1, checks.size)

            pop()
            assertEquals(2, checks.size)
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun anEntryEligibleAgainAfterThePromptClosesStopsLoading() =
        runTest(dispatcher) {
            val vm = setupVm()

            openPrompt()
            reject()
            pop()
            assertEquals(2, checks.size)
            approve()

            assertEquals(listOf(HomeArgs, setup), backStack.value)
            assertEquals(
                stringRes(saplingAvailable),
                vm.state.value.content
                    ?.orchardBalance
            )
            assertEquals(false, vm.state.value.isLoading)
        }

    @Test
    fun aSecondPromptUnderTheFirstHoldsTheLoadRejectionBackAsWell() =
        runTest(dispatcher) {
            setupVm()

            openPrompt()
            openPrompt()
            reject()
            pop()
            assertEquals(listOf(HomeArgs, setup, ErrorDialog), backStack.value)
            assertEquals(1, checks.size)

            pop()
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun aNextRejectionAfterABackSwipeDoesNotPopHome() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNext(vm)
            pop()
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun aNextRejectionUnderAPromptIsIgnoredAndNextWorksAgain() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNext(vm)
            openPrompt()
            reject()
            assertEquals(listOf(HomeArgs, setup, ErrorDialog), backStack.value)
            pop()
            assertEquals(listOf(HomeArgs, setup), backStack.value)
            assertEquals(2, checks.size)

            tapNext(vm)
            assertEquals(3, checks.size)
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun aNextApprovalAfterABackSwipeDoesNotOpenTheReviewOverHome() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNext(vm)
            pop()
            approve()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun aNextApprovalUnderAPromptIsIgnoredAndNextWorksAgain() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNext(vm)
            openPrompt()
            approve()
            assertEquals(listOf(HomeArgs, setup, ErrorDialog), backStack.value)
            pop()
            assertEquals(listOf(HomeArgs, setup), backStack.value)

            tapNext(vm)
            approve()

            assertEquals(listOf(HomeArgs, setup, review), backStack.value)
        }

    @Test
    fun aBackSwipeWhileTheReviewDestinationIsReadDoesNotOpenItOverHome() =
        runTest(dispatcher) {
            val read = CompletableDeferred<Unit>()
            coEvery { destination(MigrationMode.IMMEDIATE, key) } coAnswers {
                read.await()
                review
            }
            val vm = openedSetup()

            tapNext(vm)
            approve()
            pop()
            read.complete(Unit)
            settle()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun nextDuringASyncWaitsAndChecksAgainOnceSynced() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNextDuringSync(vm)
            assertEquals(listOf(HomeArgs, setup), backStack.value)
            assertEquals(
                true,
                vm.state.value.content
                    ?.isConfirmLoading
            )
            tapNext(vm)
            assertEquals(2, checks.size)

            finishSync()
            assertEquals(3, checks.size)
            approve()

            assertEquals(listOf(HomeArgs, setup, review), backStack.value)
            coVerify(exactly = 1) { destination(MigrationMode.IMMEDIATE, key) }
        }

    @Test
    fun aRejectionAfterTheSyncNextWaitedForLeavesWithoutReachingTheReview() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNextDuringSync(vm)
            finishSync()
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
            coVerify(exactly = 0) { destination(any(), any()) }
        }

    @Test
    fun aBackSwipeWhileNextWaitsForTheSyncLeavesHomeAloneWhateverTheAnswer() =
        runTest(dispatcher) {
            listOf<TestScope.() -> Unit>({ approve() }, { reject() }).forEach { answer ->
                backStack.value = listOf(HomeArgs, setup)
                walletSnapshot.value = snapshot(Synchronizer.Status.SYNCED)
                val vm = openedSetup()

                tapNextDuringSync(vm)
                pop()
                finishSync()
                answer()

                assertEquals(listOf<Any>(HomeArgs), backStack.value)
            }
        }

    @Test
    fun aPromptOpenedWhileNextWaitsForTheSyncIsNotCoveredOrClosed() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNextDuringSync(vm)
            openPrompt()
            finishSync()
            approve()
            assertEquals(listOf(HomeArgs, setup, ErrorDialog), backStack.value)

            pop()

            assertEquals(listOf(HomeArgs, setup), backStack.value)
            assertEquals(
                false,
                vm.state.value.content
                    ?.isConfirmLoading
            )
        }

    @Test
    fun aSyncThatOutlastsTheWaitOnNextKeepsSetupForAnotherTry() =
        runTest(dispatcher) {
            val vm = openedSetup()

            tapNextDuringSync(vm)
            outlastTheSyncWait()

            assertEquals(listOf(HomeArgs, setup), backStack.value)
            assertEquals(
                false,
                vm.state.value.content
                    ?.isConfirmLoading
            )
            coVerify(exactly = 0) { destination(any(), any()) }

            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCED)
            tapNext(vm)
            approve()

            assertEquals(listOf(HomeArgs, setup, review), backStack.value)
        }

    @Test
    fun nextOnAWalletThatIsNeitherSyncedNorSyncingLeaves() =
        runTest(dispatcher) {
            val vm = openedSetup()

            walletSnapshot.value = snapshot(Synchronizer.Status.DISCONNECTED)
            tapNext(vm)
            reject(SaplingMigrationIneligibility.NOT_SYNCED)

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
            coVerify(exactly = 0) { destination(any(), any()) }
        }

    @Test
    fun openingDuringASyncStaysLoadingUntilItEnds() =
        runTest(dispatcher) {
            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
            val vm = setupVm()

            reject(SaplingMigrationIneligibility.NOT_SYNCED)
            assertEquals(true, vm.state.value.isLoading)
            assertEquals(listOf(HomeArgs, setup), backStack.value)

            finishSync()
            approve()

            assertNotNull(vm.state.value.content)
            assertEquals(false, vm.state.value.isLoading)
        }

    @Test
    fun aBackSwipeWhileOpeningWaitsForTheSyncDoesNotPopHome() =
        runTest(dispatcher) {
            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
            setupVm()

            reject(SaplingMigrationIneligibility.NOT_SYNCED)
            pop()
            finishSync()
            reject()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun aSyncThatOutlastsTheWaitOnOpenShowsAnErrorThatCanBeRetried() =
        runTest(dispatcher) {
            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
            val vm = setupVm()
            reject(SaplingMigrationIneligibility.NOT_SYNCED)
            outlastTheSyncWait()
            assertEquals(listOf(HomeArgs, setup), backStack.value)

            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCED)
            errorOf(vm).primaryAction.onClick()
            settle()
            approve()

            assertNotNull(vm.state.value.content)
            assertNull(vm.state.value.error)
        }

    @Test
    fun dismissingTheLoadErrorLeavesSetupButNeverPopsHome() =
        runTest(dispatcher) {
            listOf(false, true).forEach { isSwipedAway ->
                backStack.value = listOf(HomeArgs, setup)
                walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
                val vm = setupVm()
                reject(SaplingMigrationIneligibility.NOT_SYNCED)
                outlastTheSyncWait()
                val error = errorOf(vm)

                if (isSwipedAway) pop()
                error.back.onBack()
                settle()

                assertEquals(listOf<Any>(HomeArgs), backStack.value)
            }
        }

    private fun snapshot(status: Synchronizer.Status) =
        mockk<WalletSnapshot> { every { this@mockk.status } returns status }

    private fun TestScope.tapNextDuringSync(vm: MigrationSetupVM) {
        walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
        tapNext(vm)
        reject(SaplingMigrationIneligibility.NOT_SYNCED)
    }

    private fun TestScope.finishSync() {
        walletSnapshot.value = snapshot(Synchronizer.Status.SYNCED)
        settle()
    }

    private fun TestScope.outlastTheSyncWait() {
        advanceTimeBy(31.seconds)
        runCurrent()
    }

    private fun errorOf(vm: MigrationSetupVM) = (assertNotNull(vm.state.value.error) as LceError.BottomSheet).state

    /** The screen with its opening guard check still unanswered. */
    private fun TestScope.setupVm(): MigrationSetupVM {
        if (!isHostStarted) startNavigationHost()
        val vm =
            MigrationSetupVM(
                getSelectedWalletAccount =
                    mockk<GetSelectedWalletAccountUseCase> {
                        coEvery { this@mockk() } returns account
                        every { observe() } returns MutableStateFlow(account)
                    },
                getOrchardBalance = getOrchardBalance,
                exchangeRateRepository =
                    mockk<ExchangeRateRepository>(relaxed = true) {
                        every { state } returns MutableStateFlow(ExchangeRateState.OptIn)
                    },
                navigationRouter = router,
                errorStateMapper =
                    ErrorMapperUseCase(sendEmail = mockk(relaxed = true), viewOnlyContent = mockk(relaxed = true)),
                getMigrationPrivacyOrReviewDestination = destination,
                getMigrationGateInfo = getGateInfo,
                migrationUpgradeNotice = mockk(relaxed = true),
                saplingGuard = guard,
                saplingAccountKeyId = key,
                walletSnapshotDataSource =
                    mockk<WalletSnapshotDataSource> { every { observe() } returns walletSnapshot },
            )
        backgroundScope.launch(Dispatchers.Main) { vm.state.collect { } }
        settle()
        return vm
    }

    /** The screen showing its content, the opening guard check passed. */
    private fun TestScope.openedSetup() = setupVm().also { approve() }

    private fun TestScope.tapNext(vm: MigrationSetupVM) {
        vm.state.value.content!!
            .onConfirm()
        settle()
    }

    private fun TestScope.approve() {
        checks.last().complete(account)
        settle()
    }

    private fun TestScope.reject(reason: SaplingMigrationIneligibility = SaplingMigrationIneligibility.NOT_SELECTED) {
        checks.last().completeExceptionally(SaplingMigrationIneligibleException(reason))
        settle()
    }

    private fun TestScope.openPrompt() {
        backStack.update { it + ErrorDialog }
        settle()
    }

    /** The back gesture pops the top screen or prompt without the router. */
    private fun TestScope.pop() {
        backStack.update { it.dropLast(1) }
        settle()
    }

    /** Runs what is due, and past the router's backoff. */
    private fun TestScope.settle() {
        runCurrent()
        advanceTimeBy(1.seconds)
        runCurrent()
    }

    /** Executes the router's commands and reports the back stack, as RootNavGraph does. */
    private fun TestScope.startNavigationHost() {
        isHostStarted = true
        backgroundScope.launch { router.observePipeline().collect(::execute) }
        backgroundScope.launch {
            backStack.collect { stack -> router.onBackStackChanged(stack.map { it::class.simpleName }) }
        }
        runCurrent()
    }

    private fun execute(command: BaseNavigationCommand) {
        when (command) {
            is CustomNavigationCommand -> command.block(entryOf(backStack.value.last()::class))?.let(::execute)
            is NavigationCommand.Back -> backStack.update { it.dropLast(1) }
            is NavigationCommand.Forward -> backStack.update { it + command.routes }
            else -> error("Unexpected $command")
        }
    }
}

/** Runs a resumed coroutine inline, as Main.immediate does on the main thread, and dispatches only what yields. */
@OptIn(InternalCoroutinesApi::class)
internal class InlineMainDispatcher(
    private val dispatcher: TestDispatcher
) : CoroutineDispatcher(),
    Delay by dispatcher {
    override fun isDispatchNeeded(context: CoroutineContext) = false

    override fun dispatch(context: CoroutineContext, block: Runnable) = dispatcher.dispatch(context, block)
}
