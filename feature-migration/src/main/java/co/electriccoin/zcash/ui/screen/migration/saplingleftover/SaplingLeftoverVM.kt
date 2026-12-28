package co.electriccoin.zcash.ui.screen.migration.saplingleftover

import androidx.lifecycle.ViewModel
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.Lce
import co.electriccoin.zcash.ui.common.model.LceContent
import co.electriccoin.zcash.ui.common.model.LceState
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.model.mutableLce
import co.electriccoin.zcash.ui.common.model.stateIn
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationPrivacyOrReviewDestinationUseCase
import co.electriccoin.zcash.ui.common.usecase.LockSaplingBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.SaplingEligibility
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.awaitSaplingEligibility
import co.electriccoin.zcash.ui.common.usecase.requireSaplingAccountOrLeave
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteState
import co.electriccoin.zcash.ui.screen.migration.lockexplainer.MigrationLockExplainerArgs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/**
 * Lets the user lock a Sapling balance too small to be offered the migration, or move it anyway. The figures are read
 * when the screen opens and once more when the balance is locked, so that the screen names the amount that was.
 */
internal class SaplingLeftoverVM(
    private val args: SaplingLeftoverArgs,
    private val saplingGuard: SaplingMigrationGuard,
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val lockSaplingBalance: LockSaplingBalanceUseCase,
    private val getMigrationPrivacyOrReviewDestination: GetMigrationPrivacyOrReviewDestinationUseCase,
    private val navigationRouter: NavigationRouter,
    private val errorStateMapper: ErrorMapperUseCase,
) : ViewModel() {
    private data class Figures(
        val ironwood: Zatoshi,
        val locked: Zatoshi,
        val pending: Zatoshi,
        val left: Zatoshi,
    )

    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val figuresLce = mutableLce<Figures>()
    private val lockLce = mutableLce<Unit>()
    private val migrateAnywayLce = mutableLce<Unit>()

    /** What this screen has locked, null until it has. Not persisted: a later deposit is a new leftover. */
    private val lockedFigures = MutableStateFlow<Figures?>(null)

    init {
        figuresLce.execute { loadFigures() }
    }

    val state: StateFlow<LceState<MigrationCompleteState>> =
        combine(
            figuresLce.state,
            lockLce.state,
            migrateAnywayLce.state,
            lockedFigures,
        ) { figures, lock, migrateAnyway, locked ->
            LceState(
                content =
                    (locked ?: figures.success)
                        ?.let { createState(it, lock, migrateAnyway, isLocked = locked != null) },
                isLoading = figures.loading,
                error =
                    (figures.error?.let(::leavingOnDismiss) ?: lock.error ?: migrateAnyway.error)
                        ?.let { errorStateMapper.mapToState(it) },
            )
        }.stateIn(this)

    private fun createState(
        figures: Figures,
        lock: Lce<Unit>,
        migrateAnyway: Lce<Unit>,
        isLocked: Boolean,
    ) = MigrationCompleteState.createSapling(
        ironwood = figures.ironwood,
        locked = figures.locked,
        pending = figures.pending,
        left = figures.left,
        isLocked = isLocked,
        isLocking = lock.loading,
        isMigrating = migrateAnyway.loading,
        onDone = navigationRouter::backToRoot,
        onMigrateAnyway = ::onMigrateAnyway,
        onLockBalance = ::onLockBalance,
        onHelp = ::onHelp,
        back = predictiveBack,
    )

    private suspend fun loadFigures(): Figures {
        val account =
            navigationRouter.requireSaplingAccountOrLeave(SaplingLeftoverArgs::class) {
                walletSnapshotDataSource.awaitSaplingEligibility { saplingGuard.requireLeftover(args.accountKeyId) }
            }
        return figuresOf(account)
    }

    private fun figuresOf(account: ZodlAccount): Figures {
        val sapling = checkNotNull(account.saplingBalance) { "Sapling balance unavailable" }
        val ironwood = checkNotNull(account.ironwoodBalance) { "Ironwood balance unavailable" }
        return Figures(
            ironwood = ironwood.total + ironwood.locked,
            locked = sapling.locked,
            pending = sapling.pending,
            left = sapling.available,
        )
    }

    /** A failed load leaves nothing to show, so dismissing its error leaves the screen too. */
    private fun leavingOnDismiss(error: LceContent.Error) =
        error.copy(
            dismiss = {
                error.dismiss()
                leave()
            }
        )

    /** A balance that is no longer a leftover, such as one grown enough to be migrated, leaves the screen instead. */
    private fun onLockBalance() {
        if (isDecided()) return
        lockLce.execute {
            when (val eligibility = lockSaplingBalance(args.accountKeyId)) {
                is SaplingEligibility.Eligible -> lockedFigures.update { figuresOf(eligibility.account) }
                SaplingEligibility.Rejected -> leave()
                SaplingEligibility.NotSynced -> error("The wallet is still syncing")
            }
        }
    }

    /** Opens the review of the ordinary Sapling move, which checks the balance itself. No lock is released. */
    private fun onMigrateAnyway() {
        if (isDecided()) return
        migrateAnywayLce.execute {
            val destination =
                getMigrationPrivacyOrReviewDestination(
                    mode = MigrationMode.IMMEDIATE,
                    saplingAccountKeyId = args.accountKeyId,
                )
            navigationRouter.ifOnTop(SaplingLeftoverArgs::class, NavigationCommand.Forward(listOf(destination)))
        }
    }

    /** Whether the balance is locked, or one of the two choices is being carried out. */
    private fun isDecided() =
        lockedFigures.value != null || lockLce.state.value.loading || migrateAnywayLce.state.value.loading

    /** Leaves unless something else is on top by now. */
    private fun leave() = navigationRouter.ifOnTop(SaplingLeftoverArgs::class, NavigationCommand.Back)

    private fun onHelp() = navigationRouter.forward(MigrationLockExplainerArgs)

    private fun onBack() = navigationRouter.back()
}
