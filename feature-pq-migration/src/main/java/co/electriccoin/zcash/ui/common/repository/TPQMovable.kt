package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import co.electriccoin.zcash.ui.common.usecase.GetTPQMinMovableUseCase
import co.electriccoin.zcash.ui.common.usecase.TPQMovePrice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold

/**
 * The amount a move has to reach: what lands in PQ after the move fee must still pay the fee to spend that coin later
 * (MOB-2976, MOB-2974). It is [tpqCoinSpendFee], the fee of spending one PQ coin in full to a transparent address, plus
 * [moveFee], the fee of the move itself, both from the SDK's ZIP 317 rule
 * ([Zip317.tpqCoinSpendFee][cash.z.ecc.android.sdk.model.Zip317.tpqCoinSpendFee] and
 * [Zip317.minimumFee][cash.z.ecc.android.sdk.model.Zip317.minimumFee]), so they follow the network and the ZIP 2009
 * fee reduction. Each Select Funds row must reach it on its own (Transparent its balance, Shielded the sum of Sapling,
 * Orchard and Ironwood), so a dust row is not shown; the Home banner needs Transparent alone, or Sapling and Orchard
 * together, to reach it.
 */
fun tpqMinMovable(
    tpqCoinSpendFee: Zatoshi,
    moveFee: Zatoshi
) = tpqCoinSpendFee + moveFee

/** Whether a balance is large enough to move to the PQ transparent address, given [minMovable]. */
fun Zatoshi.isMovable(minMovable: Zatoshi) = value >= minMovable.value

/**
 * Whether the Transparent row of Select Funds is shown: its balance is known and can move on its own. An unknown
 * spendable transparent value hides the row instead of counting as zero.
 */
fun BalancePools.showsTransparent(minMovable: Zatoshi) = transparent?.isMovable(minMovable) == true

/** Whether the Shielded row of Select Funds is shown: Sapling, Orchard and Ironwood together can move on their own. */
fun BalancePools.showsShielded(minMovable: Zatoshi) = shielded.isMovable(minMovable)

/** Whether Select Funds shows any row, which the More row and the pool balances tile require. */
fun BalancePools.showsAnyRow(minMovable: Zatoshi) = showsTransparent(minMovable) || showsShielded(minMovable)

/**
 * Balances for the PQ screens that keep the last non-empty value while a sync or a rebuild briefly reports all zero,
 * so the pool selection does not vanish and come back under the user's fingers.
 */
fun Flow<BalancePools?>.heldWhileEmpty(): Flow<BalancePools> =
    filterNotNull()
        .runningFold<BalancePools, BalancePools?>(null) { previous, new ->
            if (previous != null && previous.total.value > 0 && new.total.value == 0L) previous else new
        }.filterNotNull()

/**
 * One minimum lookup: the [sources] to price and the spendable [balances] they draw from. The balances are part of the
 * request because a source drawn as [TPQDraw.All] selects other notes once they change, so the move fee is asked again.
 */
data class TPQMoveRequest(
    val sources: Map<TransactionPool, TPQDraw>,
    val balances: BalancePools
)

/**
 * The minimum [GetTPQMinMovableUseCase] answered for exactly [sources]; null when the move cannot be priced, and then
 * [isTooLarge] says whether the SDK refused the sources because they would spend too many notes for one transaction.
 */
data class TPQMoveMinimum(
    val sources: Map<TransactionPool, TPQDraw>,
    val minimum: Zatoshi?,
    val isTooLarge: Boolean = false
)

/**
 * The minimum [lookup] answers for each distinct request, null until the first answer. A new request (other sources,
 * or the same sources over changed balances) stops the lookup of the previous one, and the previous answer stays until
 * the new one arrives, so a shown minimum does not flicker.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<TPQMoveRequest>.moveMinimums(
    lookup: (Map<TransactionPool, TPQDraw>) -> Flow<TPQMovePrice>
): Flow<TPQMoveMinimum?> =
    distinctUntilChanged()
        .flatMapLatest { request ->
            lookup(request.sources).map { price ->
                TPQMoveMinimum(
                    sources = request.sources,
                    minimum = (price as? TPQMovePrice.Minimum)?.amount,
                    isTooLarge = price == TPQMovePrice.TooLarge
                )
            }
        }.onStart<TPQMoveMinimum?> { emit(null) }

/** The minimum of [sources] once it is answered for exactly them; null while it is looked up or cannot be priced. */
fun TPQMoveMinimum?.minimumOf(sources: Map<TransactionPool, TPQDraw>): Zatoshi? =
    this?.takeIf { it.sources == sources }?.minimum

/** Whether the SDK refused exactly [sources] as too large for one transaction; false while it is looked up. */
fun TPQMoveMinimum?.isTooLargeFor(sources: Map<TransactionPool, TPQDraw>): Boolean =
    this?.takeIf { it.sources == sources }?.isTooLarge == true
