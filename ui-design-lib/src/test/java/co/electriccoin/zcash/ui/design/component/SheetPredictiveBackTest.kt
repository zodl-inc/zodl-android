package co.electriccoin.zcash.ui.design.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalMaterial3Api::class)
class SheetPredictiveBackTest {
    @Test
    fun translationFollowsProgressLinearlyUpToTheSheetHeight() {
        assertEquals(0f, sheetPredictiveBackTranslation(progress = 0f, sheetHeight = 800f))
        assertEquals(200f, sheetPredictiveBackTranslation(progress = 0.25f, sheetHeight = 800f))
        assertEquals(800f, sheetPredictiveBackTranslation(progress = 1f, sheetHeight = 800f))
    }

    @Test
    fun translationIgnoresProgressOutsideTheGesture() {
        assertEquals(0f, sheetPredictiveBackTranslation(progress = -0.5f, sheetHeight = 800f))
        assertEquals(800f, sheetPredictiveBackTranslation(progress = 1.5f, sheetHeight = 800f))
    }

    @Test
    fun scrimFadesWithProgressFromTheOpenFraction() {
        assertEquals(1f, sheetPredictiveBackScrimFraction(openFraction = 1f, progress = 0f))
        assertEquals(0.75f, sheetPredictiveBackScrimFraction(openFraction = 1f, progress = 0.25f))
        assertEquals(0.25f, sheetPredictiveBackScrimFraction(openFraction = 0.5f, progress = 0.5f))
        assertEquals(0f, sheetPredictiveBackScrimFraction(openFraction = 1f, progress = 1f))
    }

    @Test
    fun scrimIgnoresProgressOutsideTheGesture() {
        assertEquals(1f, sheetPredictiveBackScrimFraction(openFraction = 1f, progress = -1f))
        assertEquals(0f, sheetPredictiveBackScrimFraction(openFraction = 1f, progress = 2f))
    }

    @Test
    fun onlyASheetRestingOpenIsSettled() {
        assertTrue(isSheetSettledOpen(currentValue = SheetValue.Expanded, targetValue = SheetValue.Expanded))
        assertTrue(
            isSheetSettledOpen(
                currentValue = SheetValue.PartiallyExpanded,
                targetValue = SheetValue.PartiallyExpanded
            )
        )
        assertFalse(isSheetSettledOpen(currentValue = SheetValue.Hidden, targetValue = SheetValue.Expanded))
        assertFalse(isSheetSettledOpen(currentValue = SheetValue.Expanded, targetValue = SheetValue.Hidden))
        assertFalse(isSheetSettledOpen(currentValue = SheetValue.Hidden, targetValue = SheetValue.Hidden))
    }

    @Test
    fun onlyASheetStillShownAfterACompletedBackGestureIsStuck() {
        assertTrue(isSheetStuckAfterBack(isDismissed = true, isShown = true))
        assertFalse(isSheetStuckAfterBack(isDismissed = true, isShown = false))
        assertFalse(isSheetStuckAfterBack(isDismissed = false, isShown = true))
        assertFalse(isSheetStuckAfterBack(isDismissed = false, isShown = false))
    }
}
