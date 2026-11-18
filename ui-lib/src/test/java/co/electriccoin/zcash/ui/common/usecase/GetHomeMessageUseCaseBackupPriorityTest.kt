package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.RuntimeMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * MOB-1787 — an unbacked seed that has received a balance (WalletBackupMessageUseCase's
 * WalletBackupData.Available, MOB-909's balance-gated condition) outranks every other home-screen
 * widget once the wallet is up to date, migration included. Since MOB-2338 it loses to the wallet's
 * status message (connection, sync error or sync progress) on purpose, and waits while the wallet is
 * not up to date.
 */
class GetHomeMessageUseCaseBackupPriorityTest {
    /** Minimal concrete [MigrationHomeMessage] stand-in — the real implementation lives in the
     * feature-migration module, which ui-lib does not depend on. */
    private object FakeMigrationMessage : MigrationHomeMessage()

    private val syncError = HomeMessageData.Error(SynchronizerError.Critical(cause = null))

    private val urgentBackup = WalletBackupData.Available(WalletBackupLockoutDuration.TWO_DAYS)

    private fun message(
        backup: WalletBackupData,
        statusMessage: RuntimeMessage? = null,
        isUpToDate: Boolean = true,
        migration: MigrationHomeMessage? = null,
        isCoinholderPollingVisible: Boolean = false,
        isTorVisible: Boolean = false,
        isCurrencyConversionEnabled: Boolean = false,
        isCrashReportingVisible: Boolean = false,
    ) = createHomeMessage(
        statusMessage = statusMessage,
        isUpToDate = isUpToDate,
        backup = backup,
        migration = migration,
        shieldFunds = null,
        isCoinholderPollingVisible = isCoinholderPollingVisible,
        isTorVisible = isTorVisible,
        isCurrencyConversionEnabled = isCurrencyConversionEnabled,
        isCrashReportingVisible = isCrashReportingVisible,
        isOhttpOptInVisible = false,
    )

    @Test
    fun `balance received and not backed up outranks active migration message`() {
        assertEquals(HomeMessageData.Backup, message(backup = urgentBackup, migration = FakeMigrationMessage))
    }

    @Test
    fun `balance received and not backed up loses to the status message`() {
        assertEquals(syncError, message(backup = urgentBackup, statusMessage = syncError))
    }

    @Test
    fun `balance received and not backed up waits while the wallet is not up to date`() {
        assertNull(message(backup = urgentBackup, isUpToDate = false))
    }

    /**
     * Regression guard for the other half of the branch: only [WalletBackupData.Available] jumps the
     * queue, so a wallet reported as [WalletBackupData.Unavailable] must leave the migration message alone.
     * Which conditions collapse to `Unavailable` - no receive transaction yet, an already backed-up seed,
     * a still-running "remind me later" lockout - is covered directly in [WalletBackupMessageUseCaseImplTest].
     */
    @Test
    fun `unavailable backup does not outrank an active migration message`() {
        assertEquals(
            FakeMigrationMessage,
            message(backup = WalletBackupData.Unavailable, migration = FakeMigrationMessage)
        )
    }

    @Test
    fun `unavailable backup does not outrank an active sync error message`() {
        assertEquals(syncError, message(backup = WalletBackupData.Unavailable, statusMessage = syncError))
    }

    /** Regression guard: the relative ordering of the rest of the Prioritized family is unaffected by MOB-1787. */
    @Test
    fun `no urgent backup and no runtime message preserves normal Prioritized ordering`() {
        val result =
            message(
                backup = WalletBackupData.Unavailable,
                isCoinholderPollingVisible = true,
                isTorVisible = true,
                isCurrencyConversionEnabled = true,
                isCrashReportingVisible = true,
            )

        assertEquals(HomeMessageData.CoinholderPolling, result)
    }

    /**
     * [prioritizeHomeMessage]: the urgent Backup message must also bypass the hysteresis that otherwise
     * protects against flicker between optional/dismissible Prioritized messages. Without the special case,
     * a previously-shown [RuntimeMessage] (priority `Int.MAX_VALUE`) cached as `lastShownMessage` would make
     * Backup's finite priority (6) look lower and get filtered out.
     */
    @Test
    fun `urgent backup is shown immediately even right after a RuntimeMessage was last shown`() {
        val result =
            prioritizeHomeMessage(
                message = HomeMessageData.Backup,
                lastMessage = FakeMigrationMessage,
                lastShownMessage = FakeMigrationMessage,
            )

        assertEquals(HomeMessageData.Backup, result)
    }

    @Test
    fun `urgent backup is shown immediately on first ever message`() {
        val result =
            prioritizeHomeMessage(
                message = HomeMessageData.Backup,
                lastMessage = null,
                lastShownMessage = null,
            )

        assertEquals(HomeMessageData.Backup, result)
    }
}
