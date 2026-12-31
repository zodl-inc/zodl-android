package co.electriccoin.zcash.ui.screen.home.syncing

import kotlin.test.Test
import kotlin.test.assertEquals

class WalletSyncingMessageStateTest {
    private fun isKnown(progress: Float) = WalletSyncingMessageState(progress = progress, onClick = {}).isProgressKnown

    @Test
    fun aFigureBelowOneHundredPercentIsShown() {
        for (progress in listOf(0f, 0.1f, 37.5f, 99.9f, 99.94f)) {
            assertEquals(true, isKnown(progress), "progress $progress")
        }
    }

    @Test
    fun aFigureThatThePrintedTitleRoundsToOneHundredShowsTheSpinner() {
        for (progress in listOf(99.96f, 99.99f)) {
            assertEquals(false, isKnown(progress), "progress $progress")
        }
    }

    @Test
    fun oneHundredPercentAndAboveShowsTheSpinnerWithThePlainTitle() {
        for (progress in listOf(100f, 100.0001f, 250f)) {
            assertEquals(false, isKnown(progress), "progress $progress")
        }
    }

    @Test
    fun aNegativeFigureShowsTheSpinnerWithThePlainTitle() {
        assertEquals(false, isKnown(-1f))
    }
}
