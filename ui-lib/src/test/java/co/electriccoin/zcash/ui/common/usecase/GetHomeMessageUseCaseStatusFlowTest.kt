package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.MessageAvailabilityDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.HomeMessageCacheRepository
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus
import co.electriccoin.zcash.ui.common.repository.walletConnectionStatusFlow
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MOB-2338: the whole [GetHomeMessageUseCase] over the real connection status, on virtual time: what the wallet's
 * status hides, what it leaves alone, and that it does not use up the opt-in messages. Each message appears one second
 * (the debounce) after its status.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GetHomeMessageUseCaseStatusFlowTest {
    private object FakeMigrationMessage : MigrationHomeMessage()

    private val snapshot = MutableStateFlow<WalletSnapshot?>(null)
    private val network = MutableStateFlow(NetworkState.ONLINE)
    private val account = MutableStateFlow<WalletAccount?>(null)
    private val backup = MutableStateFlow<WalletBackupData>(WalletBackupData.Unavailable)
    private val migration = MutableStateFlow<MigrationHomeMessage?>(null)
    private val coinholderPolling = MutableStateFlow(false)
    private val crashReporting = MutableStateFlow<Boolean?>(false)
    private val ohttpOptIn = MutableStateFlow(false)
    private val exchangeRate = MutableStateFlow<ExchangeRateState>(mockk<ExchangeRateState.Data>())
    private val messageAvailability =
        mockk<MessageAvailabilityDataSource>(relaxed = true) { every { canShowShieldMessage } returns flowOf(true) }
    private val cache = FakeCache()
    private val seen = mutableListOf<HomeMessageData?>()

    private val urgentBackup = WalletBackupData.Available(WalletBackupLockoutDuration.TWO_DAYS)

    @Test
    fun `without a wallet nothing shows`() =
        runTest {
            ohttpOptIn.value = true
            start()
            step(60_000)
            assertTrue(seen.all { it == null }, "$seen")
        }

    @Test
    fun `a brief catch-up keeps shield funds with its button disabled until the sync shows`() =
        runTest {
            account.value = shieldableAccount()
            snapshot.value = synced()
            start()
            assertEquals(HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = true), seen.last())

            snapshot.value = syncing()
            step(4_500)
            assertEquals(HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = false), seen.last())
            step(1_000)
            assertEquals(HomeMessageData.Syncing(progress = 50f), seen.last())

            snapshot.value = synced()
            step(2_000)
            assertEquals(
                listOf<HomeMessageData?>(
                    HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = true),
                    HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = false),
                    HomeMessageData.Syncing(progress = 50f),
                    HomeMessageData.ShieldFunds(AMOUNT, isShieldEnabled = true),
                ),
                seen
            )
        }

    @Test
    fun `shield funds shows only the transparent funds that are not locked`() =
        runTest {
            account.value =
                zodlAccount(transparent = AMOUNT.value, transparentLocked = LOCKED.value)
            snapshot.value = synced()
            start()

            assertEquals(HomeMessageData.ShieldFunds(AMOUNT - LOCKED, isShieldEnabled = true), seen.last())
        }

    @Test
    fun `shield funds, migration and the opt-ins wait until the wallet is ready`() =
        runTest {
            account.value = shieldableAccount()
            migration.value = FakeMigrationMessage
            ohttpOptIn.value = true
            snapshot.value = connecting()
            start()
            assertNull(seen.last())
            step(1_000)
            assertIs<HomeMessageData.Connecting>(seen.last())

            snapshot.value = synced()
            step(2_000)
            assertEquals(FakeMigrationMessage, seen.last(), "migration goes before shield funds")
            migration.value = null
            step(2_000)
            assertIs<HomeMessageData.ShieldFunds>(seen.last())
        }

    @Test
    fun `a due backup waits for connecting and syncing, then outranks everything else`() =
        runTest {
            backup.value = urgentBackup
            account.value = shieldableAccount()
            migration.value = FakeMigrationMessage
            ohttpOptIn.value = true
            coinholderPolling.value = true
            snapshot.value = connecting()
            start()
            assertNull(seen.last())
            step(1_000)
            assertIs<HomeMessageData.Connecting>(seen.last())

            snapshot.value = syncing()
            step(3_000)
            assertIs<HomeMessageData.Syncing>(seen.last())
            snapshot.value = synced()
            step(1_000)
            assertEquals(HomeMessageData.Backup, seen.last())
            assertEquals(1, seen.count { it == HomeMessageData.Backup })
        }

    @Test
    fun `a due backup steps aside for a problem and an error and returns once they are over`() =
        runTest {
            backup.value = urgentBackup
            snapshot.value = synced()
            start()
            assertEquals(HomeMessageData.Backup, seen.last())

            network.value = NetworkState.NONE
            step(1_000)
            assertEquals(HomeMessageData.Disconnected(ConnectionProblem.OFFLINE), seen.last())
            network.value = NetworkState.ONLINE
            step(1_000)
            assertEquals(HomeMessageData.Backup, seen.last())

            snapshot.value = synced().copy(synchronizerError = SynchronizerError.Critical(cause = null))
            step(1_000)
            assertIs<HomeMessageData.Error>(seen.last())
            snapshot.value = synced()
            step(1_000)
            assertEquals(HomeMessageData.Backup, seen.last())
        }

    @Test
    fun `a brief catch-up keeps the backup reminder on screen`() =
        runTest {
            backup.value = urgentBackup
            snapshot.value = synced()
            start()
            repeat(3) {
                snapshot.value = syncing()
                step(3_500)
                snapshot.value = synced()
                step(10_000)
            }
            assertEquals(listOf<HomeMessageData?>(HomeMessageData.Backup), seen.distinct())
        }

    @Test
    fun `a missing network shows after the debounce alone, also over a synced wallet`() =
        runTest {
            snapshot.value = synced()
            start()
            network.value = NetworkState.NONE
            step(1_000)
            assertEquals(HomeMessageData.Disconnected(ConnectionProblem.OFFLINE), seen.last())
        }

    @Test
    fun `a launch that shows connecting and syncing does not suppress the opt-ins`() =
        runTest {
            ohttpOptIn.value = true
            snapshot.value = connecting()
            start()
            step(3_000)
            assertIs<HomeMessageData.Connecting>(seen.last())
            snapshot.value = syncing()
            step(2_000)
            assertIs<HomeMessageData.Syncing>(seen.last())
            verify(exactly = 0) { messageAvailability.onMessageShown() }

            snapshot.value = synced()
            step(2_000)
            assertEquals(HomeMessageData.OhttpOptIn, seen.last())
            verify { messageAvailability.onMessageShown() }
        }

    @Test
    fun `an opt-in returns after an outage, delays included`() =
        runTest {
            ohttpOptIn.value = true
            snapshot.value = synced()
            start()
            assertEquals(HomeMessageData.OhttpOptIn, seen.last())

            snapshot.value = synced().copy(status = Synchronizer.Status.DISCONNECTED)
            step(3_000)
            assertNull(seen.last())
            step(4_000)
            assertEquals(HomeMessageData.Reconnecting, seen.last())
            snapshot.value = synced()
            step(2_000)
            assertEquals(HomeMessageData.OhttpOptIn, seen.last())
        }

    @Test
    fun `one opt-in still follows another only on a new foreground, a status in between or not`() =
        runTest {
            crashReporting.value = null
            ohttpOptIn.value = true
            snapshot.value = synced()
            start()
            assertEquals(HomeMessageData.CrashReport, seen.last())

            crashReporting.value = false
            step(2_000)
            assertNull(seen.last())
            snapshot.value = syncing()
            step(6_000)
            assertIs<HomeMessageData.Syncing>(seen.last())
            snapshot.value = synced()
            step(2_000)
            assertNull(seen.last())
        }

    @Test
    fun `shield funds and an error keep suppressing the opt-ins`() =
        runTest {
            ohttpOptIn.value = true
            snapshot.value = synced().copy(synchronizerError = SynchronizerError.Critical(cause = null))
            start()
            assertIs<HomeMessageData.Error>(seen.last())
            snapshot.value = synced()
            step(2_000)
            assertNull(seen.last())
        }

    @Test
    fun `a paused currency conversion is not offered again`() =
        runTest {
            exchangeRate.value = ExchangeRateState.OptIn
            snapshot.value = synced()
            start()
            assertEquals(HomeMessageData.EnableCurrencyConversion, seen.last())

            exchangeRate.value = ExchangeRateState.Paused
            step(2_000)
            assertNull(seen.last())
        }

    private fun TestScope.step(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    /** Starts collecting and lets the debounce and the first two seconds pass. */
    private fun TestScope.start() {
        val connectionStatus = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)
        backgroundScope.launch {
            walletConnectionStatusFlow(snapshot, network, flowOf(false), flowOf(true), testTimeSource)
                .collect { next -> connectionStatus.update { next } }
        }
        runCurrent()
        val snapshots = mockk<WalletSnapshotDataSource> { every { observe() } returns snapshot }
        val accounts = mockk<AccountDataSource> { every { selectedAccount } returns account }
        val useCase =
            GetHomeMessageUseCase(
                walletBackupMessageUseCase = mockk { every { observe() } returns backup },
                crashReportingStorageProvider = mockk { every { observe() } returns crashReporting },
                walletSnapshotDataSource = snapshots,
                getIsShieldReady =
                    GetIsShieldReadyUseCase(accounts, snapshots, GetIsWalletSyncingUseCase(snapshots)),
                exchangeRateRepository =
                    mockk { every { state } returns exchangeRate },
                accountDataSource = accounts,
                messageAvailabilityDataSource = messageAvailability,
                cache = cache,
                migrationHomeMessageSource = mockk { every { observe() } returns migration },
                votingHomeMessageSource =
                    mockk { every { observeIsCoinholderPollingMessageVisible() } returns coinholderPolling },
                observeOhttpOptInVisible = mockk { every { this@mockk() } returns ohttpOptIn },
                walletConnectionStatusRepository = mockk { every { status } returns connectionStatus },
                tpqMigrationEntry = mockk { every { observeIsHomePromptVisible() } returns flowOf(false) },
                isTorEnabledStorageProvider = mockk { every { observe() } returns flowOf(false) },
            )
        backgroundScope.launch { useCase.observe().collect { seen += it } }
        step(2_000)
    }

    private fun shieldableAccount(): WalletAccount =
        mockk {
            every { shieldableTransparentBalance } returns AMOUNT
            every { spendableShieldedBalance } returns Zatoshi(0)
            every { isSpendable } returns true
            every { isShieldingAvailable } returns true
        }

    private fun connecting() = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = false)

    private fun syncing() = snapshot(Synchronizer.Status.SYNCING, isChainTipFresh = true)

    private fun synced() = snapshot(Synchronizer.Status.SYNCED, isChainTipFresh = true)

    private fun snapshot(
        status: Synchronizer.Status,
        isChainTipFresh: Boolean
    ) = WalletSnapshot(
        status = status,
        progress = PercentDecimal(0.5f),
        synchronizerError = null,
        isSpendable = true,
        restoringState = WalletRestoringState.SYNCING,
        isChainTipFresh = isChainTipFresh,
    )

    private class FakeCache : HomeMessageCacheRepository {
        override var lastShownMessage: HomeMessageData? = null
        override var lastMessage: HomeMessageData? = null

        override fun init() = Unit

        override fun reset() = Unit
    }

    private companion object {
        val AMOUNT = Zatoshi(500_000)
        val LOCKED = Zatoshi(200_000)
    }
}
