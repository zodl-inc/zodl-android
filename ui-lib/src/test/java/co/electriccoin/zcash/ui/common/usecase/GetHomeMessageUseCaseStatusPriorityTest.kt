package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.PercentDecimal
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.RuntimeMessage
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * MOB-2338: [walletStatusMessageFor] picks the connection, error or sync message, and [createHomeMessage] ranks it
 * above everything else and holds the other messages back until the wallet is up to date.
 */
class GetHomeMessageUseCaseStatusPriorityTest {
    private object FakeMigrationMessage : MigrationHomeMessage()

    private val shieldFunds = HomeMessageData.ShieldFunds(Zatoshi(100_000))

    private fun snapshot(
        status: Synchronizer.Status = Synchronizer.Status.SYNCING,
        restoringState: WalletRestoringState = WalletRestoringState.SYNCING,
        synchronizerError: SynchronizerError? = null,
    ) = WalletSnapshot(
        status = status,
        progress = PercentDecimal(0.25f),
        synchronizerError = synchronizerError,
        isSpendable = true,
        restoringState = restoringState,
        isChainTipFresh = true,
    )

    private val errorSnapshot = snapshot(synchronizerError = SynchronizerError.Critical(cause = null))

    private fun statusMessage(
        connection: WalletConnectionStatus,
        snapshot: WalletSnapshot? = snapshot(),
        isTorEnabled: Boolean? = false,
    ) = walletStatusMessageFor(
        connection = connection,
        snapshot = snapshot,
        someBalance = true,
        isTorEnabled = isTorEnabled,
    )

    private fun homeMessage(
        statusMessage: RuntimeMessage? = null,
        isUpToDate: Boolean = true,
        backup: WalletBackupData = WalletBackupData.Unavailable,
        migration: MigrationHomeMessage? = null,
        shieldFunds: HomeMessageData.ShieldFunds? = null,
        isCoinholderPollingVisible: Boolean = false,
        isTorVisible: Boolean = false,
        isCurrencyConversionEnabled: Boolean = false,
        isCrashReportingVisible: Boolean = false,
        isOhttpOptInVisible: Boolean = false,
    ) = createHomeMessage(
        statusMessage = statusMessage,
        isUpToDate = isUpToDate,
        backup = backup,
        migration = migration,
        shieldFunds = shieldFunds,
        isCoinholderPollingVisible = isCoinholderPollingVisible,
        isTorVisible = isTorVisible,
        isCurrencyConversionEnabled = isCurrencyConversionEnabled,
        isCrashReportingVisible = isCrashReportingVisible,
        isOhttpOptInVisible = isOhttpOptInVisible,
    )

    @Test
    fun `no internet and disconnected outrank a synchronizer error`() {
        assertEquals(HomeMessageData.NoInternet, statusMessage(WalletConnectionStatus.NoInternet, errorSnapshot))
        assertEquals(HomeMessageData.Disconnected, statusMessage(WalletConnectionStatus.Disconnected, errorSnapshot))
    }

    @Test
    fun `a synchronizer error shows at once and outranks connecting, reconnecting and the sync`() {
        val connections =
            listOf(
                WalletConnectionStatus.Pending,
                WalletConnectionStatus.Connecting(isStillConnecting = false),
                WalletConnectionStatus.Reconnecting,
                WalletConnectionStatus.SyncRunning,
                WalletConnectionStatus.UpToDate,
            )
        for (connection in connections) {
            assertIs<HomeMessageData.Error>(statusMessage(connection, errorSnapshot), "$connection")
        }
    }

    @Test
    fun `a processor error caused by cancellation is not shown`() {
        val cancelled = snapshot(synchronizerError = SynchronizerError.Processor(CancellationException()))
        assertNull(statusMessage(WalletConnectionStatus.Pending, cancelled))
        assertEquals(HomeMessageData.Reconnecting, statusMessage(WalletConnectionStatus.Reconnecting, cancelled))
    }

    @Test
    fun `connecting carries whether it goes over Tor`() {
        assertEquals(
            HomeMessageData.Connecting(isStillConnecting = false, isOverTor = false),
            statusMessage(WalletConnectionStatus.Connecting(isStillConnecting = false), isTorEnabled = false)
        )
        assertEquals(
            HomeMessageData.Connecting(isStillConnecting = true, isOverTor = true),
            statusMessage(WalletConnectionStatus.Connecting(isStillConnecting = true), isTorEnabled = true)
        )
        assertEquals(
            HomeMessageData.Connecting(isStillConnecting = true, isOverTor = false),
            statusMessage(WalletConnectionStatus.Connecting(isStillConnecting = true), isTorEnabled = null),
            "Tor not chosen yet reads as off"
        )
    }

    @Test
    fun `reconnecting is shown as such`() {
        assertEquals(HomeMessageData.Reconnecting, statusMessage(WalletConnectionStatus.Reconnecting))
    }

    @Test
    fun `a running sync shows restoring, resyncing or syncing by the restoring state`() {
        val running = WalletConnectionStatus.SyncRunning
        assertIs<HomeMessageData.Restoring>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.RESTORING))
        )
        assertIs<HomeMessageData.Resyncing>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.RESYNCING))
        )
        assertIs<HomeMessageData.Syncing>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.SYNCING))
        )
        assertIs<HomeMessageData.Syncing>(
            statusMessage(running, snapshot(restoringState = WalletRestoringState.NONE))
        )
    }

    @Test
    fun `nothing is shown while pending, up to date, or without a snapshot`() {
        assertNull(statusMessage(WalletConnectionStatus.Pending))
        assertNull(statusMessage(WalletConnectionStatus.UpToDate, snapshot(status = Synchronizer.Status.SYNCED)))
        assertNull(statusMessage(WalletConnectionStatus.SyncRunning, snapshot = null))
    }

    @Test
    fun `the messages rank status, backup, migration, shield funds, then the opt-ins`() {
        val status = HomeMessageData.Reconnecting
        val backup = WalletBackupData.Available(WalletBackupLockoutDuration.TWO_DAYS)
        val ladder =
            listOf(
                status,
                HomeMessageData.Backup,
                FakeMigrationMessage,
                shieldFunds,
                HomeMessageData.CoinholderPolling,
                HomeMessageData.EnableTor,
                HomeMessageData.EnableCurrencyConversion,
                HomeMessageData.CrashReport,
                HomeMessageData.OhttpOptIn,
            )

        for (rank in ladder.indices) {
            val result =
                homeMessage(
                    statusMessage = status.takeIf { rank <= 0 },
                    backup = if (rank <= 1) backup else WalletBackupData.Unavailable,
                    migration = FakeMigrationMessage.takeIf { rank <= 2 },
                    shieldFunds = shieldFunds.takeIf { rank <= 3 },
                    isCoinholderPollingVisible = rank <= 4,
                    isTorVisible = rank <= 5,
                    isCurrencyConversionEnabled = rank <= 6,
                    isCrashReportingVisible = rank <= 7,
                    isOhttpOptInVisible = rank <= 8,
                )
            assertEquals(ladder[rank], result, "rank ${rank + 1}")
        }
    }

    @Test
    fun `nothing below the status message is shown while the wallet is not up to date`() {
        val result =
            homeMessage(
                isUpToDate = false,
                backup = WalletBackupData.Available(WalletBackupLockoutDuration.TWO_DAYS),
                migration = FakeMigrationMessage,
                shieldFunds = shieldFunds,
                isCoinholderPollingVisible = true,
                isTorVisible = true,
                isCurrencyConversionEnabled = true,
                isCrashReportingVisible = true,
                isOhttpOptInVisible = true,
            )

        assertNull(result)
    }

    @Test
    fun `the status message shows even while the wallet is not up to date`() {
        val result =
            homeMessage(
                statusMessage = HomeMessageData.Reconnecting,
                isUpToDate = false,
                migration = FakeMigrationMessage,
            )

        assertEquals(HomeMessageData.Reconnecting, result)
    }
}
