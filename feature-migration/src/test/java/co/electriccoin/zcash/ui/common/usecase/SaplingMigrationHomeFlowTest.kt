package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationLiveReadout
import co.electriccoin.zcash.ui.common.repository.SaplingLeftoverHomeMessageData
import co.electriccoin.zcash.ui.common.repository.SaplingMigrationHomeMessageData
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Home banner over time for a wallet holding Sapling funds, with the real source, guard and pending-migration
 * reader. Only the wallet and engine reads underneath them are synthetic.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SaplingMigrationHomeFlowTest {
    private val sdkAccount = Account.new(AccountUuid.new(ByteArray(16) { it.toByte() }))
    private val otherAccountUuid = AccountUuid.new(ByteArray(16) { (it + 1).toByte() })
    private val keyId = sdkAccount.accountUuid.toStorageKeyId()

    private val selected = MutableStateFlow<WalletAccount?>(null)
    private val accounts = MutableStateFlow<List<WalletAccount>?>(null)
    private val orchardBalance = MutableStateFlow<Zatoshi?>(null)
    private val pending = MutableStateFlow(false)
    private val otherPending = MutableStateFlow(false)

    @Test
    fun aPendingSaplingMoveHidesBothOffersAndOnceMinedOffersOrchardWithoutACompletion() =
        runTest {
            balances(sapling = SAPLING, orchard = ORCHARD)
            val emissions = collectBanner()
            assertEquals(saplingOffer(), emissions.last())

            pending.value = true
            runCurrent()
            assertNull(emissions.last())

            // The spend is visible in the balance before the transaction is mined.
            balances(sapling = 0L, orchard = ORCHARD)
            runCurrent()
            assertNull(emissions.last())

            pending.value = false
            runCurrent()

            assertEquals(MigrationHomeMessageData(isRunActive = false), emissions.last())
            assertTrue(emissions.filterIsInstance<MigrationHomeMessageData>().none { it.isComplete })
        }

    @Test
    fun anOrchardFreeWalletIsOfferedTheSaplingMoveAndNothingAfterIt() =
        runTest {
            balances(sapling = SAPLING, orchard = 0L)
            val emissions = collectBanner()
            assertEquals(saplingOffer(), emissions.last())

            pending.value = true
            runCurrent()
            balances(sapling = 0L, orchard = 0L)
            pending.value = false
            runCurrent()

            assertNull(emissions.last())
            assertTrue(emissions.none { it is MigrationHomeMessageData })
        }

    @Test
    fun incomingFundsAndAnotherAccountsPendingMoveDoNotHideAnEligibleBalance() =
        runTest {
            balances(sapling = SAPLING, orchard = ORCHARD)
            val emissions = collectBanner()

            otherPending.value = true
            balances(sapling = SAPLING, orchard = ORCHARD, incoming = 500_000L)
            runCurrent()

            assertEquals(saplingOffer(), emissions.last())
        }

    @Test
    fun steppingAsideFallsThroughToTheOrchardResidueAndRefusesReEntry() =
        runTest {
            balances(sapling = SAPLING, orchard = RESIDUE)
            val guard = guard()
            val emissions = collectBanner(guard)
            assertEquals(saplingOffer(), emissions.last())

            guard.stepAside(keyId, SAPLING)
            runCurrent()

            assertEquals(
                MigrationHomeMessageData(
                    isRunActive = false,
                    isComplete = true,
                    isResidueOnly = true,
                    residualBalanceZatoshi = RESIDUE,
                ),
                emissions.last(),
            )
            val error = assertFailsWith<SaplingMigrationIneligibleException> { guard.requireEligible(keyId) }
            assertEquals(SaplingMigrationIneligibility.STEPPED_ASIDE, error.reason)
        }

    @Test
    fun aLeftoverRanksAheadOfTheOrchardStartAndResidue() =
        runTest {
            listOf(ORCHARD, RESIDUE).forEach { orchard ->
                balances(sapling = LEFTOVER, orchard = orchard, ironwood = IRONWOOD)

                assertEquals(saplingLeftover(), collectBanner().last())
            }
        }

    @Test
    fun aLeftoverGrowingIntoAnOfferIsReplacedByIt() =
        runTest {
            balances(sapling = LEFTOVER, orchard = ORCHARD, ironwood = IRONWOOD)
            val emissions = collectBanner()

            balances(sapling = SAPLING, orchard = ORCHARD, ironwood = IRONWOOD)
            runCurrent()

            assertEquals(saplingOffer(), emissions.last())
        }

    @Test
    fun aPendingMigrationHidesTheLeftover() =
        runTest {
            balances(sapling = LEFTOVER, orchard = 0L, ironwood = IRONWOOD)
            val emissions = collectBanner()
            assertEquals(saplingLeftover(), emissions.last())

            pending.value = true
            runCurrent()

            assertNull(emissions.last())
        }

    @Test
    fun aSmallSaplingBalanceWithoutIronwoodLeavesTheOrchardStart() =
        runTest {
            balances(sapling = LEFTOVER, orchard = ORCHARD)

            assertEquals(MigrationHomeMessageData(isRunActive = false), collectBanner().last())
        }

    @Test
    fun aLockedLeftoverGivesWayToOrchardAndALaterDepositOfTheSameAmountIsALeftoverAgain() =
        runTest {
            balances(sapling = LEFTOVER, orchard = ORCHARD, ironwood = IRONWOOD)
            val guard = guard()
            val emissions = collectBanner(guard)

            guard.stepAside(keyId, LEFTOVER)
            runCurrent()
            assertEquals(MigrationHomeMessageData(isRunActive = false), emissions.last())

            balances(sapling = 0L, orchard = ORCHARD, ironwood = IRONWOOD)
            runCurrent()
            assertEquals(MigrationHomeMessageData(isRunActive = false), emissions.last())

            balances(sapling = LEFTOVER, orchard = ORCHARD, ironwood = IRONWOOD)
            runCurrent()
            assertEquals(saplingLeftover(), emissions.last())
        }

    private fun saplingLeftover() = SaplingLeftoverHomeMessageData(accountKeyId = keyId, availableZatoshi = LEFTOVER)

    private fun saplingOffer() = SaplingMigrationHomeMessageData(accountKeyId = keyId, availableZatoshi = SAPLING)

    private fun balances(
        sapling: Long,
        orchard: Long,
        incoming: Long = 0L,
        ironwood: Long = 0L,
    ) {
        val account =
            ZodlAccount(
                sdkAccount = sdkAccount,
                unifiedAddress = "u",
                transparentAddress = "t",
                saplingAddress = "s",
                orchardBalance = balance(orchard),
                saplingBalance = balance(sapling, incoming),
                ironwoodBalance = balance(ironwood),
                transparentBalance = Zatoshi(0L),
                isSelected = true,
                tpqBalance = TPQBalance.ZERO,
            )
        selected.value = account
        accounts.value = listOf(account)
        orchardBalance.value = Zatoshi(orchard)
    }

    private fun balance(
        available: Long,
        valuePending: Long = 0L,
    ) = WalletBalance(
        available = Zatoshi(available),
        changePending = Zatoshi(0L),
        valuePending = Zatoshi(valuePending),
        locked = Zatoshi(0L),
    )

    private val sdk =
        mockk<OrchardMigrationSdk> {
            coEvery { getMigrationTransferStates() } returns null
            coEvery { estimatedChainTip() } returns 100L
            coEvery { estimatedSecondsPerBlock() } returns 75L
            coEvery { getMigrationStateUnreconciled() } returns MigrationState.NotStarted
            coEvery { migrationDustThresholdZatoshi() } returns DUST
            coEvery { migratableOrchardTotal() } answers { orchardBalance.value?.value ?: 0L }
            every { nu7ActivationHeight } returns 0L
        }

    private val getSdk =
        mockk<GetOrchardMigrationSdkUseCase> {
            coEvery { this@mockk() } returns sdk
            coEvery { this@mockk(keyId) } returns sdk
        }

    private val observePendingMigration =
        ObservePendingMigrationUseCase(
            mockk<SynchronizerProvider> {
                val wallet =
                    mockk<Synchronizer> {
                        every { hasPendingMigration(sdkAccount.accountUuid) } returns pending
                        every { hasPendingMigration(otherAccountUuid) } returns otherPending
                    }
                every { synchronizer } returns MutableStateFlow(wallet)
                coEvery { getSynchronizerOrNull() } returns wallet
            }
        )

    private val accountDataSource =
        mockk<AccountDataSource> {
            every { selectedAccount } returns selected
            every { allAccounts } returns accounts
        }

    private val walletSnapshot =
        mockk<WalletSnapshotDataSource> {
            val snapshot = mockk<WalletSnapshot> { every { status } returns Synchronizer.Status.SYNCED }
            every { observe() } returns MutableStateFlow(snapshot)
        }

    private val hasSeenComplete =
        mockk<HasSeenMigrationCompleteStorageProvider> {
            every { observe() } returns flowOf(false)
            coEvery { get() } returns false
        }

    private val upgradeNotice =
        mockk<MigrationUpgradeNoticeStorageProvider> {
            every { observePendingForSelected() } returns flowOf(false)
        }

    private fun guard() =
        SaplingMigrationGuard(
            accountDataSource = accountDataSource,
            walletSnapshotDataSource = walletSnapshot,
            getOrchardMigrationSdk = getSdk,
            hasSeenMigrationCompleteStorageProvider = hasSeenComplete,
            migrationUpgradeNoticeStorageProvider = upgradeNotice,
            observePendingMigration = observePendingMigration,
        )

    private fun TestScope.collectBanner(guard: SaplingMigrationGuard = guard()): List<MigrationHomeMessage?> {
        val source =
            MigrationHomeMessageSourceImpl(
                context = mockk(relaxed = true),
                accountDataSource = accountDataSource,
                getOrchardMigrationSdk = getSdk,
                observeMigrationLiveReadout =
                    mockk<ObserveMigrationLiveReadoutUseCase> {
                        every { this@mockk(keyId) } returns
                            flowOf(
                                MigrationLiveReadout(
                                    states = null,
                                    estimatedTip = 0,
                                    estimatedSecondsPerBlock = 0,
                                    migrationState = MigrationState.NotStarted,
                                    hasOverdueTransfers = false,
                                )
                            )
                    },
                getOrchardBalance =
                    mockk<GetOrchardBalanceUseCase> {
                        every { observe() } returns orchardBalance
                    },
                walletSnapshotDataSource = walletSnapshot,
                hasSeenMigrationCompleteStorageProvider = hasSeenComplete,
                isBackgroundExecutionAvailableProvider = mockk(relaxed = true),
                navigationRouter = mockk(relaxed = true),
                migrationUpgradeNoticeStorageProvider = upgradeNotice,
                saplingMigrationGuard = guard,
                observePendingMigration = observePendingMigration,
            )
        val emissions = mutableListOf<MigrationHomeMessage?>()
        backgroundScope.launch { source.observe().toList(emissions) }
        runCurrent()
        return emissions
    }
}

private const val SAPLING = 2_000_000L
private const val LEFTOVER = 500_000L
private const val IRONWOOD = 100_000_000L
private const val ORCHARD = 100_000_000L
private const val RESIDUE = 500_000L
private const val DUST = 10_000L
