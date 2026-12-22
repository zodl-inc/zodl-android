package co.electriccoin.zcash.ui.screen.migration.review

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillConfirmingReviewContentTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private var goBacks = 0

    @Test
    fun englishShowsStillConfirmingWithOnlyGoBack() = assertStillConfirming()

    @Test
    @Config(qualifiers = "es")
    fun spanishShowsStillConfirmingWithOnlyGoBack() {
        assertStillConfirming()

        composeTestRule.onNodeWithText("Transferencia aún en confirmación").assertIsDisplayed()
    }

    private fun assertStillConfirming() {
        val state =
            MigrationReviewState(
                mode = MigrationMode.IMMEDIATE,
                totalAmount = stringRes(""),
                estimatedDuration = stringRes(""),
                transfers = emptyList(),
                onConfirm = {},
                back = BackNavigation.BackHandler {},
                stillConfirming = MigrationStillConfirmingState(onGoBack = { goBacks++ }),
            )
        composeTestRule.setContent {
            context = LocalContext.current
            ZcashTheme { MigrationReviewView(state) }
        }

        composeTestRule.onNodeWithText(string(DesignR.string.migrationStillConfirming_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(DesignR.string.migrationStillConfirming_body)).assertIsDisplayed()
        composeTestRule.onAllNodesWithText(string(DesignR.string.migrationReview_confirm)).assertCountEquals(0)
        composeTestRule.onNodeWithText(string(DesignR.string.migrationStillConfirming_goBack)).performClick()
        assertEquals(1, goBacks)
    }

    private fun string(id: Int) = context.getString(id)
}
