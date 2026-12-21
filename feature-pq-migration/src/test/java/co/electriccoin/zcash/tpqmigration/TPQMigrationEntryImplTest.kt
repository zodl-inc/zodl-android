package co.electriccoin.zcash.tpqmigration

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountBalance
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.TEST_MIN_MOVABLE
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.minMovableOf
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.IsTPQBannerDismissedStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.common.spendablePoolsOf
import co.electriccoin.zcash.ui.common.testPools
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMoveState
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQAvailableUseCase
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQMovePendingUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedAccountBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQBalanceUseCase
import co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo.TPQMigrationAddressInfoArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.announcement.TPQMigrationAnnouncementArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsArgs
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TPQMigrationEntryImplTest {
    private val router = mockk<NavigationRouter>(relaxed = true)
    private val selection = TPQMigrationSelectionRepositoryImpl()
    private val sdkAccount = mockk<Account>()
    private val fakeSynchronizer =
        mockk<Synchronizer> { coEvery { getTPQAddress(any()) } returns TPQ_ADDRESS }

    private fun wallet(available: Long = 0L, pending: Long = 0L) =
        WalletBalance(Zatoshi(available), Zatoshi(pending), Zatoshi(0L))

    private fun balance(
        transparent: Long = 10_000_000L,
        sapling: WalletBalance = wallet(),
        orchard: WalletBalance = wallet(310_000_000L),
        ironwood: WalletBalance = wallet(),
        transparentSpendable: Zatoshi? = Zatoshi(transparent),
    ) = AccountBalance(sapling, orchard, ironwood, Zatoshi(transparent), unshieldedSpendable = transparentSpendable)

    @Suppress("LongParameterList")
    private fun entry(
        account: WalletAccount = zodl(),
        pools: BalancePools = testPools(),
        tpq: TPQBalance? = TPQBalance(Zatoshi(7L), Zatoshi(3L)),
        isAvailable: Boolean = true,
        accountBalance: AccountBalance? = balance(),
        dismissed: Boolean? = null,
        isMovePending: Boolean? = false,
        bannerStore: IsTPQBannerDismissedStorageProvider = bannerStoreOf(dismissed),
        isTPQMovePending: GetIsTPQMovePendingUseCase = pendingMoveOf(isMovePending),
    ) = TPQMigrationEntryImpl(
        navigationRouter = router,
        synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns fakeSynchronizer },
        spendablePools = spendablePoolsOf(pools),
        tpqBalance = mockk<GetTPQBalanceUseCase> { every { observe() } returns flowOf(tpq) },
        selectionRepository = selection,
        accountDataSource =
            mockk<AccountDataSource> {
                every { selectedAccount } returns MutableStateFlow(account)
                coEvery { getSelectedAccount() } returns account
            },
        isTPQAvailable = mockk<GetIsTPQAvailableUseCase> { every { observe() } returns flowOf(isAvailable) },
        selectedAccountBalance =
            mockk<GetSelectedAccountBalanceUseCase> { every { observe() } returns flowOf(accountBalance) },
        isBannerDismissed = bannerStore,
        getTPQMinMovable = minMovableOf(),
        isTPQMovePending = isTPQMovePending,
    )

    private fun bannerStoreOf(dismissed: Boolean?) =
        mockk<IsTPQBannerDismissedStorageProvider> {
            every { observe() } returns flowOf(dismissed)
            coEvery { store(any()) } just Runs
        }

    private fun pendingMoveOf(isMovePending: Boolean?) =
        mockk<GetIsTPQMovePendingUseCase> { every { observe() } returns flowOf(isMovePending) }

    private fun zodl() = mockk<ZodlAccount> { every { sdkAccount } returns this@TPQMigrationEntryImplTest.sdkAccount }

    @Test
    fun theMoreRowAndTheTileOpenSelectFundsAfterAPartialMove() =
        runBlocking<Unit> {
            selection.onShieldedToggled()

            entry(tpq = TPQBalance(Zatoshi(7L), Zatoshi(3L))).navigateToTPQMigration()

            verify(exactly = 1) { router.replace(TPQMigrationSelectFundsArgs) }
            verify(exactly = 0) { router.replace(TPQMigrationAnnouncementArgs) }
            verify(exactly = 0) { router.forward(any()) }
            assertEquals(false, selection.selection.value.includeShielded)
        }

    @Test
    fun theMoreRowAndTheTileOpenTheAnnouncementWhileTheTPQBalanceIsZero() =
        runBlocking<Unit> {
            entry(tpq = TPQBalance(Zatoshi(0L), Zatoshi(0L))).navigateToTPQMigration()

            verify(exactly = 1) { router.replace(TPQMigrationAnnouncementArgs) }
            verify(exactly = 0) { router.replace(TPQMigrationSelectFundsArgs) }
            verify(exactly = 0) { router.forward(any()) }
        }

    @Test
    fun opensTheAddressExplainer() {
        runBlocking { entry() }.navigateToAddressInfo()

        verify(exactly = 1) { router.forward(TPQMigrationAddressInfoArgs) }
    }

    @Test
    fun opensTheAnnouncementSheet() {
        entry().navigateToAnnouncement()

        verify(exactly = 1) { router.forward(TPQMigrationAnnouncementArgs) }
    }

    @Test
    fun theAddressComesFromTheSynchronizerForAZodlAccount() =
        runBlocking<Unit> {
            assertEquals(TPQ_ADDRESS, entry().getTPQAddress(zodl()))
            coVerify(exactly = 1) { fakeSynchronizer.getTPQAddress(sdkAccount) }
        }

    @Test
    fun theMoveStateHoldsTheTPQTotalWithPendingAndWhetherAnythingCanStillMove() =
        runBlocking<Unit> {
            assertEquals(TPQMoveState(Zatoshi(10L), hasMovableFunds = true), entry().observeMoveState().first())
        }

    @Test
    fun theMoveStateIsNullWhileTheTPQBalanceHasNotLoaded() =
        runBlocking<Unit> {
            assertNull(entry(tpq = null).observeMoveState().first())
        }

    @Test
    fun aPendingMoveHidesTheMoreRowTheMoveFundsButtonAndTheHomePrompt() =
        runBlocking<Unit> {
            val entry = entry(isMovePending = true)

            assertEquals(TPQMoveState(Zatoshi(10L), hasMovableFunds = false), entry.observeMoveState().first())
            assertEquals(false, entry.observeIsHomePromptVisible().first())
        }

    @Test
    fun onColdStartTheMoreRowTheMoveFundsButtonAndTheHomePromptWaitForTheTransactionList() =
        runBlocking<Unit> {
            val entry = entry(isMovePending = null)

            assertEquals(TPQMoveState(Zatoshi(10L), hasMovableFunds = false), entry.observeMoveState().first())
            assertEquals(false, entry.observeIsHomePromptVisible().first())
        }

    @Test
    fun aPendingMoveInTheTransactionListHidesTheMoreRowTheMoveFundsButtonAndTheHomePrompt() =
        runBlocking<Unit> {
            val pendingMove =
                SendTransaction.Pending(
                    TransactionId.new(ByteArray(TRANSACTION_ID_SIZE) { 1 }),
                    Zatoshi(10L),
                    null,
                    0,
                    null,
                    emptyList(),
                    mockk<TransactionOverview> { every { tpqReceived } returns Zatoshi(5L) },
                    null
                )
            val isTPQMovePending =
                GetIsTPQMovePendingUseCase(
                    transactionRepository =
                        mockk<TransactionRepository> { every { transactions } returns flowOf(listOf(pendingMove)) },
                    metadataRepository =
                        mockk<MetadataRepository> {
                            every { observeTransactionMetadata(any()) } returns
                                flowOf(TransactionMetadata(false, true, null, null))
                        },
                )
            val entry = entry(isTPQMovePending = isTPQMovePending)

            assertEquals(TPQMoveState(Zatoshi(10L), hasMovableFunds = false), entry.observeMoveState().first())
            assertEquals(false, entry.observeIsHomePromptVisible().first())
        }

    @Test
    fun spendableTPQFundsHideTheHomePromptWithoutWritingFromTheFlow() =
        runBlocking<Unit> {
            val store = bannerStoreOf(dismissed = null)
            val withTPQ =
                AccountBalance(
                    wallet(),
                    wallet(310_000_000L),
                    wallet(),
                    Zatoshi(10_000_000L),
                    TPQBalance(spendable = Zatoshi(5L), pending = Zatoshi(0L))
                )

            val isVisible = entry(accountBalance = withTPQ, bannerStore = store).observeIsHomePromptVisible().first()
            assertEquals(false, isVisible)
            coVerify(exactly = 0) { store.store(any()) }
        }

    @Test
    fun theMoveStateIsNullBeforeNu8() =
        runBlocking<Unit> {
            assertNull(entry(isAvailable = false).observeMoveState().first())
        }

    @Test
    fun nothingLeftToMoveKeepsTheTileButHasNoMovableFunds() =
        runBlocking<Unit> {
            val empty = testPools(transparent = 0L, orchard = 0L, sapling = 0L, ironwood = 0L)

            assertEquals(
                TPQMoveState(Zatoshi(10L), hasMovableFunds = false),
                entry(pools = empty).observeMoveState().first()
            )
        }

    @Test
    fun anIronwoodOnlyWalletStillHasMovableFundsForTheMoreRowAndTheTile() =
        runBlocking<Unit> {
            val ironwoodOnly = testPools(transparent = 0L, orchard = 0L, sapling = 0L, ironwood = 100_000_000L)

            assertEquals(true, entry(pools = ironwoodOnly).observeMoveState().first()?.hasMovableFunds)
        }

    @Test
    fun aDustOnlyWalletGetsNoMoreRowAndNoMoveFundsButton() =
        runBlocking<Unit> {
            val dust =
                testPools(
                    transparent = TEST_MIN_MOVABLE.value - 1,
                    orchard = TEST_MIN_MOVABLE.value / 2,
                    sapling = 0L,
                    ironwood = TEST_MIN_MOVABLE.value / 2 - 1
                )

            assertEquals(false, entry(pools = dust).observeMoveState().first()?.hasMovableFunds)
        }

    @Test
    fun transparentAtTheThresholdIsEnoughForTheMoreRowAndTheTile() =
        runBlocking<Unit> {
            val transparentOnly = testPools(transparent = TEST_MIN_MOVABLE.value, orchard = 0L, sapling = 0L)

            assertEquals(true, entry(pools = transparentOnly).observeMoveState().first()?.hasMovableFunds)
        }

    @Test
    fun shieldedPoolsReachingTheThresholdTogetherAreEnoughForTheMoreRowAndTheTile() =
        runBlocking<Unit> {
            val part = TEST_MIN_MOVABLE.value / 3 + 1
            val spread = testPools(transparent = 0L, orchard = part, sapling = part, ironwood = part)

            assertEquals(true, entry(pools = spread).observeMoveState().first()?.hasMovableFunds)
        }

    @Test
    fun shieldedPoolsAtExactlyTheThresholdTogetherAreEnoughForTheMoreRowAndTheTile() =
        runBlocking<Unit> {
            val third = TEST_MIN_MOVABLE.value / 3
            val exact =
                testPools(
                    transparent = 0L,
                    orchard = third,
                    sapling = third,
                    ironwood = TEST_MIN_MOVABLE.value - 2 * third
                )

            assertEquals(true, entry(pools = exact).observeMoveState().first()?.hasMovableFunds)
        }

    @Test
    fun homePromptShowsForAConfirmedWalletWithAMovableBalance() =
        runBlocking<Unit> {
            assertEquals(true, entry().observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesForAnIronwoodOnlyWallet() =
        runBlocking<Unit> {
            val ironwoodOnly = balance(transparent = 0L, orchard = wallet(), ironwood = wallet(100_000_000L))

            assertEquals(false, entry(accountBalance = ironwoodOnly).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesWhileFundsArePending() =
        runBlocking<Unit> {
            val pending = balance(orchard = wallet(310_000_000L, pending = 5L))

            assertEquals(false, entry(accountBalance = pending).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesForABalanceTooSmallToMove() =
        runBlocking<Unit> {
            val dust = balance(transparent = 1_000L, orchard = wallet(1_000L), sapling = wallet(1_000L))

            assertEquals(false, entry(accountBalance = dust).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptShowsForTransparentAloneAtTheThreshold() =
        runBlocking<Unit> {
            val transparentOnly = balance(transparent = TEST_MIN_MOVABLE.value, orchard = wallet())

            assertEquals(true, entry(accountBalance = transparentOnly).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesForTransparentAloneJustBelowTheThreshold() =
        runBlocking<Unit> {
            val transparentOnly = balance(transparent = TEST_MIN_MOVABLE.value - 1, orchard = wallet())

            assertEquals(false, entry(accountBalance = transparentOnly).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesForTransparentAboveTheThresholdWhileItsSpendableValueIsUnknown() =
        runBlocking<Unit> {
            val unknown =
                balance(transparent = TEST_MIN_MOVABLE.value * 10, orchard = wallet(), transparentSpendable = null)

            assertEquals(false, entry(accountBalance = unknown).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptCountsOnlyTheSpendableTransparentValue() =
        runBlocking<Unit> {
            val belowSpendable =
                balance(
                    transparent = TEST_MIN_MOVABLE.value * 10,
                    orchard = wallet(),
                    transparentSpendable = Zatoshi(TEST_MIN_MOVABLE.value - 1)
                )

            assertEquals(false, entry(accountBalance = belowSpendable).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptShowsForSaplingAndOrchardAtExactlyTheThreshold() =
        runBlocking<Unit> {
            val half = TEST_MIN_MOVABLE.value / 2
            val exact =
                balance(
                    transparent = 0L,
                    orchard = wallet(half),
                    sapling = wallet(TEST_MIN_MOVABLE.value - half)
                )

            assertEquals(true, entry(accountBalance = exact).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesForSaplingAndOrchardJustBelowTheThreshold() =
        runBlocking<Unit> {
            val half = TEST_MIN_MOVABLE.value / 2
            val below =
                balance(
                    transparent = 0L,
                    orchard = wallet(half),
                    sapling = wallet(TEST_MIN_MOVABLE.value - half - 1)
                )

            assertEquals(false, entry(accountBalance = below).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptShowsForSaplingAndOrchardTogether() =
        runBlocking<Unit> {
            val part = TEST_MIN_MOVABLE.value / 2 + 1
            val together = balance(transparent = 0L, orchard = wallet(part), sapling = wallet(part))

            assertEquals(true, entry(accountBalance = together).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptDoesNotAddTransparentToTheShieldedPools() =
        runBlocking<Unit> {
            val part = TEST_MIN_MOVABLE.value / 2 + 1
            val split = balance(transparent = part, orchard = wallet(part), sapling = wallet(0L))

            assertEquals(false, entry(accountBalance = split).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptNeverCountsIronwood() =
        runBlocking<Unit> {
            val part = TEST_MIN_MOVABLE.value / 2 + 1
            val withIronwood = balance(transparent = 0L, orchard = wallet(part), ironwood = wallet(part))

            assertEquals(false, entry(accountBalance = withIronwood).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesWhenSaplingAndOrchardStayBelowTheThreshold() =
        runBlocking<Unit> {
            val small = balance(transparent = 0L, orchard = wallet(15_000L), sapling = wallet(15_000L))

            assertEquals(false, entry(accountBalance = small).observeIsHomePromptVisible().first())
        }

    @Test
    fun homePromptHidesBeforeNu8AndOnceItWasDismissed() =
        runBlocking<Unit> {
            assertEquals(false, entry(isAvailable = false).observeIsHomePromptVisible().first())
            assertEquals(false, entry(dismissed = true).observeIsHomePromptVisible().first())
        }

    @Test
    fun aCompletedMoveAndNotNowDismissTheHomePromptForGood() =
        runBlocking<Unit> {
            val store =
                mockk<IsTPQBannerDismissedStorageProvider> {
                    every { observe() } returns flowOf(null)
                    coEvery { store(any()) } just Runs
                }
            val entry = entryWith(store)

            entry.onMoveCompleted()
            entry.onAnnouncementDismissed()

            coVerify(timeout = 2_000, atLeast = 2) { store.store(true) }
        }

    private fun entryWith(store: IsTPQBannerDismissedStorageProvider) =
        TPQMigrationEntryImpl(
            navigationRouter = router,
            synchronizerProvider = mockk(),
            spendablePools = spendablePoolsOf(),
            tpqBalance = mockk(),
            selectionRepository = selection,
            accountDataSource = mockk(),
            isTPQAvailable = mockk(),
            selectedAccountBalance = mockk(),
            isBannerDismissed = store,
            getTPQMinMovable = minMovableOf(),
            isTPQMovePending = pendingMoveOf(isMovePending = false),
        )

    /** Keystone, Ledger and view-only accounts do not get the PQ migration: nothing is requested, shown or counted. */
    @Test
    fun everyEntryPointIsHiddenForKeystoneLedgerAndViewOnlyAccounts() =
        runBlocking<Unit> {
            listOf<WalletAccount>(mockk<KeystoneAccount>(), mockk<LedgerAccount>(), mockk<ViewOnlyAccount>())
                .forEach { account ->
                    val entry = entry(account = account)

                    assertNull(entry.getTPQAddress(account), "address for $account")
                    assertNull(entry.observeMoveState().first(), "move state for $account")
                    assertEquals(false, entry.observeIsHomePromptVisible().first(), "prompt for $account")
                }
            coVerify(exactly = 0) { fakeSynchronizer.getTPQAddress(any()) }
        }

    private companion object {
        const val TPQ_ADDRESS = "tu1pqaddress"
        const val TRANSACTION_ID_SIZE = 32
    }
}
