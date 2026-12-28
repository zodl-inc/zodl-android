package co.electriccoin.zcash.ui.screen.migration.saplingleftover

import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.TransactionPool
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
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationPrivacyOrReviewDestinationUseCase
import co.electriccoin.zcash.ui.common.usecase.LockSaplingBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibility
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibleException
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteState
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteSummaryRowState
import co.electriccoin.zcash.ui.screen.migration.lockexplainer.MigrationLockExplainerArgs
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewArgs
import co.electriccoin.zcash.ui.screen.migration.setup.InlineMainDispatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The Sapling leftover screen over the real router, driving a fake back stack, and the real lock use case. */
@OptIn(ExperimentalCoroutinesApi::class)
class SaplingLeftoverVMTest {
    private val screen = SaplingLeftoverArgs(KEY)
    private val review = MigrationReviewArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = KEY)

    private val account = mockk<ZodlAccount>()
    private val guard =
        mockk<SaplingMigrationGuard> {
            coEvery { requireLeftover(KEY) } returns account
            every { stepAside(any(), any()) } just runs
        }
    private val sdk = mockk<OrchardMigrationSdk> { coEvery { lockRemainingBalance(any()) } just runs }
    private val destination =
        mockk<GetMigrationPrivacyOrReviewDestinationUseCase> {
            coEvery { this@mockk(MigrationMode.IMMEDIATE, KEY) } returns review
        }
    private val walletSnapshot = MutableStateFlow<WalletSnapshot?>(snapshot(Synchronizer.Status.SYNCED))
    private val backStack = MutableStateFlow(listOf(HomeArgs, screen))

    private lateinit var dispatcher: TestDispatcher
    private lateinit var router: NavigationRouter

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(InlineMainDispatcher(dispatcher))
        router = NavigationRouterImpl()
        balances(sapling = balance(LEFT))
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun showsTheBalancesWithLockedIronwoodCountedIn() =
        runTest(dispatcher) {
            val content = content(opened())

            assertEquals(stringRes(R.string.saplingLeftover_title), content.title)
            assertEquals(stringRes(R.string.saplingLeftover_subtitle), content.subtitle)
            assertEquals(
                listOf(
                    row(R.string.migrationComplete_inIronwoodLabel, IRONWOOD + IRONWOOD_LOCKED),
                    row(R.string.saplingLeftover_leftLabel, LEFT),
                ),
                content.summary
            )
            val remainder = assertNotNull(content.remainder)
            assertFalse(remainder.isLocked)
            assertEquals(
                stringRes(R.string.saplingLeftover_remainingBody, stringRes(Zatoshi(LEFT))),
                remainder.offeredBody
            )
        }

    @Test
    fun lockedAndPendingSaplingHaveTheirOwnRowsWhenThereAreAny() =
        runTest(dispatcher) {
            balances(sapling = balance(LEFT, pending = 7L, locked = 9L))

            assertEquals(
                listOf(
                    row(R.string.migrationComplete_inIronwoodLabel, IRONWOOD + IRONWOOD_LOCKED),
                    row(R.string.saplingLeftover_lockedLabel, 9L),
                    row(R.string.saplingLeftover_pendingLabel, 7L),
                    row(R.string.saplingLeftover_leftLabel, LEFT),
                ),
                content(opened()).summary
            )
        }

    @Test
    fun lockingLocksSaplingAloneAndShowsItLockedWithTheSameFigures() =
        runTest(dispatcher) {
            val vm = opened()
            val before = content(vm)

            before.onLockBalance()
            settle()
            balances(sapling = balance(0L, locked = LEFT))
            settle()

            val after = content(vm)
            assertTrue(assertNotNull(after.remainder).isLocked)
            assertFalse(after.isLocking)
            assertEquals(before.summary, after.summary)
            coVerify(exactly = 1) { sdk.lockRemainingBalance(TransactionPool.SAPLING) }
            verify(exactly = 1) { guard.stepAside(KEY, LEFT) }
            assertEquals(listOf(HomeArgs, screen), backStack.value)

            before.onLockBalance()
            before.onMigrateAnyway()
            settle()
            coVerify(exactly = 1) { sdk.lockRemainingBalance(any()) }
            confirmVerified(sdk)
            assertEquals(listOf(HomeArgs, screen), backStack.value)

            after.onDone()
            settle()
            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun theLockedAmountIsTheOneAvailableWhenLockingAndNoFrameMixesTheTwo() =
        runTest(dispatcher) {
            val vm = opened()
            val frames = mutableListOf<MigrationCompleteState>()
            backgroundScope.launch(Dispatchers.Main) { vm.state.collect { state -> state.content?.let(frames::add) } }
            val nowLeft = LEFT + 300_000L
            balances(sapling = balance(nowLeft, pending = 7L))
            settle()
            assertEquals(row(R.string.saplingLeftover_leftLabel, LEFT), content(vm).summary.last())

            content(vm).onLockBalance()
            settle()

            assertEquals(
                stringRes(R.string.saplingLeftover_lockedBody, stringRes(Zatoshi(nowLeft))),
                content(vm).remainder?.lockedBody
            )
            assertEquals(row(R.string.saplingLeftover_leftLabel, nowLeft), content(vm).summary.last())
            assertEquals(
                setOf(
                    false to row(R.string.saplingLeftover_leftLabel, LEFT),
                    true to row(R.string.saplingLeftover_leftLabel, nowLeft),
                ),
                frames.map { assertNotNull(it.remainder).isLocked to it.summary.last() }.toSet()
            )
            verify(exactly = 1) { guard.stepAside(KEY, nowLeft) }
        }

    @Test
    fun aBalanceThatGrewIsNotLockedAndTheScreenCloses() =
        runTest(dispatcher) {
            val vm = opened()
            reject(SaplingMigrationIneligibility.ABOVE_LEFTOVER_LIMIT)

            content(vm).onLockBalance()
            settle()

            coVerify(exactly = 0) { sdk.lockRemainingBalance(any()) }
            assertFalse(assertNotNull(content(vm).remainder).isLocked)
            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun aFailedLockShowsAnErrorAndCanBeTriedAgain() =
        runTest(dispatcher) {
            coEvery { sdk.lockRemainingBalance(any()) } throws IllegalStateException("lock")
            val vm = opened()

            content(vm).onLockBalance()
            settle()

            assertNotNull(vm.state.value.error)
            assertFalse(content(vm).isLocking)
            assertFalse(assertNotNull(content(vm).remainder).isLocked)

            coEvery { sdk.lockRemainingBalance(any()) } just runs
            content(vm).onLockBalance()
            settle()

            assertNull(vm.state.value.error)
            assertTrue(assertNotNull(content(vm).remainder).isLocked)
        }

    @Test
    fun migrateAnywayOpensTheSaplingReviewAndTouchesNoLock() =
        runTest(dispatcher) {
            val vm = opened()

            content(vm).onMigrateAnyway()
            settle()

            assertEquals(listOf(HomeArgs, screen, review), backStack.value)
            coVerify(exactly = 1) { destination(MigrationMode.IMMEDIATE, KEY) }
            confirmVerified(sdk)
            verify(exactly = 0) { guard.stepAside(any(), any()) }
        }

    @Test
    fun onlyOneOfTheTwoChoicesRunsAtATime() =
        runTest(dispatcher) {
            val engine = CompletableDeferred<Unit>()
            coEvery { sdk.lockRemainingBalance(any()) } coAnswers { engine.await() }
            val vm = opened()
            val content = content(vm)

            content.onLockBalance()
            content.onLockBalance()
            content.onMigrateAnyway()
            settle()
            assertTrue(content(vm).isLocking)
            engine.complete(Unit)
            settle()

            coVerify(exactly = 1) { sdk.lockRemainingBalance(any()) }
            coVerify(exactly = 0) { destination(any(), any()) }
        }

    @Test
    fun lockingIsRefusedWhileTheReviewIsBeingOpened() =
        runTest(dispatcher) {
            val read = CompletableDeferred<Unit>()
            coEvery { destination(MigrationMode.IMMEDIATE, KEY) } coAnswers {
                read.await()
                review
            }
            val content = content(opened())

            content.onMigrateAnyway()
            content.onLockBalance()
            read.complete(Unit)
            settle()

            coVerify(exactly = 0) { sdk.lockRemainingBalance(any()) }
            assertEquals(listOf(HomeArgs, screen, review), backStack.value)
        }

    @Test
    fun anEntryThatIsNoLongerALeftoverLeavesOnOpen() =
        runTest(dispatcher) {
            reject(SaplingMigrationIneligibility.BELOW_MINIMUM)

            val vm = opened()

            assertNull(vm.state.value.content)
            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun openingDuringASyncWaitsForItToEnd() =
        runTest(dispatcher) {
            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
            reject(SaplingMigrationIneligibility.NOT_SYNCED)
            val vm = opened()
            assertTrue(vm.state.value.isLoading)

            coEvery { guard.requireLeftover(KEY) } returns account
            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCED)
            settle()

            content(vm)
            assertFalse(vm.state.value.isLoading)
        }

    @Test
    fun dismissingTheErrorOfASyncThatOutlastsTheWaitLeaves() =
        runTest(dispatcher) {
            walletSnapshot.value = snapshot(Synchronizer.Status.SYNCING)
            reject(SaplingMigrationIneligibility.NOT_SYNCED)
            val vm = opened()
            advanceTimeBy(31.seconds)
            settle()

            (assertNotNull(vm.state.value.error) as LceError.BottomSheet).state.back.onBack()
            settle()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun helpOpensTheLockExplainerAndBackLeaves() =
        runTest(dispatcher) {
            val vm = opened()

            content(vm).onHelp()
            settle()
            assertEquals(listOf(HomeArgs, screen, MigrationLockExplainerArgs), backStack.value)

            backStack.update { it.dropLast(1) }
            settle()
            content(vm).back.onBack()
            settle()
            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    private fun content(vm: SaplingLeftoverVM): MigrationCompleteState = assertNotNull(vm.state.value.content)

    private fun row(
        label: Int,
        zatoshi: Long
    ) = MigrationCompleteSummaryRowState(label = stringRes(label), value = stringRes(Zatoshi(zatoshi)))

    private fun balances(sapling: WalletBalance) {
        every { account.saplingBalance } returns sapling
        every { account.ironwoodBalance } returns balance(IRONWOOD, locked = IRONWOOD_LOCKED)
    }

    private fun balance(
        available: Long,
        pending: Long = 0L,
        locked: Long = 0L,
    ) = WalletBalance(
        available = Zatoshi(available),
        changePending = Zatoshi(0L),
        valuePending = Zatoshi(pending),
        locked = Zatoshi(locked),
    )

    private fun reject(reason: SaplingMigrationIneligibility) {
        coEvery { guard.requireLeftover(KEY) } throws SaplingMigrationIneligibleException(reason)
    }

    private fun snapshot(status: Synchronizer.Status) =
        mockk<WalletSnapshot> { every { this@mockk.status } returns status }

    private fun TestScope.opened(): SaplingLeftoverVM {
        backgroundScope.launch { router.observePipeline().collect(::execute) }
        backgroundScope.launch {
            backStack.collect { stack -> router.onBackStackChanged(stack.map { it::class.simpleName }) }
        }
        runCurrent()
        val snapshots = mockk<WalletSnapshotDataSource> { every { observe() } returns walletSnapshot }
        val vm =
            SaplingLeftoverVM(
                args = screen,
                saplingGuard = guard,
                walletSnapshotDataSource = snapshots,
                lockSaplingBalance =
                    LockSaplingBalanceUseCase(
                        saplingMigrationGuard = guard,
                        walletSnapshotDataSource = snapshots,
                        getOrchardMigrationSdk = mockk { coEvery { this@mockk(KEY) } returns sdk }
                    ),
                getMigrationPrivacyOrReviewDestination = destination,
                navigationRouter = router,
                errorStateMapper =
                    ErrorMapperUseCase(sendEmail = mockk(relaxed = true), viewOnlyContent = mockk(relaxed = true)),
            )
        backgroundScope.launch(Dispatchers.Main) { vm.state.collect { } }
        settle()
        return vm
    }

    /** Runs what is due, and past the router's backoff. */
    private fun TestScope.settle() {
        runCurrent()
        advanceTimeBy(1.seconds)
        runCurrent()
    }

    private fun execute(command: BaseNavigationCommand) {
        when (command) {
            is CustomNavigationCommand -> command.block(entryOf(backStack.value.last()::class))?.let(::execute)
            is NavigationCommand.Back -> backStack.update { it.dropLast(1) }
            is NavigationCommand.BackToRoot -> backStack.update { it.take(1) }
            is NavigationCommand.Forward -> backStack.update { it + command.routes }
            else -> error("Unexpected $command")
        }
    }
}

private const val KEY = "account-key"
private const val LEFT = 500_000L
private const val IRONWOOD = 100_000_000L
private const val IRONWOOD_LOCKED = 3L
