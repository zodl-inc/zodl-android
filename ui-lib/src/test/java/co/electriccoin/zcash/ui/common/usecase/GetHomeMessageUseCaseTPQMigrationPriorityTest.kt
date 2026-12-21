package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.repository.ConnectionProblem
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.RuntimeMessage
import kotlin.test.Test
import kotlin.test.assertEquals

class GetHomeMessageUseCaseTPQMigrationPriorityTest {
    private fun message(
        runtime: RuntimeMessage? = null,
        tpq: Boolean = true,
        coinholder: Boolean = false,
        tor: Boolean = false,
        ohttp: Boolean = false,
        backup: WalletBackupData = WalletBackupData.Unavailable,
    ) = createHomeMessage(
        runtimeMessage = runtime,
        backup = backup,
        isTorVisible = tor,
        isCurrencyConversionEnabled = false,
        isCoinholderPollingVisible = coinholder,
        isCrashReportingVisible = false,
        isOhttpOptInVisible = ohttp,
        isTPQMigrationVisible = tpq,
    )

    private val backup = WalletBackupData.Available(WalletBackupLockoutDuration.TWO_DAYS)

    @Test
    fun theQuantumSafePromptShowsWhenNothingElseIsToShow() {
        assertEquals(HomeMessageData.TPQMigration, message())
    }

    @Test
    fun itRanksBelowEveryOtherOptionalMessage() {
        assertEquals(HomeMessageData.CoinholderPolling, message(coinholder = true))
        assertEquals(HomeMessageData.EnableTor, message(tor = true))
        assertEquals(HomeMessageData.OhttpOptIn, message(ohttp = true))
    }

    @Test
    fun theShieldFundsNudgeAndTheOrchardMigrationBannerOutrankIt() {
        val shield = HomeMessageData.ShieldFunds(Zatoshi(1_000L))
        val migration = object : MigrationHomeMessage() {}

        assertEquals(shield, message(runtime = shield))
        assertEquals(migration, message(runtime = migration))
    }

    @Test
    fun theBackupMessageOutranksIt() {
        assertEquals(HomeMessageData.Backup, message(backup = backup))
    }

    @Test
    fun everyStatusMessageOutranksIt() {
        listOf(
            HomeMessageData.Syncing(0.4f),
            HomeMessageData.Resyncing(0.4f),
            HomeMessageData.Restoring(isSpendable = true, progress = 0.4f),
            HomeMessageData.Disconnected(ConnectionProblem.OFFLINE),
            HomeMessageData.Disconnected(ConnectionProblem.SERVER_UNREACHABLE),
            HomeMessageData.Updating,
        ).forEach { status -> assertEquals(status, message(runtime = status)) }
    }

    @Test
    fun theHysteresisNeverHidesItAfterASyncMessage() {
        val tpq = HomeMessageData.TPQMigration
        val syncing = HomeMessageData.Syncing(1f)

        assertEquals(tpq, prioritizeHomeMessage(message = tpq, lastMessage = syncing, lastShownMessage = syncing))
    }

    @Test
    fun itHasTheLowestPriorityOfAllPrioritizedMessages() {
        val others =
            listOf(
                HomeMessageData.OhttpOptIn,
                HomeMessageData.CrashReport,
                HomeMessageData.EnableCurrencyConversion,
                HomeMessageData.EnableTor,
                HomeMessageData.CoinholderPolling,
                HomeMessageData.Backup,
            )

        assert(others.all { it.priority > HomeMessageData.TPQMigration.priority })
    }
}
