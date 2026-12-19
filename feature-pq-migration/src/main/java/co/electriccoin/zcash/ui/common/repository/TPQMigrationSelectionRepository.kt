package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

interface TPQMigrationSelectionRepository {
    val selection: StateFlow<TPQSelection>

    fun onTransparentToggled()

    /** Ticking Shielded selects the whole shielded balance, Ironwood included: amounts typed earlier are dropped. */
    fun onShieldedToggled()

    /** Sets (or, with null, clears back to max) the amount moved from one shielded pool. */
    fun setShieldedAmount(
        pool: TransactionPool,
        amount: Zatoshi?
    )

    fun clear()
}

/**
 * What the user picked on Select Funds / Edit Amount, shared by the screens of the flow.
 *
 * Defaults: transparent selected (always moved in full), shielded unselected, and every shielded pool, Ironwood
 * included, moves its whole balance until the user types a smaller amount. [customAmounts] holds only those
 * overrides, so a changing balance keeps following "max" for the pools the user never touched. A row moves only while
 * Select Funds shows it, see [showsTransparent] and [showsShielded]: a hidden Transparent row moves nothing, so Select
 * Funds then opens with nothing ticked and shows Transparent ticked as soon as its row appears.
 */
data class TPQSelection(
    val includeTransparent: Boolean = true,
    val includeShielded: Boolean = false,
    val customAmounts: Map<TransactionPool, Zatoshi> = emptyMap(),
) {
    /** Amount that moves from [pool] given the current [balances]; never above the spendable balance. */
    fun shieldedAmount(
        pool: TransactionPool,
        balances: BalancePools
    ): Zatoshi {
        val balance = balances[pool]
        val custom = customAmounts[pool] ?: return balance
        return Zatoshi(custom.value.coerceIn(0L, balance.value))
    }

    /** Whether the transparent row is shown and ticked: a row too small to move is not shown and moves nothing. */
    fun movesTransparent(
        balances: BalancePools,
        minMovable: Zatoshi
    ) = includeTransparent && balances.showsTransparent(minMovable)

    /** Whether the shielded row is shown and ticked: a row too small to move is not shown and moves nothing. */
    fun movesShielded(
        balances: BalancePools,
        minMovable: Zatoshi
    ) = includeShielded && balances.showsShielded(minMovable)

    fun shieldedTotal(
        balances: BalancePools,
        minMovable: Zatoshi
    ) = if (movesShielded(balances, minMovable)) {
        Zatoshi(shieldedPools.sumOf { shieldedAmount(it, balances).value })
    } else {
        Zatoshi(0L)
    }

    /** What the ticked rows move together; Review stays disabled while it is below the movable threshold. */
    fun total(
        balances: BalancePools,
        minMovable: Zatoshi
    ): Zatoshi {
        val transparent = balances.transparent?.takeIf { movesTransparent(balances, minMovable) }
        val shielded = shieldedTotal(balances, minMovable)
        return transparent?.let { shielded + it } ?: shielded
    }

    /**
     * The request handed to the SDK: pool -> how much of it moves. Transparent always moves in full, a shielded pool
     * moves in full ([TPQDraw.All]) unless the user typed a smaller amount; pools with nothing to move are left out.
     */
    fun toSources(
        balances: BalancePools,
        minMovable: Zatoshi
    ): Map<TransactionPool, TPQDraw> =
        buildMap {
            if (movesTransparent(balances, minMovable)) put(TransactionPool.TRANSPARENT, TPQDraw.All)
            if (movesShielded(balances, minMovable)) {
                putAll(balances.drawsOf(shieldedPools.associateWith { shieldedAmount(it, balances) }))
            }
        }

    companion object {
        val shieldedPools = listOf(TransactionPool.ORCHARD, TransactionPool.SAPLING, TransactionPool.IRONWOOD)
    }
}

/**
 * The spendable balance of a shielded source [pool], the only pools a user can move part of; zero for the others,
 * which this is never asked for: the transparent pool always moves in full ([TPQSelection.toSources]) and the PQ pool
 * is never a source.
 */
operator fun BalancePools.get(pool: TransactionPool): Zatoshi =
    when (pool) {
        TransactionPool.SAPLING -> sapling
        TransactionPool.ORCHARD -> orchard
        TransactionPool.IRONWOOD -> ironwood
        TransactionPool.TRANSPARENT, TransactionPool.TPQ -> Zatoshi(0L)
    }

/**
 * The SDK request for moving [amounts] out of these balances: a pool moving its whole balance draws [TPQDraw.All],
 * otherwise its amount; pools moving nothing are left out.
 */
fun BalancePools.drawsOf(amounts: Map<TransactionPool, Zatoshi>): Map<TransactionPool, TPQDraw> =
    amounts
        .filterValues { it.value > 0 }
        .mapValues { (pool, amount) -> if (amount == this[pool]) TPQDraw.All else TPQDraw.Amount(amount) }

/** The sum of the shielded pools. */
val BalancePools.shielded: Zatoshi get() = Zatoshi(orchard.value + sapling.value + ironwood.value)

class TPQMigrationSelectionRepositoryImpl : TPQMigrationSelectionRepository {
    override val selection = MutableStateFlow(TPQSelection())

    override fun onTransparentToggled() = selection.update { it.copy(includeTransparent = !it.includeTransparent) }

    override fun onShieldedToggled() =
        selection.update {
            if (it.includeShielded) {
                it.copy(includeShielded = false)
            } else {
                it.copy(includeShielded = true, customAmounts = emptyMap())
            }
        }

    override fun setShieldedAmount(
        pool: TransactionPool,
        amount: Zatoshi?
    ) = selection.update {
        it.copy(customAmounts = if (amount == null) it.customAmounts - pool else it.customAmounts + (pool to amount))
    }

    override fun clear() = selection.update { TPQSelection() }
}
