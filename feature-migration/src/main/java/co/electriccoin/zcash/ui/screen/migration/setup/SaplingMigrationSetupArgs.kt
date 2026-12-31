package co.electriccoin.zcash.ui.screen.migration.setup

import kotlinx.serialization.Serializable

/**
 * Opens the setup screen for the Sapling→Ironwood move of one Zodl account. [accountKeyId] is the account's
 * `sdkAccount.accountUuid.toStorageKeyId()`; only the single immediate transfer is offered.
 */
@Serializable
data class SaplingMigrationSetupArgs(
    val accountKeyId: String
)
