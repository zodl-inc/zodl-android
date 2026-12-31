package co.electriccoin.zcash.ui.design.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.BackNavigation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A new state that arrives while the sheet is hiding shows at once and opens the sheet fully again, while a new
 * state of a sheet that is not hiding leaves its position alone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ZashiInScreenModalBottomSheetTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private var state by mutableStateOf<TestSheetState?>(TestSheetState(FIRST))

    private lateinit var sheetState: SheetState

    @Test
    fun aStateArrivingDuringTheHideShowsAtOnceAndOpensTheSheetFully() {
        showSheet()
        val openOffset = sheetState.requireOffset()
        hidePartly()
        assertTrue(sheetState.requireOffset() > openOffset)

        changeState(TestSheetState(SECOND))
        repeat(FEW_FRAMES) { composeTestRule.mainClock.advanceTimeByFrame() }

        composeTestRule.onAllNodesWithText(SECOND).assertCountEquals(1)
        composeTestRule.onAllNodesWithText(FIRST).assertCountEquals(0)
        assertTrue(sheetState.requireOffset() > openOffset)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(openOffset, sheetState.requireOffset())
        assertEquals(SheetValue.Expanded, sheetState.currentValue)
    }

    @Test
    fun statesArrivingWhileTheSheetComesBackStillOpenItFully() {
        showSheet()
        val openOffset = sheetState.requireOffset()
        hidePartly()

        listOf(SECOND, THIRD).forEach {
            changeState(TestSheetState(it))
            repeat(FEW_FRAMES) { composeTestRule.mainClock.advanceTimeByFrame() }
        }
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(THIRD).assertCountEquals(1)
        assertEquals(openOffset, sheetState.requireOffset())
    }

    @Test
    fun aNewStateOfASheetTheUserIsDismissingByDragDoesNotBringItBack() {
        showSheet()
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithText(FIRST).performTouchInput {
            swipeDown(startY = centerY, endY = bottom, durationMillis = DRAG_MILLIS)
        }
        composeTestRule.mainClock.advanceTimeBy(DRAG_MILLIS)
        assertEquals(SheetValue.Hidden, sheetState.targetValue)

        changeState(TestSheetState(SECOND))
        repeat(FEW_FRAMES) { composeTestRule.mainClock.advanceTimeByFrame() }
        composeTestRule.onAllNodesWithText(SECOND).assertCountEquals(1)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(SheetValue.Hidden, sheetState.currentValue)
    }

    @Test
    fun aHideThatIsNotInterruptedRemovesTheSheetAndTheNextStateShowsIt() {
        showSheet()
        val openOffset = sheetState.requireOffset()

        changeState(null)
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(FIRST).assertCountEquals(0)

        changeState(TestSheetState(SECOND))
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(SECOND).assertCountEquals(1)
        assertEquals(openOffset, sheetState.requireOffset())
    }

    private fun showSheet() {
        composeTestRule.setContent {
            ZcashTheme {
                sheetState = rememberInScreenModalBottomSheetState()
                ZashiInScreenModalBottomSheet(state = state, sheetState = sheetState) {
                    Text(text = it.text, modifier = Modifier.fillMaxWidth().height(300.dp))
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(SheetValue.Expanded, sheetState.currentValue)
    }

    /** Changes the state and tells the composition at once, which a stopped clock would not do by itself. */
    private fun changeState(newState: TestSheetState?) =
        composeTestRule.runOnUiThread {
            state = newState
            Snapshot.sendApplyNotifications()
        }

    /** Starts hiding the sheet and stops the clock while it is on its way down. */
    private fun hidePartly() {
        composeTestRule.mainClock.autoAdvance = false
        changeState(null)
        composeTestRule.mainClock.advanceTimeBy(HIDE_PART_MILLIS)
    }

    private data class TestSheetState(
        val text: String
    ) : ModalBottomSheetState {
        override val back: BackNavigation = BackNavigation.PredictiveBack {}
    }
}

private const val FIRST = "First"
private const val SECOND = "Second"
private const val THIRD = "Third"
private const val HIDE_PART_MILLIS = 100L
private const val DRAG_MILLIS = 100L
private const val FEW_FRAMES = 3
