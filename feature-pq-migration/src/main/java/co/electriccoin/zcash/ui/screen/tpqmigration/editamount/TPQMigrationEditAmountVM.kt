package co.electriccoin.zcash.ui.screen.tpqmigration.editamount

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.ext.convertZecToZatoshi
import cash.z.ecc.android.sdk.model.FiatCurrency
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.migration.MigrationNavigator
import co.electriccoin.zcash.ui.common.model.stateIn
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TPQMigrationSelectionRepository
import co.electriccoin.zcash.ui.common.repository.TPQMoveMinimum
import co.electriccoin.zcash.ui.common.repository.TPQMoveRequest
import co.electriccoin.zcash.ui.common.repository.TPQSelection
import co.electriccoin.zcash.ui.common.repository.drawsOf
import co.electriccoin.zcash.ui.common.repository.get
import co.electriccoin.zcash.ui.common.repository.heldWhileEmpty
import co.electriccoin.zcash.ui.common.repository.isMovable
import co.electriccoin.zcash.ui.common.repository.isTooLargeFor
import co.electriccoin.zcash.ui.common.repository.minimumOf
import co.electriccoin.zcash.ui.common.repository.moveMinimums
import co.electriccoin.zcash.ui.common.repository.shielded
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import co.electriccoin.zcash.ui.common.usecase.GetSpendableBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQMinMovableUseCase
import co.electriccoin.zcash.ui.common.usecase.TPQMovePrice
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ChipButtonState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldInnerState
import co.electriccoin.zcash.ui.design.component.NumberTextFieldState
import co.electriccoin.zcash.ui.design.component.SendMaxChipState
import co.electriccoin.zcash.ui.design.component.TextSelection
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.TickerLocation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDynamicNumber
import co.electriccoin.zcash.ui.screen.tpqmigration.common.label
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import co.electriccoin.zcash.ui.R as UiR

/**
 * Edits the amount per shielded pool as a draft; the selection repository is only written by Done, so back (the X or
 * dismissing the drawer) discards the changes. A pool whose checkbox is cleared moves nothing. The shielded amount
 * must reach the minimum of exactly the amounts being moved on its own (Transparent does not count): the PQ coin
 * spend fee plus the SDK's move fee for them, see [GetTPQMinMovableUseCase]. Done stays disabled until that minimum is
 * known for the current amounts and reached; below it the minimum is shown as
 * [TPQMigrationEditAmountState.minimumError] describes, and the last one stays shown while the minimum of new amounts
 * is looked up. When the ticked amounts are all zero there is no move to price, so the minimum shown is the movable
 * threshold and Done stays disabled. When the SDK refuses the amounts as too large for one transaction, a message says
 * so in the place of the minimum and Done stays disabled.
 *
 * The USD price comes from the swap catalog like on the Pay screen, so the fiat field works without the currency
 * conversion setting. One refresh on open, tied to the drawer, keeps the price from depending on a visit to Pay first.
 */
class TPQMigrationEditAmountVM(
    private val navigationRouter: NavigationRouter,
    private val selectionRepository: TPQMigrationSelectionRepository,
    private val spendablePools: GetSpendableBalancePoolsUseCase,
    exchangeRateRepository: ExchangeRateRepository,
    private val swapRepository: SwapRepository,
    private val migrationNavigator: MigrationNavigator,
    getTPQMinMovable: GetTPQMinMovableUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val draft = MutableStateFlow(Draft())

    /** Move to Ironwood is looking up where the Orchard migration stands: its button shows progress. */
    private val isResolvingOrchardMigration = MutableStateFlow(false)

    init {
        viewModelScope.launch { swapRepository.requestRefreshAssetsOnce() }
    }

    /** One held copy shared by the drawer and Done, so a sync's brief zero cannot make Done see other balances. */
    private val balances: StateFlow<BalancePools?> =
        spendablePools.observe().heldWhileEmpty().stateIn(this)

    val state: StateFlow<TPQMigrationEditAmountState?> =
        combine(
            combine(
                draft,
                selectionRepository.selection,
                balances.filterNotNull(),
                combine(swapRepository.assets, exchangeRateRepository.state, ::rateOf),
                combine(draft, selectionRepository.selection, balances.filterNotNull()) { edits, selection, pools ->
                    TPQMoveRequest(pools.drawsOf(movingAmountsOf(edits, selection, pools)), pools)
                }.moveMinimums { sources ->
                    if (sources.isEmpty()) {
                        getTPQMinMovable.observe().map { TPQMovePrice.Minimum(it) }
                    } else {
                        getTPQMinMovable.observePrice(sources)
                    }
                },
                ::createState
            ),
            isResolvingOrchardMigration,
        ) { state, isResolving ->
            if (isResolving) {
                state.copy(warning = state.warning?.let { it.copy(button = it.button?.copy(isLoading = true)) })
            } else {
                state
            }
        }.stateIn(this)

    private fun createState(
        draft: Draft,
        selection: TPQSelection,
        balances: BalancePools,
        rate: Rate?,
        moveMinimum: TPQMoveMinimum?
    ): TPQMigrationEditAmountState {
        val withFunds = TPQSelection.shieldedPools.filter { balances[it].value > 0 }
        val edited = draft.editedPool?.takeIf { it in withFunds } ?: withFunds.firstOrNull()
        val amounts = withFunds.associateWith { amountOf(it, draft, selection, balances) }
        val movingAmounts = movingAmountsOf(draft, selection, balances)
        val moving = Zatoshi(movingAmounts.values.sumOf { it.value })
        val isFull = moving == balances.shielded
        val shownMinimum = moveMinimum?.minimum
        val currentMinimum = moveMinimum.minimumOf(balances.drawsOf(movingAmounts))
        val isBelowMinimum = shownMinimum != null && !moving.isMovable(shownMinimum)
        val isMinimumHidden =
            edited == null || amounts[edited] == null || withFunds.none { isIncluded(it, draft, selection) }
        val minimumError =
            shownMinimum?.let { stringRes(R.string.pqMigration_editAmount_minimum, stringRes(it)) }?.takeIf {
                isBelowMinimum && !isMinimumHidden
            }
        return TPQMigrationEditAmountState.create(
            isSinglePool = withFunds.size < 2,
            pools =
                withFunds.takeIf { it.size > 1 }.orEmpty().map { pool ->
                    TPQMigrationEditAmountState.ChipPoolState(
                        chip =
                            ChipButtonState(
                                text = pool.label(),
                                onClick = { this.draft.update { it.copy(editedPool = pool) } }
                            ),
                        isSelected = pool == edited,
                    )
                },
            pool =
                edited?.let {
                    createPool(
                        pool = it,
                        draft = draft,
                        selection = selection,
                        balances = balances,
                        rate = rate,
                        amount = amounts[it],
                        isSinglePool = withFunds.size < 2,
                        isBelowMinimum = minimumError != null
                    )
                },
            moving =
                stringRes(
                    R.string.pqMigration_editAmount_moving,
                    stringRes(moving, TickerLocation.HIDDEN),
                    stringRes(balances.shielded)
                ),
            useFullBalanceButton =
                ButtonState(
                    text = stringRes(R.string.pqMigration_editAmount_useFullBalance),
                    onClick = ::onUseFullBalanceClick
                ).takeIf { !isFull },
            minimumError = minimumError,
            tooLargeError =
                stringRes(R.string.pqMigration_editAmount_tooLarge).takeIf {
                    moveMinimum.isTooLargeFor(balances.drawsOf(movingAmounts)) && !isMinimumHidden
                },
            warning = edited?.let { warningOf(it, ::onMoveToIronwoodClick) },
            isDoneEnabled =
                amounts.values.all { it != null } && currentMinimum != null && moving.isMovable(currentMinimum),
            onDoneClick = ::onDoneClick,
            back = predictiveBack
        )
    }

    /**
     * With one pool the card says "Shielded" and names the pool next to the spendable amount. The fiat field is always
     * shown, like on the Pay screen; without a price it stays empty and disabled. The ZEC field is outlined in red
     * while its amount is above the balance or [isBelowMinimum] shows the minimum.
     */
    @Suppress("LongParameterList")
    private fun createPool(
        pool: TransactionPool,
        draft: Draft,
        selection: TPQSelection,
        balances: BalancePools,
        rate: Rate?,
        amount: Zatoshi?,
        isSinglePool: Boolean,
        isBelowMinimum: Boolean,
    ): TPQMigrationEditAmountState.PoolCardState {
        val balance = balances[pool]
        val isIncluded = isIncluded(pool, draft, selection)
        val zec = zecOf(pool, draft, selection, balances)
        val isZecFieldError = isIncluded && (isBelowMinimum || (amount == null && zec.amount != null))
        return TPQMigrationEditAmountState.PoolCardState(
            name = if (isSinglePool) stringRes(R.string.pqMigration_selectFunds_shielded) else pool.label(),
            spendable =
                if (isSinglePool) {
                    stringRes(R.string.pqMigration_editAmount_spendableIn, stringRes(balance), pool.label())
                } else {
                    stringRes(R.string.pqMigration_editAmount_spendable, stringRes(balance))
                },
            isError = isIncluded && amount == null,
            isIncluded = isIncluded,
            onIncludedClick = { onIncludedClick(pool, !isIncluded, balances) },
            amountLabel = stringRes(R.string.pqMigration_editAmount_amount),
            maxChip =
                SendMaxChipState(
                    isEnabled = isIncluded && amount != balance,
                    onClick = {
                        val full = NumberTextFieldInnerState.fromAmount(balance.convertZatoshiToZec(ZEC_SCALE))
                        onZecChange(pool, full, rate, balance)
                    }
                ),
            zecField =
                NumberTextFieldState(
                    innerState = zec,
                    isEnabled = isIncluded,
                    explicitError = stringRes("").takeIf { isZecFieldError },
                    onValueChange = { onZecChange(pool, it, rate, balance) }
                ),
            fiatField =
                NumberTextFieldState(
                    innerState =
                        draft.fiat[pool]
                            ?: rate?.let { fiatInner(zec.amount, it, NumberTextFieldInnerState()) }
                            ?: NumberTextFieldInnerState(),
                    isEnabled = isIncluded && rate != null,
                    onValueChange = { fiat -> rate?.let { onFiatChange(pool, fiat, it, balance) } }
                ),
            fiatSymbol = rate?.symbol ?: stringRes(USD_SYMBOL),
            icon = SHIELD_ICON,
            zecPrefixIcon = ZEC_PREFIX_ICON,
            convertIcon = CONVERT_ICON,
        )
    }

    /** A pool that was left at zero comes back with its whole balance when it is ticked again. */
    private fun onIncludedClick(
        pool: TransactionPool,
        isIncluded: Boolean,
        balances: BalancePools
    ) = draft.update { current ->
        val zec = current.zec[pool]
        val selectedAmount = selectionRepository.selection.value.customAmounts[pool]
        val wasLeftAtZero = zec?.amount?.signum() == 0 || (zec == null && selectedAmount?.value == 0L)
        val needsFullBalance = isIncluded && wasLeftAtZero
        current.copy(
            included = current.included + (pool to isIncluded),
            zec =
                if (needsFullBalance) {
                    current.zec +
                        (pool to NumberTextFieldInnerState.fromAmount(balances[pool].convertZatoshiToZec(ZEC_SCALE)))
                } else {
                    current.zec
                },
            fiat = current.fiat - pool
        )
    }

    private fun onZecChange(
        pool: TransactionPool,
        text: NumberTextFieldInnerState,
        rate: Rate?,
        balance: Zatoshi
    ) = draft.update {
        it.copy(
            zec = it.zec + (pool to text),
            lastValid = it.lastValid.withValid(pool, text.amount, balance),
            fiat =
                if (rate !=
                    null
                ) {
                    it.fiat + (pool to fiatInner(text.amount, rate, it.fiat[pool] ?: NumberTextFieldInnerState()))
                } else {
                    it.fiat
                }
        )
    }

    private fun onFiatChange(
        pool: TransactionPool,
        fiat: NumberTextFieldInnerState,
        rate: Rate,
        balance: Zatoshi
    ) = draft.update {
        val zec = fiat.amount?.divide(rate.price, MathContext.DECIMAL128)?.setScale(ZEC_SCALE, RoundingMode.HALF_UP)
        it.copy(
            fiat = it.fiat + (pool to fiat),
            lastValid = it.lastValid.withValid(pool, zec, balance),
            zec = it.zec + (pool to innerOf(it.zec[pool] ?: NumberTextFieldInnerState(), zec))
        )
    }

    /** Writes the whole balance of every pool into the draft; a saved custom amount must not survive this. */
    private fun onUseFullBalanceClick() {
        viewModelScope.launch {
            val balances = balances.filterNotNull().first()
            draft.update {
                Draft(
                    editedPool = it.editedPool,
                    included = TPQSelection.shieldedPools.associateWith { true },
                    zec =
                        TPQSelection.shieldedPools.associateWith { pool ->
                            NumberTextFieldInnerState.fromAmount(balances[pool].convertZatoshiToZec(ZEC_SCALE))
                        }
                )
            }
        }
    }

    private var doneJob: Job? = null

    /**
     * Writes the draft to the selection; false (nothing written) when an amount is invalid for current balances. A pool
     * moving its whole balance goes back to following "max"; an excluded one is stored as zero.
     */
    private suspend fun commit(): Boolean {
        val balances = balances.filterNotNull().first()
        val current = draft.value
        val selection = selectionRepository.selection.value
        val amounts =
            TPQSelection.shieldedPools.filter { balances[it].value > 0 }.associateWith {
                amountOf(it, current, selection, balances)
            }
        if (amounts.values.any { it == null }) return false
        amounts.forEach { (pool, amount) ->
            selectionRepository.setShieldedAmount(pool, amount?.takeIf { it != balances[pool] })
        }
        return true
    }

    /** Ignored while Move to Ironwood resolves: popping the drawer then would let its replace remove Select Funds. */
    private fun onDoneClick() {
        if (doneJob?.isActive == true || navigateJob?.isActive == true) return
        doneJob =
            viewModelScope.launch {
                if (commit()) navigationRouter.back()
            }
    }

    private var navigateJob: Job? = null

    /**
     * Opens the Orchard migration where the Home banner would, so a wallet already mid-migration lands on its progress.
     * The navigation replaces the drawer, which animates out on its own, so no state hides it first. The button shows
     * progress until the navigation is sent or abandoned.
     */
    private fun onMoveToIronwoodClick() {
        if (navigateJob?.isActive == true) return
        doneJob?.cancel()
        navigateJob =
            viewModelScope.launch {
                isResolvingOrchardMigration.update { true }
                try {
                    migrationNavigator.replaceWithOrchardMigration()
                } finally {
                    isResolvingOrchardMigration.update { false }
                }
            }
    }

    private fun onBack() {
        navigateJob?.cancel()
        doneJob?.cancel()
        navigationRouter.back()
    }
}

/** What the user changed; anything not here is read from the selection and the balances. */
private data class Draft(
    val editedPool: TransactionPool? = null,
    val zec: Map<TransactionPool, NumberTextFieldInnerState> = emptyMap(),
    val fiat: Map<TransactionPool, NumberTextFieldInnerState> = emptyMap(),
    val included: Map<TransactionPool, Boolean> = emptyMap(),
    /** The last typed amount of a pool that was within its balance: what the total keeps while the field is invalid. */
    val lastValid: Map<TransactionPool, Zatoshi> = emptyMap(),
)

private fun Map<TransactionPool, Zatoshi>.withValid(
    pool: TransactionPool,
    zec: BigDecimal?,
    balance: Zatoshi
): Map<TransactionPool, Zatoshi> {
    val amount = zec?.convertZecToZatoshi()?.takeIf { it.value <= balance.value } ?: return this
    return this + (pool to amount)
}

/**
 * What moves from each shielded pool holding funds. A pool with an invalid amount (above its balance) keeps its last
 * valid amount, so the total and the minimum asked for it do not jump while the field is invalid.
 */
private fun movingAmountsOf(
    draft: Draft,
    selection: TPQSelection,
    balances: BalancePools
): Map<TransactionPool, Zatoshi> =
    TPQSelection.shieldedPools.filter { balances[it].value > 0 }.associateWith { pool ->
        amountOf(pool, draft, selection, balances) ?: lastValidOf(pool, draft, selection, balances)
    }

/** What the total counts for a pool whose typed amount is invalid: its last valid amount, else what is selected. */
private fun lastValidOf(
    pool: TransactionPool,
    draft: Draft,
    selection: TPQSelection,
    balances: BalancePools
): Zatoshi = draft.lastValid[pool] ?: selection.shieldedAmount(pool, balances)

private class Rate(
    val price: BigDecimal,
    val symbol: StringResource
)

private const val USD_SYMBOL = "$"

/**
 * The USD price of ZEC from the swap catalog, the way the Pay screen gets it, or else the price of the currency
 * conversion setting. Null when neither is known. The symbol is "$" for USD like the Pay screen; other currencies show
 * their code.
 */
private fun rateOf(
    swapAssets: SwapAssetsData,
    state: ExchangeRateState
): Rate? {
    val swapPrice = swapAssets.zecAsset?.usdPrice?.takeIf { it.signum() > 0 }
    val data = state as? ExchangeRateState.Data
    val conversion = data?.currencyConversion
    return when {
        swapPrice != null -> {
            Rate(swapPrice, stringRes(USD_SYMBOL))
        }

        data != null && conversion != null -> {
            Rate(
                BigDecimal(conversion.priceOfZec),
                stringRes(if (data.expectedCurrency == FiatCurrency.USD) USD_SYMBOL else data.expectedCurrency.code)
            )
        }

        else -> {
            null
        }
    }
}

private fun isIncluded(
    pool: TransactionPool,
    draft: Draft,
    selection: TPQSelection
) = draft.included[pool] ?: (selection.customAmounts[pool]?.value != 0L)

private fun zecOf(
    pool: TransactionPool,
    draft: Draft,
    selection: TPQSelection,
    balances: BalancePools
) = draft.zec[pool]
    ?: NumberTextFieldInnerState.fromAmount(
        selection.shieldedAmount(pool, balances).convertZatoshiToZec(ZEC_SCALE)
    )

/**
 * What moves from [pool]: zero when it is excluded, null when the typed amount is invalid or above its balance. An
 * empty field of a ticked pool is invalid (untick the pool to move nothing from it).
 */
private fun amountOf(
    pool: TransactionPool,
    draft: Draft,
    selection: TPQSelection,
    balances: BalancePools
): Zatoshi? {
    if (!isIncluded(pool, draft, selection)) return Zatoshi(0L)
    val text = zecOf(pool, draft, selection, balances)
    return text.amount?.convertZecToZatoshi()?.takeIf { it.value <= balances[pool].value }
}

private fun innerOf(
    base: NumberTextFieldInnerState,
    value: BigDecimal?
) = base.copy(
    innerTextFieldState =
        base.innerTextFieldState.copy(
            value = value?.let { stringResByDynamicNumber(it, includeGroupingSeparator = false) } ?: stringRes(""),
            selection = TextSelection.End
        ),
    amount = value,
    lastValidAmount = value ?: base.lastValidAmount
)

private fun fiatInner(
    zec: BigDecimal?,
    rate: Rate,
    base: NumberTextFieldInnerState
) = innerOf(base, zec?.multiply(rate.price, MathContext.DECIMAL128)?.setScale(FIAT_SCALE, RoundingMode.HALF_UP))

private const val FIAT_SCALE = 2

/**
 * The scale of a ZEC amount that holds every zatoshi. The field text of a balance is built with it: the default
 * scale of `convertZatoshiToZec` is 6 and rounds half even, so a balance such as 3.9722138 ZEC showed as 3.972214,
 * above the balance, and the card opened with an error and Done disabled.
 */
private const val ZEC_SCALE = 8

/** What moving [pool] does to its privacy, with the exact Figma text. Orchard also offers [onMigrateOrchard]. */
private fun warningOf(
    pool: TransactionPool,
    onMigrateOrchard: () -> Unit
): TPQMigrationEditAmountState.WarningState? =
    when (pool) {
        TransactionPool.ORCHARD -> {
            TPQMigrationEditAmountState.WarningState(
                text = stringRes(R.string.pqMigration_editAmount_orchardWarning),
                button =
                    ButtonState(
                        text = stringRes(R.string.pqMigration_editAmount_moveToIronwood),
                        style = ButtonStyle.SECONDARY,
                        onClick = onMigrateOrchard
                    ),
                icon = WARNING_ICON
            )
        }

        TransactionPool.SAPLING -> {
            TPQMigrationEditAmountState.WarningState(
                text = stringRes(R.string.pqMigration_editAmount_saplingWarning),
                button = null,
                icon = WARNING_ICON
            )
        }

        TransactionPool.IRONWOOD -> {
            TPQMigrationEditAmountState.WarningState(
                text = stringRes(R.string.pqMigration_editAmount_ironwoodNote),
                button = null,
                icon = WARNING_ICON
            )
        }

        TransactionPool.TRANSPARENT, TransactionPool.TPQ -> {
            null
        }
    }

private val WARNING_ICON = ImageResource.ByDrawable(UiR.drawable.ic_warning_triangle)

private val SHIELD_ICON = ImageResource.ByDrawable(UiR.drawable.ic_shield_tick)

private val ZEC_PREFIX_ICON = ImageResource.ByDrawable(UiR.drawable.ic_send_zashi)

private val CONVERT_ICON = ImageResource.ByDrawable(UiR.drawable.ic_send_convert)
