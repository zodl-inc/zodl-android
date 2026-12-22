package co.electriccoin.zcash.ui.screen.migration.review

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * The Sapling review shows the fee, what stays behind and the public amount warning next to a Confirm action, and an
 * oversize proposal shows only the error with a way back, never a way to confirm.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SaplingReviewContentTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private var confirmations = 0

    private var goBacks = 0

    @Test
    fun readyShowsFeeRemainingWarningAndConfirm() {
        show(MigrationSaplingReviewState.Ready(remaining = stringRes(REMAINING)))

        composeTestRule.onNodeWithText(AMOUNT).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.migrationReview_feeLabel)).assertExists()
        composeTestRule.onNodeWithText(FEE).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_remainingLabel)).assertExists()
        composeTestRule.onNodeWithText(REMAINING).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_remainingNote)).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_onChainWarning)).assertExists()

        composeTestRule
            .onNodeWithText(string(DesignR.string.migrationReview_confirm))
            .assertIsEnabled()
            .assertHasClickAction()
            .performClick()

        assertEquals(1, confirmations)
    }

    @Test
    fun readyWithoutRemainingHidesTheRemainingRow() {
        show(MigrationSaplingReviewState.Ready(remaining = null))

        composeTestRule.onNodeWithText(FEE).assertExists()
        composeTestRule
            .onAllNodesWithText(string(DesignR.string.saplingReview_remainingLabel))
            .assertCountEquals(0)
        composeTestRule
            .onAllNodesWithText(string(DesignR.string.saplingReview_remainingNote))
            .assertCountEquals(0)
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_onChainWarning)).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.migrationReview_confirm)).assertHasClickAction()
    }

    @Test
    fun tooManyNotesShowsErrorWithoutConfirmAndGoBackExits() {
        show(MigrationSaplingReviewState.TooManyNotes(onGoBack = { goBacks++ }))

        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_tooManyNotesTitle)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_tooManyNotesBody)).assertExists()
        composeTestRule.onAllNodesWithText(string(DesignR.string.migrationReview_confirm)).assertCountEquals(0)
        composeTestRule.onAllNodesWithText(string(DesignR.string.migrationReview_signing)).assertCountEquals(0)
        composeTestRule.onAllNodesWithText(FEE).assertCountEquals(0)

        composeTestRule
            .onNodeWithText(string(DesignR.string.saplingReview_goBack))
            .assertHasClickAction()
            .performClick()

        assertEquals(1, goBacks)
        assertEquals(0, confirmations)
    }

    private fun show(sapling: MigrationSaplingReviewState) {
        val state =
            MigrationReviewState(
                mode = MigrationMode.IMMEDIATE,
                totalAmount = stringRes(AMOUNT),
                estimatedDuration = stringRes(""),
                transfers = emptyList(),
                fee = stringRes(FEE),
                onConfirm = { confirmations++ },
                back = BackNavigation.BackHandler {},
                sapling = sapling,
            )
        composeTestRule.setContent {
            context = LocalContext.current
            ZcashTheme { SaplingReviewContent(state, sapling, PaddingValues(0.dp)) }
        }
        composeTestRule.waitForIdle()
    }

    private fun string(id: Int) = context.getString(id)
}

private const val AMOUNT = "3.2 ZEC"
private const val FEE = "0.0003 ZEC"
private const val REMAINING = "0.1 ZEC"
