package co.electriccoin.zcash.ui.screen.tpqmigration.selectfunds

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.stateIn
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepository
import co.electriccoin.zcash.ui.common.repository.TPQMoveMinimum
import co.electriccoin.zcash.ui.common.repository.TPQMoveRequest
import co.electriccoin.zcash.ui.common.repository.TPQSelection
import co.electriccoin.zcash.ui.common.repository.get
import co.electriccoin.zcash.ui.common.repository.heldWhileEmpty
import co.electriccoin.zcash.ui.common.repository.isMovable
import co.electriccoin.zcash.ui.common.repository.isTooLargeFor
import co.electriccoin.zcash.ui.common.repository.minimumOf
import co.electriccoin.zcash.ui.common.repository.moveMinimums
import co.electriccoin.zcash.ui.common.repository.shielded
import co.electriccoin.zcash.ui.common.repository.showsShielded
import co.electriccoin.zcash.ui.common.repository.showsTransparent
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import co.electriccoin.zcash.ui.common.usecase.CreateTPQMigrationProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSpendableBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQMinMovableUseCase
import co.electriccoin.zcash.ui.common.usecase.TPQFees
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.tpqmigration.common.label
import co.electriccoin.zcash.ui.screen.tpqmigration.editamount.TPQMigrationEditAmountArgs
import co.electriccoin.zcash.ui.screen.tpqmigration.help.TPQMigrationHelpArgs
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Select Funds. A row shows while its balance reaches the movable threshold on its own ([GetTPQMinMovableUseCase]);
 * Review is enabled once the minimum of exactly the ticked sources (the PQ coin spend fee plus the SDK's move fee for
 * them) is known and the ticked total reaches it. When the SDK refuses the ticked sources as too large for one
 * transaction, Review stays disabled and a note says to move a smaller amount first.
 */
class TPQMigrationSelectFundsVM(
    private val navigationRouter: NavigationRouter,
    private val selectionRepository: TPQMigrationSelectionRepository,
    spendablePools: GetSpendableBalancePoolsUseCase,
    private val createTPQMigrationProposal: CreateTPQMigrationProposalUseCase,
    getTPQMinMovable: GetTPQMinMovableUseCase,
) : ViewModel() {
    /** Back while the proposal is built: [onBack] cancels it, so it cannot open the review over another screen. */
    private val reviewingBack = BackNavigation.BackHandler(::onBack)

    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private var reviewJob: Job? = null

    private val isReviewing = MutableStateFlow(false)

    /** One held copy shared by the rows and the minimum lookup, so both see the same balances. */
    private val balances: StateFlow<BalancePools?> = spendablePools.observe().heldWhileEmpty().stateIn(this)

    /** One fees collection shared by the rows and the minimum lookup, so the tip is followed once. */
    private val fees: Flow<TPQFees> =
        getTPQMinMovable
            .observeFees()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT), replay = 1)

    private val minMovable: Flow<Zatoshi> = fees.map { it.minMovable }.distinctUntilChanged()

    val state: StateFlow<TPQMigrationSelectFundsState?> =
        combine(
            selectionRepository.selection,
            balances.filterNotNull(),
            minMovable,
            combine(selectionRepository.selection, balances.filterNotNull(), minMovable) { selection, pools, min ->
                TPQMoveRequest(selection.toSources(pools, min), pools)
            }.moveMinimums { getTPQMinMovable.observePrice(it, fees) },
            isReviewing,
            ::createState
        ).stateIn(this)

    /** While selected, the shielded card shows what moves (it follows Edit Amount), otherwise the whole balance. */
    private fun createState(
        selection: TPQSelection,
        balances: BalancePools,
        minMovable: Zatoshi,
        moveMinimum: TPQMoveMinimum?,
        isReviewing: Boolean
    ): TPQMigrationSelectFundsState {
        val shieldedMoves = selection.movesShielded(balances, minMovable)
        val shieldedMoving = selection.shieldedTotal(balances, minMovable)
        val total = selection.total(balances, minMovable)
        val sources = selection.toSources(balances, minMovable)
        val minimum = moveMinimum.minimumOf(sources)
        return TPQMigrationSelectFundsState.create(
            transparentAmount =
                balances.transparent?.takeIf { balances.showsTransparent(minMovable) }?.let { stringRes(it) },
            shieldedAmount =
                stringRes(if (shieldedMoves) shieldedMoving else balances.shielded)
                    .takeIf { balances.showsShielded(minMovable) },
            shieldedCaption =
                if (shieldedMoves && shieldedMoving.value < balances.shielded.value) {
                    stringRes(R.string.pqMigration_selectFunds_ofTotal, stringRes(balances.shielded))
                } else {
                    poolsCaption(balances)
                },
            transparentChecked = selection.movesTransparent(balances, minMovable),
            shieldedChecked = shieldedMoves,
            total =
                if (total.value == 0L) {
                    stringRes(R.string.pqMigration_selectFunds_zeroTotal)
                } else {
                    stringRes(total)
                },
            isReviewEnabled = minimum != null && total.isMovable(minimum),
            isTooLarge = moveMinimum.isTooLargeFor(sources),
            onTransparentClick = selectionRepository::onTransparentToggled,
            onShieldedClick = selectionRepository::onShieldedToggled,
            onEditAmountClick = ::onEditAmountClick,
            onReviewClick = ::onReviewClick,
            onHelpClick = ::onHelpClick,
            back = if (isReviewing) reviewingBack else predictiveBack
        )
    }

    /** Which pools hold the shielded funds: "in Ironwood", "in Orchard and Ironwood", "in 3 pools". */
    private fun poolsCaption(balances: BalancePools): StringResource? {
        val pools = TPQSelection.shieldedPools.filter { balances[it].value > 0 }
        return when (pools.size) {
            0 -> null
            1 -> stringRes(R.string.pqMigration_selectFunds_inPool, pools[0].label())
            2 -> stringRes(R.string.pqMigration_selectFunds_inTwoPools, pools[0].label(), pools[1].label())
            else -> stringRes(R.string.pqMigration_selectFunds_inPools, pools.size)
        }
    }

    private fun onReviewClick() {
        if (reviewJob?.isActive == true) return
        isReviewing.update { true }
        reviewJob =
            viewModelScope.launch {
                try {
                    createTPQMigrationProposal()
                } finally {
                    isReviewing.update { false }
                }
            }
    }

    private fun onHelpClick() = forwardUnlessReviewing(TPQMigrationHelpArgs)

    private fun onEditAmountClick() = forwardUnlessReviewing(TPQMigrationEditAmountArgs)

    /** A sheet opened while the proposal is built would cover this screen, and the review would be dropped. */
    private fun forwardUnlessReviewing(route: Any) {
        if (reviewJob?.isActive == true) return
        navigationRouter.forward(route)
    }

    /** The selection is left as it is: every entry into the flow starts by clearing it. */
    private fun onBack() {
        reviewJob?.cancel()
        navigationRouter.back()
    }
}
