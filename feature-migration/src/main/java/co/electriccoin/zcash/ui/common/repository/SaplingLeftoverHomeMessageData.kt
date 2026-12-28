package co.electriccoin.zcash.ui.common.repository

/**
 * The Home banner payload for a Sapling balance too small to be offered the move, which the user can lock or move
 * anyway.
 *
 * @param accountKeyId The account's storage key id, carried into the leftover screen.
 * @param availableZatoshi The AVAILABLE Sapling balance, the amount the banner names.
 * @param isActionable False while the wallet is not synced: the banner stays, but the screen cannot be opened.
 */
data class SaplingLeftoverHomeMessageData(
    val accountKeyId: String,
    val availableZatoshi: Long,
    val isActionable: Boolean = true,
) : MigrationHomeMessage()
