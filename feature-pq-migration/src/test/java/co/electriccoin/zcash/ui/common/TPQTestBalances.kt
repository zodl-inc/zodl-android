package co.electriccoin.zcash.ui.common

import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.usecase.BalancePools
import co.electriccoin.zcash.ui.common.usecase.GetSpendableBalancePoolsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQMinMovableUseCase
import co.electriccoin.zcash.ui.common.usecase.TPQFees
import co.electriccoin.zcash.ui.common.usecase.TPQMovePrice
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Spendable pools for tests. The defaults are those of the former fake SDK: Orchard 3.1 ZEC, Sapling 2.813 ZEC. */
fun testPools(
    transparent: Long = 10_000_000L,
    orchard: Long = 310_000_000L,
    sapling: Long = 281_300_000L,
    ironwood: Long = 0L,
) = BalancePools(
    total = Zatoshi(transparent + orchard + sapling + ironwood),
    orchard = Zatoshi(orchard),
    sapling = Zatoshi(sapling),
    transparent = Zatoshi(transparent),
    ironwood = Zatoshi(ironwood),
)

fun spendablePoolsOf(pools: BalancePools? = testPools()) =
    mockk<GetSpendableBalancePoolsUseCase> { every { observe() } returns flowOf(pools) }

/**
 * What a PQ coin costs to spend (`Zip317.tpqCoinSpendFee`, 53,000) plus the move fee (`Zip317.minimumFee`, 2,000) since
 * ZIP 2009.
 */
val TEST_MIN_MOVABLE = Zatoshi(55_000L)

fun minMovableOf(min: Zatoshi = TEST_MIN_MOVABLE) = minMovableFrom(flowOf(min))

/**
 * [minMovable] is the movable threshold (also as fees whose sum it is), [moveMinimumOf] what the minimum of each exact
 * request answers (the SDK's move fee plus the coin spend fee), by default the threshold; an empty request has no
 * minimum, as in the use case.
 */
fun minMovableFrom(
    minMovable: Flow<Zatoshi>,
    moveMinimumOf: (Sources) -> Flow<Zatoshi?> = { minMovable }
) = mockk<GetTPQMinMovableUseCase>().also { useCase ->
    every { useCase.observe() } returns minMovable
    every { useCase.observeFees() } returns minMovable.map { TPQFees(coinSpendFee = it, moveFee = Zatoshi(0L)) }
    every { useCase.observe(any()) } answers { moveMinimumFor(firstArg(), moveMinimumOf) }
    every { useCase.observe(any(), any()) } answers { moveMinimumFor(firstArg(), moveMinimumOf) }
    every { useCase.observePrice(any()) } answers { priceFor(firstArg(), moveMinimumOf) }
    every { useCase.observePrice(any(), any()) } answers { priceFor(firstArg(), moveMinimumOf) }
}

/** The same answers as [moveMinimumFor], as prices: a null minimum is [TPQMovePrice.Unpriced]. */
private fun priceFor(
    sources: Sources,
    moveMinimumOf: (Sources) -> Flow<Zatoshi?>
): Flow<TPQMovePrice> =
    moveMinimumFor(sources, moveMinimumOf).map { it?.let(TPQMovePrice::Minimum) ?: TPQMovePrice.Unpriced }

private fun moveMinimumFor(
    sources: Sources,
    moveMinimumOf: (Sources) -> Flow<Zatoshi?>
) = if (sources.isEmpty()) flowOf(null) else moveMinimumOf(sources)

/**
 * [minMovableFrom] where the SDK refuses the exact sources [isTooLarge] accepts as too large for one transaction and
 * prices every other non-empty request at [minMovable]. The plain minimum answers null for a refusal, like the use
 * case.
 */
fun minMovableRefusing(
    minMovable: Zatoshi,
    isTooLarge: (Map<TransactionPool, TPQDraw>) -> Boolean
) = minMovableFrom(flowOf(minMovable)).also { useCase ->
    fun priceOf(sources: Map<TransactionPool, TPQDraw>): TPQMovePrice =
        when {
            sources.isEmpty() -> TPQMovePrice.Unpriced
            isTooLarge(sources) -> TPQMovePrice.TooLarge
            else -> TPQMovePrice.Minimum(minMovable)
        }
    every { useCase.observePrice(any()) } answers { flowOf(priceOf(firstArg())) }
    every { useCase.observePrice(any(), any()) } answers { flowOf(priceOf(firstArg())) }
    every { useCase.observe(any()) } answers { flowOf((priceOf(firstArg()) as? TPQMovePrice.Minimum)?.amount) }
    every { useCase.observe(any(), any()) } answers {
        flowOf((priceOf(firstArg()) as? TPQMovePrice.Minimum)?.amount)
    }
}

private typealias Sources = Map<TransactionPool, TPQDraw>
