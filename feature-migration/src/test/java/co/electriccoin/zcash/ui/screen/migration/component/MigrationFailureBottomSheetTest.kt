package co.electriccoin.zcash.ui.screen.migration.component

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import co.electriccoin.zcash.ui.common.model.migration.MigrationTransferFailureState
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.stringRes
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Back dismisses the failure sheet while it is shown, and does nothing while the sheet slides away after Retry, when
 * the retry already runs on the screen that the dismissal would leave.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MigrationFailureBottomSheetTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private var dismissals = 0

    private var state by mutableStateOf<MigrationTransferFailureState?>(
        MigrationTransferFailureState(
            message = stringRes(MESSAGE),
            onRetry = {},
            onDismiss = {
                dismissals++
                hide()
            }
        )
    )

    @Test
    fun backDismissesTheShownSheet() {
        showSheet()

        pressBack()
        composeTestRule.waitForIdle()

        assertEquals(1, dismissals)
        composeTestRule.onAllNodesWithText(MESSAGE).assertCountEquals(0)
    }

    @Test
    fun backWhileTheSheetHidesAfterRetryDismissesNothing() {
        showSheet()
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnUiThread { hide() }
        composeTestRule.mainClock.advanceTimeBy(HIDE_PART_MILLIS)
        composeTestRule.onAllNodesWithText(MESSAGE).assertCountEquals(1)

        pressBack()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        assertEquals(0, dismissals)
        composeTestRule.onAllNodesWithText(MESSAGE).assertCountEquals(0)
    }

    private fun showSheet() {
        composeTestRule.setContent { ZcashTheme { MigrationFailureBottomSheet(state) } }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(MESSAGE).assertCountEquals(1)
    }

    private fun pressBack() =
        composeTestRule.runOnUiThread {
            assertIs<ComponentDialog>(ShadowDialog.getLatestDialog()).onBackPressedDispatcher.onBackPressed()
        }

    /** Turns the state null and tells the composition at once, which a stopped clock would not do by itself. */
    private fun hide() {
        state = null
        Snapshot.sendApplyNotifications()
    }
}

private const val MESSAGE = "The transfer failed"
private const val HIDE_PART_MILLIS = 100L
