package co.electriccoin.zcash.ui.common.tpqmigration

import androidx.navigation.NavGraphBuilder
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.BuildConfig
import co.electriccoin.zcash.ui.common.model.WalletAccount
import kotlinx.coroutines.flow.Flow

/*
 * ui-lib side of the seam to the feature-pq-migration module (feature modules depend on ui-lib, never the other
 * way around). ui-lib code talks to these interfaces; the module provides the implementations through Koin.
 */

/**
 * Whether the PQ migration is reachable in every build. Its entry points still wait for the NU8 height, on every
 * network, in [co.electriccoin.zcash.ui.common.usecase.GetIsTPQAvailableUseCase].
 */
const val TPQ_MIGRATION_ENABLED = true

/** Whether the debug-only PQ tools (the banner and selection reset) are available: debug builds only. */
val TPQ_TEST_TOOLS_ENABLED: Boolean = BuildConfig.DEBUG

/** Installs the PQ migration destinations into the wallet nav graph. */
interface TPQMigrationNavContributor {
    fun contribute(navGraphBuilder: NavGraphBuilder)
}

/**
 * What the More row and the Pool Balances tile need: the PQ transparent balance and whether anything is left to move.
 * Both are available whenever Select Funds would show at least one row, including after a partial move; a wallet
 * holding only dust gets neither.
 */
data class TPQMoveState(
    /** Spendable plus pending funds at the PQ transparent address. */
    val tpqBalance: Zatoshi,
    /**
     * Whether Select Funds would show a row: Transparent alone, or Sapling, Orchard and Ironwood together, reach the
     * movable threshold. False while a move to the PQ address is pending.
     */
    val hasMovableFunds: Boolean,
)

/** Entry points into the PQ migration flow (More sheet, Pool Balances sheet, Home prompt). */
interface TPQMigrationEntry {
    /** Kill switch: while false no entry point (More sheet, Pool Balances sheet) is shown. */
    val isEnabled: Boolean

    /**
     * The state of the More row and the Pool Balances tile, or null while they must not show: the build disables PQ,
     * NU8 is not active yet, or the selected account is not a Zodl account (Keystone, Ledger and view-only get none).
     */
    fun observeMoveState(): Flow<TPQMoveState?>

    /**
     * The PQ transparent address of [account], or null while there is none (feature disabled, an account that cannot
     * hold PQ funds, or not derivable yet).
     */
    suspend fun getTPQAddress(account: WalletAccount): String?

    /**
     * Whether the Home "New: Post Quantum Address" prompt is shown (MOB-2974): PQ is available (NU8 active), the
     * account is a Zodl account, the wallet's funds are confirmed, Transparent alone or Sapling and Orchard together
     * reach the movable threshold (Ironwood and PQ Transparent never count), no move to the PQ address is pending, the
     * account has no spendable PQ funds yet, and the prompt was not dismissed for good. Once the account has spendable
     * PQ funds the prompt is dismissed for good.
     */
    fun observeIsHomePromptVisible(): Flow<Boolean>

    /** Forgets what the user picked on Select Funds and Edit Amount. Used by the debug test tools. */
    fun clearSelection()

    /** Opens the "Moving Funds to a Post Quantum Transparent Address" help sheet (the "?" of Select Funds, Review). */
    fun navigateToHelp()

    /** Opens the Quantum Safe address explainer (the info button of the Receive card). */
    fun navigateToAddressInfo()

    /** Opens the "Say Hello to Post Quantum" announcement sheet (the Home prompt's View button). */
    fun navigateToAnnouncement()

    /**
     * The More row and the Pool Balances tile: opens the announcement sheet while the PQ transparent balance is 0, and
     * Select Funds after a partial move. Either replaces the calling sheet.
     */
    suspend fun navigateToTPQMigration()

    /** A move was submitted: the Home prompt is dismissed for good. */
    fun onMoveCompleted()

    /** Not Now on the announcement sheet: the Home prompt is dismissed for good. */
    fun onAnnouncementDismissed()
}
