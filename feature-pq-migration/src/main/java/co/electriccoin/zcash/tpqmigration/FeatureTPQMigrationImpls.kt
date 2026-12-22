package co.electriccoin.zcash.tpqmigration

import androidx.navigation.NavGraphBuilder
import cash.z.ecc.android.sdk.model.AccountBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.IsTPQBannerDismissedStorageProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepository
import co.electriccoin.zcash.ui.common.repository.isMovable
import co.electriccoin.zcash.ui.common.repository.showsAnyRow
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationNavContributor
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMoveState
import co.electriccoin.zcash.ui.common.tpqmigration.TPQ_MIGRATION_ENABLED
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQAvailableUseCase
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQMovePendingUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedAccountBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSpendableBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQMinMovableUseCase
import co.electriccoin.zcash.ui.dialogComposable
import co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo.TPQMigrationAddressInfoArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo.TPQMigrationAddressInfoScreen
import co.electriccoin.zcash.ui.screen.tpqmigration.announcement.TPQMigrationAnnouncementArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.announcement.TPQMigrationAnnouncementScreen
import co.electriccoin.zcash.ui.screen.tpqmigration.editamount.TPQMigrationEditAmountArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.editamount.TPQMigrationEditAmountScreen
import co.electriccoin.zcash.ui.screen.tpqmigration.help.TPQMigrationHelpArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.help.TPQMigrationHelpScreen
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds.TPQMigrationSelectFundsScreen
import co.electriccoin.zcash.ui.screenComposable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TPQMigrationNavContributorImpl : TPQMigrationNavContributor {
    override fun contribute(navGraphBuilder: NavGraphBuilder) {
        with(navGraphBuilder) {
            screenComposable<TPQMigrationSelectFundsArgs> { TPQMigrationSelectFundsScreen() }
            dialogComposable<TPQMigrationEditAmountArgs> { TPQMigrationEditAmountScreen() }
            dialogComposable<TPQMigrationAnnouncementArgs> { TPQMigrationAnnouncementScreen() }
            dialogComposable<TPQMigrationHelpArgs> { TPQMigrationHelpScreen() }
            dialogComposable<TPQMigrationAddressInfoArgs> { TPQMigrationAddressInfoScreen() }
        }
    }
}

/**
 * Entry points of the PQ migration. They are hidden until PQ is available ([GetIsTPQAvailableUseCase]) and for
 * every account but a [ZodlAccount]: Keystone, Ledger and view-only accounts do not get the migration (no PCZT or
 * hardware-wallet path), so for them the address is never requested, the move state is null and the Home prompt stays
 * hidden.
 */
@Suppress("TooManyFunctions")
class TPQMigrationEntryImpl(
    private val navigationRouter: NavigationRouter,
    private val synchronizerProvider: SynchronizerProvider,
    private val spendablePools: GetSpendableBalancePoolsUseCase,
    private val tpqBalance: GetTPQBalanceUseCase,
    private val selectionRepository: TPQMigrationSelectionRepository,
    private val accountDataSource: AccountDataSource,
    private val isTPQAvailable: GetIsTPQAvailableUseCase,
    private val selectedAccountBalance: GetSelectedAccountBalanceUseCase,
    private val isBannerDismissed: IsTPQBannerDismissedStorageProvider,
    private val getTPQMinMovable: GetTPQMinMovableUseCase,
    private val isTPQMovePending: GetIsTPQMovePendingUseCase,
) : TPQMigrationEntry {
    override val isEnabled: Boolean = TPQ_MIGRATION_ENABLED

    /** Disabled builds and accounts without their own spending key never touch the synchronizer. */
    override suspend fun getTPQAddress(account: WalletAccount): String? =
        if (isEnabled && account is ZodlAccount) {
            synchronizerProvider.getSynchronizer().getTPQAddress(account.sdkAccount)
        } else {
            null
        }

    override fun observeMoveState(): Flow<TPQMoveState?> =
        combine(
            observeAccountHasTPQ(),
            spendablePools.observe(),
            tpqBalance.observe(),
            getTPQMinMovable.observe(),
            isTPQMovePending.observe(),
        ) { isTPQAccount, pools, tpq, minMovable, isMovePending ->
            if (isTPQAccount && pools != null && tpq != null) {
                TPQMoveState(
                    tpqBalance = tpq.total,
                    hasMovableFunds = isMovePending == false && pools.showsAnyRow(minMovable)
                )
            } else {
                null
            }
        }.distinctUntilChanged()

    /**
     * Hidden while the account has spendable PQ funds: the user has moved funds already. Like the move state's
     * movable funds, also hidden while a move is pending or not yet known to be absent (the transaction list has not
     * loaded).
     * `RetireTPQHomePromptUseCase`, launched by the application, then retires the prompt for good.
     */
    override fun observeIsHomePromptVisible(): Flow<Boolean> =
        combine(
            observeAccountHasTPQ(),
            selectedAccountBalance.observe(),
            isBannerDismissed.observe(),
            getTPQMinMovable.observe(),
            isTPQMovePending.observe(),
        ) { isTPQAccount, balance, dismissed, minMovable, isMovePending ->
            if (!isTPQAccount || balance == null || dismissed == true) return@combine false
            val hasTPQFunds = balance.tpq.spendable.value > 0L
            !hasTPQFunds && isMovePending == false && balance.isConfirmed() && balance.hasMovableFunds(minMovable)
        }.distinctUntilChanged()

    /** PQ is available and the selected account is a Zodl account, the one kind that gets the migration. */
    private fun observeAccountHasTPQ(): Flow<Boolean> =
        combine(accountDataSource.selectedAccount, isTPQAvailable.observe()) { account, isAvailable ->
            isAvailable && account is ZodlAccount
        }

    override fun clearSelection() = selectionRepository.clear()

    override fun navigateToHelp() = navigationRouter.forward(TPQMigrationHelpArgs)

    override fun navigateToAddressInfo() = navigationRouter.forward(TPQMigrationAddressInfoArgs)

    override fun navigateToAnnouncement() = navigationRouter.forward(TPQMigrationAnnouncementArgs)

    /**
     * Every visit to Select Funds starts from the default selection (transparent only, shielded at max). Both callers
     * are sheets (More, Pool Balances), so the destination replaces the sheet instead of opening over it.
     */
    override suspend fun navigateToTPQMigration() {
        val tpqTotal =
            tpqBalance
                .observe()
                .filterNotNull()
                .first()
                .total
        if (tpqTotal.value == 0L) {
            navigationRouter.replace(TPQMigrationAnnouncementArgs)
        } else {
            selectionRepository.clear()
            navigationRouter.replace(TPQMigrationSelectFundsArgs)
        }
    }

    override fun onMoveCompleted() = dismissBanner()

    override fun onAnnouncementDismissed() = dismissBanner()

    private fun dismissBanner() {
        scope.launch { isBannerDismissed.store(true) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

/** No pool of the account has a pending part: every fund the Home prompt counts is confirmed. */
private fun AccountBalance.isConfirmed() =
    listOf(sapling, orchard, ironwood).all { it.pending.value == 0L }

/**
 * Transparent alone is movable, or Sapling and Orchard together are. Ironwood (already quantum recoverable) and PQ
 * Transparent funds never count for the prompt. The transparent part is the spendable value, which counts only once
 * the SDK knows it.
 */
private fun AccountBalance.hasMovableFunds(minMovable: Zatoshi) =
    unshieldedSpendable?.isMovable(minMovable) == true ||
        Zatoshi(sapling.available.value + orchard.available.value).isMovable(minMovable)
