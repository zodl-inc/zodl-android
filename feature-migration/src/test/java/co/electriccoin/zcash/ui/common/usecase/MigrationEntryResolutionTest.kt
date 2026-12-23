package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.migration.MigrationNavigatorImpl
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.MigrationLiveReadout
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteArgs
import co.electriccoin.zcash.ui.screen.migration.progress.MigrationProgressArgs
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupArgs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * How the Move to Ironwood entry resolves where the Home banner would open: it waits for the Orchard balance when the
 * banner depends on it, and the navigator resolves it while the drawer animates out instead of after.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MigrationEntryResolutionTest {
    private val sdkAccount = Account.new(AccountUuid.new(ByteArray(16) { it.toByte() }))

    @Test
    fun aCompleteMigrationWaitsForTheOrchardBalanceInsteadOfStartingAtTheSetup() =
        runTest {
            val orchardBalance = MutableStateFlow<Zatoshi?>(null)
            val entry = async { source(zodl(), orchardBalance, MigrationState.Complete).entry() }
            runCurrent()
            assertFalse(entry.isCompleted)

            orchardBalance.value = Zatoshi(0)

            assertEquals(MigrationCompleteArgs(isResidueOnly = false), entry.await())
        }

    @Test
    fun aRunningMigrationResolvesWithoutTheOrchardBalance() =
        runTest {
            val running = MigrationState.InProgress(mockk(relaxed = true))

            val entry = source(zodl(), MutableStateFlow(null), running).entry()

            assertEquals(MigrationProgressArgs, entry)
        }

    @Test
    fun theStartOfferIsHiddenWhilePendingOrUnknownAndReturnsOnceCleared() =
        runTest {
            val pending = MutableStateFlow<Boolean?>(null)
            val source =
                source(
                    zodl(),
                    MutableStateFlow(Zatoshi(ORCHARD)),
                    MigrationState.NotStarted,
                    pending,
                    getOrchardMigrationSdk = mockk(),
                )
            val emissions = mutableListOf<MigrationHomeMessage?>()
            backgroundScope.launch { source.observe().toList(emissions) }
            runCurrent()
            assertNull(emissions.last())

            pending.value = false
            runCurrent()
            assertNotNull(emissions.last())

            pending.value = true
            runCurrent()
            assertNull(emissions.last())

            pending.value = false
            runCurrent()
            assertNotNull(emissions.last())
        }

    @Test
    fun theOrchardStartOfferIsHeldWhileTheSaplingBalanceIsUnloaded() =
        runTest {
            val source =
                source(
                    zodl(saplingBalance = null),
                    MutableStateFlow(Zatoshi(ORCHARD)),
                    MigrationState.NotStarted,
                    getOrchardMigrationSdk = mockk(),
                )
            val emissions = mutableListOf<MigrationHomeMessage?>()
            backgroundScope.launch { source.observe().toList(emissions) }
            runCurrent()

            assertNull(emissions.last())
        }

    @Test
    fun aRunningMigrationKeepsItsBannerWhilePending() =
        runTest {
            val running = MigrationState.InProgress(mockk(relaxed = true))
            val source = source(zodl(), MutableStateFlow(Zatoshi(ORCHARD)), running, MutableStateFlow(true))
            val emissions = mutableListOf<MigrationHomeMessage?>()
            backgroundScope.launch { source.observe().toList(emissions) }
            runCurrent()

            assertNotNull(emissions.last())
        }

    @Test
    fun noAccountResolvesToTheSetupAtOnce() =
        runTest {
            val entry = source(null, MutableStateFlow(null), MigrationState.Complete).entry()

            assertEquals(MigrationSetupArgs, entry)
        }

    @Test
    fun theNavigatorReplacesTheDrawerWithTheEntryOnceItIsResolved() =
        runTest {
            val router = mockk<NavigationRouter>(relaxed = true)
            val source = mockk<MigrationHomeMessageSourceImpl>()
            coEvery { source.entry() } coAnswers {
                delay(RESOLVE_MS)
                MigrationProgressArgs
            }

            launch { MigrationNavigatorImpl(router, source).replaceWithOrchardMigration() }
            advanceTimeBy(RESOLVE_MS - 1)
            verify(exactly = 0) { router.replace(*anyVararg()) }

            advanceTimeBy(2)

            verify(exactly = 1) { router.replace(MigrationProgressArgs) }
            verify(exactly = 0) { router.forward(*anyVararg()) }
        }

    private fun source(
        account: WalletAccount?,
        orchardBalance: MutableStateFlow<Zatoshi?>,
        migrationState: MigrationState,
        pending: MutableStateFlow<Boolean?> = MutableStateFlow(false),
        getOrchardMigrationSdk: GetOrchardMigrationSdkUseCase = mockk(relaxed = true),
    ) = MigrationHomeMessageSourceImpl(
        context = mockk(relaxed = true),
        accountDataSource =
            mockk<AccountDataSource> {
                every { selectedAccount } returns MutableStateFlow(account)
            },
        getOrchardMigrationSdk = getOrchardMigrationSdk,
        saplingMigrationGuard =
            mockk<SaplingMigrationGuard> {
                every { steppedAsideBalances } returns MutableStateFlow(emptyMap())
            },
        observePendingMigration =
            mockk<ObservePendingMigrationUseCase> {
                every { this@mockk(sdkAccount.accountUuid) } returns pending
            },
        observeMigrationLiveReadout =
            mockk<ObserveMigrationLiveReadoutUseCase> {
                every { this@mockk(any()) } returns
                    flowOf(
                        MigrationLiveReadout(
                            states = null,
                            estimatedTip = 0,
                            estimatedSecondsPerBlock = 0,
                            migrationState = migrationState,
                            hasOverdueTransfers = false,
                        )
                    )
            },
        getOrchardBalance =
            mockk<GetOrchardBalanceUseCase> {
                every { observe() } returns orchardBalance
            },
        walletSnapshotDataSource =
            mockk<WalletSnapshotDataSource> {
                every { observe() } returns MutableStateFlow(null)
            },
        hasSeenMigrationCompleteStorageProvider =
            mockk<HasSeenMigrationCompleteStorageProvider> {
                every { observe() } returns flowOf(false)
            },
        isBackgroundExecutionAvailableProvider = mockk(relaxed = true),
        navigationRouter = mockk(relaxed = true),
        migrationUpgradeNoticeStorageProvider =
            mockk<MigrationUpgradeNoticeStorageProvider> {
                every { observePendingForSelected() } returns flowOf(false)
            },
    )

    private fun zodl(saplingBalance: WalletBalance? = WalletBalance(Zatoshi(0), Zatoshi(0), Zatoshi(0))) =
        ZodlAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            saplingAddress = "s",
            orchardBalance = null,
            saplingBalance = saplingBalance,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = true,
            tpqBalance = TPQBalance.ZERO,
        )
}

private const val RESOLVE_MS = 300L
private const val ORCHARD = 100_000_000L
