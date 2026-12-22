package co.electriccoin.zcash.ui.common.repository

/**
 * The Home banner payload offering the selected Zodl account's single immediate Sapling to Ironwood move.
 *
 * @param accountKeyId The account's storage key id, carried into the Sapling setup screen.
 * @param availableZatoshi The AVAILABLE Sapling balance the offer was decided on.
 * @param isActionable False while the wallet is not synced: the banner stays, but the move cannot be opened.
 */
data class SaplingMigrationHomeMessageData(
    val accountKeyId: String,
    val availableZatoshi: Long,
    val isActionable: Boolean = true,
) : MigrationHomeMessage()
