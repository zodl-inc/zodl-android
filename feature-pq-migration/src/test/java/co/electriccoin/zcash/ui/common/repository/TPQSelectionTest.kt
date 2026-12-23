package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.TPQDraw
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.TEST_MIN_MOVABLE
import co.electriccoin.zcash.ui.common.testPools
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TPQSelectionTest {
    private val balances =
        testPools(transparent = 100_000L, orchard = 3_000_000L, sapling = 2_000_000L, ironwood = 0L)

    @Test
    fun defaultMovesOnlyTheWholeTransparentBalance() {
        val selection = TPQSelection()

        assertEquals(Zatoshi(100_000L), selection.total(balances, TEST_MIN_MOVABLE))
        assertEquals(mapOf(TransactionPool.TRANSPARENT to TPQDraw.All), selection.toSources(balances, TEST_MIN_MOVABLE))
    }

    @Test
    fun anUnknownSpendableTransparentValueHidesTheRowAndMovesNothingFromIt() {
        val unknown = balances.copy(transparent = null, total = Zatoshi(5_000_000L))
        val selection = TPQSelection(includeShielded = true)

        assertFalse(unknown.showsTransparent(TEST_MIN_MOVABLE))
        assertEquals(Zatoshi(5_000_000L), selection.total(unknown, TEST_MIN_MOVABLE))
        assertFalse(TransactionPool.TRANSPARENT in selection.toSources(unknown, TEST_MIN_MOVABLE))
    }

    @Test
    fun theTransparentRowShowsFromTheThresholdOn() {
        assertFalse(testPools(transparent = TEST_MIN_MOVABLE.value - 1).showsTransparent(TEST_MIN_MOVABLE))
        assertTrue(testPools(transparent = TEST_MIN_MOVABLE.value).showsTransparent(TEST_MIN_MOVABLE))
        assertTrue(testPools(transparent = TEST_MIN_MOVABLE.value + 1).showsTransparent(TEST_MIN_MOVABLE))
    }

    @Test
    fun shieldedPoolsDefaultToMaxAndEmptyPoolsAreLeftOut() {
        val selection = TPQSelection(includeShielded = true)

        assertEquals(
            mapOf(
                TransactionPool.TRANSPARENT to TPQDraw.All,
                TransactionPool.ORCHARD to TPQDraw.All,
                TransactionPool.SAPLING to TPQDraw.All
            ),
            selection.toSources(balances, TEST_MIN_MOVABLE)
        )
        assertEquals(Zatoshi(5_100_000L), selection.total(balances, TEST_MIN_MOVABLE))
    }

    @Test
    fun customAmountOverridesMaxAndIsCappedAtTheBalance() {
        val selection =
            TPQSelection(
                includeShielded = true,
                customAmounts =
                    mapOf(TransactionPool.ORCHARD to Zatoshi(500_000L), TransactionPool.SAPLING to Zatoshi(9_999_000L))
            )

        assertEquals(Zatoshi(500_000L), selection.shieldedAmount(TransactionPool.ORCHARD, balances))
        assertEquals(Zatoshi(2_000_000L), selection.shieldedAmount(TransactionPool.SAPLING, balances))
    }

    @Test
    fun aTypedAmountBecomesAnAmountDrawAndAFullOneStaysAll() {
        val selection =
            TPQSelection(
                includeTransparent = false,
                includeShielded = true,
                customAmounts =
                    mapOf(TransactionPool.ORCHARD to Zatoshi(500_000L), TransactionPool.SAPLING to Zatoshi(2_000_000L))
            )

        assertEquals(
            mapOf(TransactionPool.ORCHARD to TPQDraw.Amount(Zatoshi(500_000L)), TransactionPool.SAPLING to TPQDraw.All),
            selection.toSources(balances, TEST_MIN_MOVABLE)
        )
    }

    @Test
    fun uncheckedShieldedIgnoresCustomAmounts() {
        val selection =
            TPQSelection(
                includeTransparent = false,
                customAmounts = mapOf(TransactionPool.ORCHARD to Zatoshi(500_000L))
            )

        assertEquals(Zatoshi(0L), selection.total(balances, TEST_MIN_MOVABLE))
    }

    @Test
    fun repositorySetsAndClearsCustomAmounts() {
        val repository = TPQMigrationSelectionRepositoryImpl()

        repository.setShieldedAmount(TransactionPool.ORCHARD, Zatoshi(10L))
        assertEquals(Zatoshi(10L), repository.selection.value.customAmounts[TransactionPool.ORCHARD])

        repository.setShieldedAmount(TransactionPool.ORCHARD, null)
        assertEquals(emptyMap(), repository.selection.value.customAmounts)

        repository.onShieldedToggled()
        repository.onTransparentToggled()
        repository.clear()
        assertEquals(TPQSelection(), repository.selection.value)
    }

    @Test
    fun aRowBelowTheThresholdIsNotShownSoItMovesNothing() {
        val dustTransparent =
            testPools(transparent = TEST_MIN_MOVABLE.value - 1, orchard = 3_000_000L, sapling = 0L, ironwood = 0L)
        val selection = TPQSelection(includeShielded = true)

        assertEquals(false, selection.movesTransparent(dustTransparent, TEST_MIN_MOVABLE))
        assertEquals(Zatoshi(3_000_000L), selection.total(dustTransparent, TEST_MIN_MOVABLE))
        assertEquals(
            mapOf(TransactionPool.ORCHARD to TPQDraw.All),
            selection.toSources(dustTransparent, TEST_MIN_MOVABLE)
        )
    }

    @Test
    fun aShieldedRowCountsSaplingOrchardAndIronwoodTogether() {
        val part = TEST_MIN_MOVABLE.value / 3 + 1
        val spread = testPools(transparent = 0L, orchard = part, sapling = part, ironwood = part)
        val selection = TPQSelection(includeTransparent = false, includeShielded = true)

        assertEquals(true, selection.movesShielded(spread, TEST_MIN_MOVABLE))
        assertEquals(Zatoshi(3 * part), selection.total(spread, TEST_MIN_MOVABLE))
    }

    @Test
    fun aShieldedRowJustBelowTheThresholdMovesNothing() {
        val dust = testPools(transparent = 0L, orchard = TEST_MIN_MOVABLE.value - 1, sapling = 0L, ironwood = 0L)
        val selection = TPQSelection(includeTransparent = false, includeShielded = true)

        assertEquals(false, selection.movesShielded(dust, TEST_MIN_MOVABLE))
        assertEquals(emptyMap(), selection.toSources(dust, TEST_MIN_MOVABLE))
    }

    @Test
    fun aPoolWithoutFundsMovesNothing() {
        val noTransparent = testPools(transparent = 0L, orchard = 3_000_000L, sapling = 0L, ironwood = 0L)

        assertEquals(false, TPQSelection().movesTransparent(noTransparent, TEST_MIN_MOVABLE))
        assertEquals(Zatoshi(0L), TPQSelection().total(noTransparent, TEST_MIN_MOVABLE))
    }

    @Test
    fun tickingShieldedSelectsAllOfItIronwoodIncluded() {
        val repository = TPQMigrationSelectionRepositoryImpl()
        val withIronwood = testPools(transparent = 0L, orchard = 3_000_000L, sapling = 0L, ironwood = 2_000_000L)
        repository.setShieldedAmount(TransactionPool.IRONWOOD, Zatoshi(0L))

        repository.onShieldedToggled()

        val selection = repository.selection.value
        assertEquals(emptyMap(), selection.customAmounts)
        assertEquals(
            mapOf(TransactionPool.ORCHARD to TPQDraw.All, TransactionPool.IRONWOOD to TPQDraw.All),
            selection.toSources(withIronwood, TEST_MIN_MOVABLE)
        )
    }

    @Test
    fun untickingShieldedKeepsTheTypedAmounts() {
        val repository = TPQMigrationSelectionRepositoryImpl()
        repository.onShieldedToggled()
        repository.setShieldedAmount(TransactionPool.ORCHARD, Zatoshi(10L))

        repository.onShieldedToggled()

        assertEquals(false, repository.selection.value.includeShielded)
        assertEquals(Zatoshi(10L), repository.selection.value.customAmounts[TransactionPool.ORCHARD])
    }
}
