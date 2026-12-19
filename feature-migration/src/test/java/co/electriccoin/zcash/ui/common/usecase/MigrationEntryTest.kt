package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.migration.MigrationAttentionKind
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessageData
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteArgs
import co.electriccoin.zcash.ui.screen.migration.invalid.MigrationTransferInvalidArgs
import co.electriccoin.zcash.ui.screen.migration.progress.MigrationProgressArgs
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupArgs
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where [migrationEntryOf] sends the Home banner and the PQ Move to Ironwood button for each migration state. */
class MigrationEntryTest {
    @Test
    fun noBannerStartsAtTheSetup() {
        assertEquals(MigrationSetupArgs, migrationEntryOf(null))
    }

    @Test
    fun aMigrationNotStartedStartsAtTheSetup() {
        assertEquals(MigrationSetupArgs, migrationEntryOf(MigrationHomeMessageData(isRunActive = false)))
    }

    @Test
    fun aRunningMigrationLandsOnItsProgress() {
        assertEquals(MigrationProgressArgs, migrationEntryOf(MigrationHomeMessageData(isRunActive = true)))
        assertEquals(
            MigrationProgressArgs,
            migrationEntryOf(MigrationHomeMessageData(isRunActive = true, isReadyToSend = true))
        )
    }

    @Test
    fun aMigrationNeedingAttentionLandsOnTheInvalidTransferScreen() {
        assertEquals(
            MigrationTransferInvalidArgs,
            migrationEntryOf(
                MigrationHomeMessageData(isRunActive = true, attentionKind = MigrationAttentionKind.PLAN_UPDATE)
            )
        )
    }

    @Test
    fun aCompleteMigrationLandsOnItsCompleteScreen() {
        assertEquals(
            MigrationCompleteArgs(isResidueOnly = true),
            migrationEntryOf(MigrationHomeMessageData(isRunActive = false, isComplete = true, isResidueOnly = true))
        )
    }
}
