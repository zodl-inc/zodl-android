package co.electriccoin.zcash.ui.screen.balances.breakdown

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMoveState
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import co.electriccoin.zcash.ui.common.usecase.GetBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.TickerLocation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.MathContext

class BalanceBreakdownVM(
    getBalancePools: GetBalancePoolsUseCase,
    exchangeRateRepository: ExchangeRateRepository,
    private val navigationRouter: NavigationRouter,
    private val tpqMigrationEntry: TPQMigrationEntry,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    val state: StateFlow<BalanceBreakdownState?> =
        combine(
            getBalancePools.observe().filterNotNull(),
            exchangeRateRepository.state,
            tpqMigrationEntry.observeMoveState(),
        ) { pools, exchangeRate, tpqMoveState ->
            createState(pools, exchangeRate, tpqMoveState)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null
        )

    private fun createState(
        pools: BalancePools?,
        exchangeRate: ExchangeRateState,
        tpqMoveState: TPQMoveState?
    ): BalanceBreakdownState? {
        if (pools == null) return null
        val tpqPool = tpqPoolItem(pools, exchangeRate, tpqMoveState)
        val isTPQShown = tpqPool != null
        return BalanceBreakdownState.create(
            total =
                BalanceBreakdownItemState.create(
                    title = stringRes(R.string.balance_breakdown_total),
                    amount = pools.total,
                    fiat = fiatOf(pools.total, exchangeRate)
                ),
            pools =
                listOfNotNull(
                    poolItem(R.string.balance_breakdown_pool_ironwood, pools.ironwood, exchangeRate, isTPQShown),
                    poolItem(R.string.balance_breakdown_pool_orchard, pools.orchard, exchangeRate, isTPQShown),
                    poolItem(R.string.balance_breakdown_pool_sapling, pools.sapling, exchangeRate, isTPQShown),
                    pools.transparent?.let {
                        poolItem(R.string.balance_breakdown_pool_transparent, it, exchangeRate, isTPQShown)
                    },
                ),
            tpqPool = tpqPool,
            back = predictiveBack,
        )
    }

    /**
     * The PQ Transparent tile while the PQ entry points show ([tpqMoveState] is set). It also shows, without its Move
     * Funds button, whenever [BalancePools.total] includes PQ funds, so the tiles always add up to the total.
     */
    private fun tpqPoolItem(
        pools: BalancePools,
        exchangeRate: ExchangeRateState,
        tpqMoveState: TPQMoveState?
    ): BalanceBreakdownItemState? {
        val amount = tpqMoveState?.tpqBalance ?: pools.tpq.takeIf { it.value > 0L } ?: return null
        return BalanceBreakdownItemState.create(
            title = stringRes(R.string.pqMigration_balances_pool),
            amount = amount,
            fiat = fiatOf(amount, exchangeRate),
            isAmountDimmed = amount.value == 0L,
            action =
                ButtonState(
                    text = stringRes(R.string.pqMigration_balances_moveHere),
                    onClick = ::onTPQPoolClick
                ).takeIf { tpqMoveState?.hasMovableFunds == true }
        )
    }

    /** An empty pool is dimmed only while the PQ Transparent tile shows, as on iOS. */
    private fun poolItem(
        titleRes: Int,
        amount: Zatoshi,
        exchangeRate: ExchangeRateState,
        isTPQShown: Boolean,
    ) = BalanceBreakdownItemState.create(
        title = stringRes(titleRes),
        amount = amount,
        fiat = fiatOf(amount, exchangeRate),
        isAmountDimmed = isTPQShown && amount.value == 0L
    )

    private fun fiatOf(amount: Zatoshi, exchangeRate: ExchangeRateState): StringResource? {
        val data = exchangeRate as? ExchangeRateState.Data
        val conversion = data?.currencyConversion ?: return null
        return stringResByDynamicCurrencyNumber(
            amount =
                amount
                    .convertZatoshiToZec()
                    .multiply(
                        BigDecimal(conversion.priceOfZec),
                        MathContext.DECIMAL128
                    ),
            ticker = data.expectedCurrency.symbol,
            tickerLocation = TickerLocation.BEFORE
        )
    }

    private fun onBack() = navigationRouter.back()

    private fun onTPQPoolClick() {
        viewModelScope.launch { tpqMigrationEntry.navigateToTPQMigration() }
    }
}
