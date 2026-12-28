package co.electriccoin.zcash.ui.screen.balances.spendable

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.extension.typicalFee
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.LoadedAccountBalances
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.common.repository.SYNC_NOTICE_DELAY
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.usecase.GetIsWalletSyncingUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTransactionsUseCase
import co.electriccoin.zcash.ui.common.usecase.ListTransactionData
import co.electriccoin.zcash.ui.common.usecase.ShieldFundsUseCase
import co.electriccoin.zcash.ui.design.util.TickerLocation.HIDDEN
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.util.CURRENCY_TICKER
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * Shielding is a spend, so the spendable-balance sheet offers it only to an account with spend authority: a view-only
 * account with transparent funds sees neither the shield button nor the shielding paragraph, and gets the plain "OK".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SpendableBalanceVMTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val snapshot = MutableStateFlow<WalletSnapshot?>(snapshot(Synchronizer.Status.SYNCED))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun spendableAccountIsOfferedShielding() =
        runTest {
            val state = stateFor(account(isSpendable = true))

            val shieldButton = assertNotNull(state.shieldButton)
            assertEquals(TRANSPARENT, shieldButton.amount)
            assertNotEquals(stringRes(""), state.message)
            assertEquals(stringRes(co.electriccoin.zcash.ui.design.R.string.balances_dismiss), state.positive.text)
        }

    @Test
    fun shieldingIsOfferedForTheUnlockedTransparentFundsOnly() =
        runTest {
            val state =
                stateFor(
                    zodlAccount(
                        shielded = SHIELDED.value,
                        transparent = TRANSPARENT.value,
                        transparentLocked = LOCKED.value
                    )
                )

            assertEquals(TRANSPARENT - LOCKED, assertNotNull(state.shieldButton).amount)
        }

    @Test
    fun viewOnlyAccountIsNotOfferedShielding() =
        runTest {
            val state = stateFor(account(isSpendable = false))

            assertNull(state.shieldButton)
            assertEquals(stringRes(""), state.message)
            assertEquals(stringRes(co.electriccoin.zcash.ui.design.R.string.general_ok), state.positive.text)
        }

    @Test
    fun fullyShieldedWalletWithSpendableTPQFundsShowsEverythingDone() =
        runTest {
            val state = stateFor(zodlWithTPQ(), transactions = emptyList())

            assertNull(state.shieldButton)
            assertEquals(stringRes(R.string.balances_everythingDone), state.message)
            assertEquals(listOf(stringRes(SHIELDED + TPQ.spendable)), state.rows.map { it.value })
        }

    @Test
    fun pendingChangeWithSpendableTPQFundsShowsTheShieldedPendingRow() =
        runTest {
            val state =
                stateFor(
                    zodlWithTPQ().copy(orchardBalance = WalletBalance(SHIELDED - CHANGE, CHANGE, Zatoshi(0))),
                    transactions = listOf(pendingTransaction())
                )

            assertEquals(stringRes(R.string.balances_infoPending), state.message)
            assertEquals(
                listOf(stringRes(SHIELDED - CHANGE + TPQ.spendable), stringRes(CHANGE)),
                state.rows.map { it.value }
            )
        }

    @Test
    fun fullyShieldedWalletWithoutTPQFundsShowsEverythingDone() =
        runTest {
            val state = stateFor(zodlWithTPQ(tpq = TPQBalance.ZERO), transactions = emptyList())

            assertEquals(stringRes(R.string.balances_everythingDone), state.message)
            assertEquals(listOf(stringRes(SHIELDED)), state.rows.map { it.value })
        }

    @Test
    fun shieldIsDisabledWhileTheWalletSyncs() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            val vm = vm(account(isSpendable = true))
            val state = state(vm)

            assertFalse(assertNotNull(state.shieldButton).isEnabled)
            assertEquals(SHIELDING_INFO, state.message, "no notice before the sync has run for the delay")
        }

    @Test
    fun theNoticeShowsOnceTheSyncHasRunForTheDelay() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            val vm = vm(account(isSpendable = true))
            state(vm)

            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            advanceTimeBy(SYNC_NOTICE_DELAY - 1.milliseconds)
            assertEquals(SHIELDING_INFO, state(vm).message)

            advanceTimeBy(1.milliseconds)
            runCurrent()
            assertEquals(stringRes(R.string.balances_shieldAfterSync), state(vm).message)
            assertFalse(assertNotNull(state(vm).shieldButton).isEnabled)
        }

    @Test
    fun shieldComesBackAndTheNoticeGoesWhenTheSyncEnds() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            val vm = vm(account(isSpendable = true))
            state(vm)
            advanceTimeBy(SYNC_NOTICE_DELAY)
            runCurrent()

            snapshot.value = snapshot(Synchronizer.Status.SYNCED)
            runCurrent()

            assertTrue(assertNotNull(state(vm).shieldButton).isEnabled)
            assertEquals(SHIELDING_INFO, state(vm).message)
        }

    @Test
    fun aViewOnlyAccountNeverSeesTheNotice() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)
            val vm = vm(account(isSpendable = false))
            state(vm)
            advanceTimeBy(SYNC_NOTICE_DELAY)
            runCurrent()

            assertNull(state(vm).shieldButton)
            assertEquals(stringRes(""), state(vm).message)
        }

    @Test
    fun transparentFundsThatAreAllLockedAreSaidToBeCheckedOnASyncedWallet() =
        runTest {
            val state = stateFor(lockedTransparent(shielded = 0L))

            assertEquals(stringRes(R.string.balances_infoTransparentLocked), state.message)
            assertNull(state.shieldButton)
        }

    @Test
    fun lockedTransparentFundsNextToSpendableShieldedOnesAreSaidToBeChecked() =
        runTest {
            val state = stateFor(lockedTransparent(shielded = SHIELDED.value))

            assertEquals(stringRes(R.string.balances_infoTransparentLocked), state.message)
        }

    @Test
    fun lockedTransparentFundsKeepTheSyncingTextWhileTheWalletSyncs() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            snapshot.value = snapshot(Synchronizer.Status.SYNCING)

            val state = stateFor(lockedTransparent(shielded = SHIELDED.value))

            assertEquals(stringRes(R.string.balances_infoSyncing), state.message)
        }

    @Test
    fun aPendingTransactionWinsOverLockedTransparentFunds() =
        runTest {
            val state =
                stateFor(
                    lockedTransparent(shielded = SHIELDED.value),
                    transactions = listOf(pendingTransaction())
                )

            assertEquals(stringRes(R.string.balances_infoPending), state.message)
        }

    @Test
    fun lockedTransparentDustLeavesEverythingDone() =
        runTest {
            val state =
                stateFor(
                    zodlAccount(shielded = SHIELDED.value, transparent = DUST.value, transparentLocked = DUST.value)
                )

            assertEquals(stringRes(R.string.balances_everythingDone), state.message)
        }

    @Test
    fun pendingShieldedFundsKeepTheSyncingTextNextToLockedTransparentOnes() =
        runTest {
            val state = stateFor(lockedTransparent(shielded = SHIELDED.value, shieldedPending = CHANGE.value))

            assertEquals(stringRes(R.string.balances_infoSyncing), state.message)
        }

    private fun lockedTransparent(shielded: Long, shieldedPending: Long = 0L) =
        zodlAccount(
            shielded = shielded,
            shieldedPending = shieldedPending,
            transparent = TRANSPARENT.value,
            transparentLocked = TRANSPARENT.value
        )

    private fun TestScope.state(vm: SpendableBalanceVM): SpendableBalanceState {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return checkNotNull(vm.state.value)
    }

    private fun vm(
        account: WalletAccount,
        transactions: List<ListTransactionData> = emptyList()
    ) = SpendableBalanceVM(
        accountDataSource =
            mockk<AccountDataSource> {
                every { selectedAccount } returns MutableStateFlow(account)
                every { allAccounts } returns MutableStateFlow(listOf(account))
            },
        getTransactions =
            mockk<GetTransactionsUseCase> {
                every { observe() } returns MutableStateFlow<List<ListTransactionData>?>(transactions)
            },
        navigationRouter = mockk<NavigationRouter>(relaxed = true),
        shieldFunds = mockk<ShieldFundsUseCase>(relaxed = true),
        getIsWalletSyncing =
            GetIsWalletSyncingUseCase(
                mockk<WalletSnapshotDataSource> { every { observe() } returns snapshot }
            ),
    )

    private fun snapshot(status: Synchronizer.Status): WalletSnapshot =
        mockk { every { this@mockk.status } returns status }

    private fun TestScope.stateFor(
        account: WalletAccount,
        transactions: List<ListTransactionData> = emptyList()
    ): SpendableBalanceState {
        val accountDataSource =
            mockk<AccountDataSource> {
                every { selectedAccount } returns MutableStateFlow(account)
                every { allAccounts } returns MutableStateFlow(listOf(account))
            }
        val getTransactions =
            mockk<GetTransactionsUseCase> {
                every { observe() } returns MutableStateFlow<List<ListTransactionData>?>(transactions)
            }
        val vm =
            SpendableBalanceVM(
                accountDataSource = accountDataSource,
                getTransactions = getTransactions,
                navigationRouter = mockk<NavigationRouter>(relaxed = true),
                shieldFunds = mockk<ShieldFundsUseCase>(relaxed = true),
                getIsWalletSyncing =
                    GetIsWalletSyncingUseCase(
                        mockk<WalletSnapshotDataSource> { every { observe() } returns snapshot }
                    ),
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return checkNotNull(vm.state.value)
    }

    private fun pendingTransaction() =
        ListTransactionData(transaction = mockk<SendTransaction.Pending>(), metadata = mockk(relaxed = true))

    private fun zodlWithTPQ(tpq: TPQBalance = TPQ) =
        zodlAccount(shielded = SHIELDED.value, tpq = tpq, isTPQSpendingEnabled = true)

    private fun account(isSpendable: Boolean): WalletAccount =
        mockk(relaxed = true) {
            every { isSelected } returns true
            every { this@mockk.isSpendable } returns isSpendable
            every { loadedBalances } returns BALANCES
        }

    private companion object {
        val SHIELDING_INFO =
            stringRes(
                R.string.balances_infoShielding,
                CURRENCY_TICKER,
                stringRes(Zatoshi.typicalFee, HIDDEN),
                CURRENCY_TICKER
            )
        val TRANSPARENT = Zatoshi(500_000)
        val LOCKED = Zatoshi(200_000)
        val DUST = Zatoshi(50_000)
        val SHIELDED = Zatoshi(1_000_000)
        val CHANGE = Zatoshi(200_000)
        val TPQ = TPQBalance(spendable = Zatoshi(300_000), pending = Zatoshi(0))

        /** Fully synced shielded funds plus shieldable transparent funds, so only the account decides the offer. */
        val BALANCES =
            LoadedAccountBalances(
                isAllShielded = false,
                totalBalance = SHIELDED,
                totalShieldedBalance = SHIELDED,
                totalTransparentBalance = TRANSPARENT,
                spendableShieldedBalance = SHIELDED,
                pendingShieldedBalance = Zatoshi(0),
                isShieldedPending = false,
                isShieldingAvailable = true,
                shieldableTransparentBalance = TRANSPARENT,
            )
    }
}
