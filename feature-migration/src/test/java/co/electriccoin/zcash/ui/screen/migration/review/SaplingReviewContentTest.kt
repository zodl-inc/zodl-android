package co.electriccoin.zcash.ui.screen.migration.review

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.BackNavigation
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
import kotlin.test.assertNull
import kotlin.test.assertSame
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * The Sapling review shows the fee, what stays behind and the public amount warning next to a Confirm action. An
 * oversize proposal shows a bottom sheet over the review whose only action goes back, never a way to confirm.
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
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_body)).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.migrationReview_feeLabel)).assertExists()
        composeTestRule.onNodeWithText(FEE).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_remainingLabel)).assertExists()
        composeTestRule.onNodeWithText(REMAINING).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_remainingNote)).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_onChainWarning)).assertExists()
        assertAbsent(
            string(DesignR.string.saplingReview_fullBalanceBody),
            string(DesignR.string.saplingReview_tooManyNotesTitle),
        )
        assertNull(ShadowDialog.getLatestDialog())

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
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_fullBalanceBody)).assertExists()
        assertAbsent(
            string(DesignR.string.saplingReview_body),
            string(DesignR.string.saplingReview_remainingLabel),
            string(DesignR.string.saplingReview_remainingNote),
        )
        composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_onChainWarning)).assertExists()
        composeTestRule.onNodeWithText(string(DesignR.string.migrationReview_confirm)).assertHasClickAction()
    }

    @Test
    fun tooManyNotesIsABottomSheetWithOnlyGoBack() {
        showTooManyNotes()

        val title = composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_tooManyNotesTitle))
        title.assertIsDisplayed()
        assertEquals("Too Large for One Transfer", string(DesignR.string.saplingReview_tooManyNotesTitle))
        assertInSheet(title)
        val body = composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_tooManyNotesBody))
        body.assertIsDisplayed()
        assertInSheet(body)
        assertAbsent(
            string(DesignR.string.migrationReview_confirm),
            string(DesignR.string.migrationReview_signing),
            string(DesignR.string.migrationReview_startMigration),
            string(DesignR.string.migrationSetup_automaticTitle),
            string(DesignR.string.migrationReview_feeLabel),
            string(DesignR.string.saplingReview_amountLabel),
            AMOUNT,
            FEE,
        )
        // The sheet's single labelled action; the review header's back button has no text.
        composeTestRule
            .onAllNodes(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
            .assertCountEquals(1)

        val goBack = composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_goBack))
        assertInSheet(goBack)
        goBack.assertIsDisplayed().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, goBacks)
        assertEquals(0, confirmations)
    }

    @Test
    fun systemBackOnTheTooManyNotesSheetGoesBackOnce() {
        showTooManyNotes()

        composeTestRule.runOnUiThread {
            assertIs<ComponentDialog>(ShadowDialog.getLatestDialog()).onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertEquals(1, goBacks)
        assertEquals(0, confirmations)
    }

    @Test
    fun dismissingTheTooManyNotesSheetGoesBackOnce() {
        showTooManyNotes()

        composeTestRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .onFirst()
            .performSemanticsAction(SemanticsActions.Dismiss)
        composeTestRule.waitForIdle()

        assertEquals(1, goBacks)
        assertEquals(0, confirmations)
    }

    private fun showTooManyNotes() {
        val onGoBack: () -> Unit = { goBacks++ }
        show(MigrationSaplingReviewState.TooManyNotes(onGoBack), BackNavigation.BackHandler(onGoBack))
    }

    private fun show(
        sapling: MigrationSaplingReviewState,
        back: BackNavigation = BackNavigation.BackHandler {},
    ) {
        val state =
            MigrationReviewState(
                mode = MigrationMode.IMMEDIATE,
                totalAmount = stringRes(AMOUNT),
                estimatedDuration = stringRes(""),
                transfers = emptyList(),
                fee = stringRes(FEE),
                onConfirm = { confirmations++ },
                back = back,
                sapling = sapling,
            )
        composeTestRule.setContent {
            context = LocalContext.current
            ZcashTheme { MigrationReviewView(state) }
        }
        composeTestRule.waitForIdle()
    }

    /** The node is laid out in the shown dialog window of the modal sheet, not in the screen behind it. */
    private fun assertInSheet(node: SemanticsNodeInteraction) {
        val dialog = assertIs<ComponentDialog>(ShadowDialog.getLatestDialog())
        val root = assertIs<ViewRootForTest>(node.fetchSemanticsNode().root)
        assertSame(dialog.window?.decorView, root.view.rootView)
    }

    private fun assertAbsent(vararg texts: String) =
        texts.forEach { composeTestRule.onAllNodesWithText(it).assertCountEquals(0) }

    private fun string(id: Int) = context.getString(id)
}

private const val AMOUNT = "3.2 ZEC"
private const val FEE = "0.0003 ZEC"
private const val REMAINING = "0.1 ZEC"
