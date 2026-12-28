package co.electriccoin.zcash.ui.screen.migration.complete

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import co.electriccoin.zcash.ui.design.R as DesignR

/** The texts the shared result screen shows, top to bottom, for each Orchard variant and for the Sapling leftover. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MigrationCompleteContentTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Test
    fun theOrchardCelebrationKeepsItsTexts() =
        assertTexts(MigrationCompleteState.preview) {
            celebration(withLeftover = true) +
                listOf(
                    string(DesignR.string.migrationComplete_orchardBalanceRemainingTitle),
                    string(DesignR.string.migrationComplete_orchardBalanceRemainingBody, LEFT),
                ) + choices()
        }

    @Test
    fun theLockedOrchardCelebrationKeepsItsTexts() =
        assertTexts(MigrationCompleteState.previewLocked) {
            celebration(withLeftover = true) +
                listOf(
                    string(DesignR.string.migrationComplete_orchardBalanceLockedTitle),
                    string(DesignR.string.migrationComplete_orchardBalanceLockedBody, LEFT),
                    string(DesignR.string.migration_common_gotIt),
                )
        }

    @Test
    fun theOrchardCelebrationWithNothingLeftKeepsItsTexts() =
        assertTexts(MigrationCompleteState.previewNoRemainder) {
            celebration(withLeftover = false) + string(DesignR.string.migration_common_gotIt)
        }

    @Test
    fun theOrchardResidueKeepsItsTexts() =
        assertTexts(MigrationCompleteState.previewResidueOnly) {
            listOf(
                string(DesignR.string.migrationComplete_residueTitle),
                string(DesignR.string.migrationComplete_residueSubtitle),
                string(DesignR.string.migrationComplete_inIronwoodLabel),
                IRONWOOD,
                string(DesignR.string.migrationComplete_leftInOrchardLabel),
                LEFT,
                string(DesignR.string.migrationComplete_orchardBalanceRemainingTitle),
                string(DesignR.string.migrationComplete_residueRecommendationBody, LEFT),
            ) + choices()
        }

    @Test
    fun theSaplingLeftoverShowsSaplingTextsOnly() {
        assertTexts(MigrationCompleteState.previewSapling) {
            leftover() +
                listOf(
                    string(DesignR.string.saplingLeftover_remainingTitle),
                    string(DesignR.string.saplingLeftover_remainingBody, LEFT),
                ) + choices()
        }
        assertNoOrchard(texts())
    }

    @Test
    fun theLockedSaplingLeftoverShowsSaplingTextsOnly() {
        assertTexts(MigrationCompleteState.previewSaplingLocked) {
            leftover() +
                listOf(
                    string(DesignR.string.saplingLeftover_lockedTitle),
                    string(DesignR.string.saplingLeftover_lockedBody, LEFT),
                    string(DesignR.string.migration_common_gotIt),
                )
        }
        assertNoOrchard(texts())
    }

    @Test
    fun theSaplingStringsNeverNameOrchard() {
        listOf("values", "values-es").forEach { folder ->
            val file = File("../ui-design-lib/src/main/res/ui/common/$folder/sapling_leftover.xml")
            assertTrue(file.isFile, "$file is missing")
            assertNoOrchard(listOf(file.readText()))
        }
    }

    private fun celebration(withLeftover: Boolean) =
        listOfNotNull(
            string(DesignR.string.migrationComplete_title),
            string(DesignR.string.migrationComplete_subtitle),
            string(DesignR.string.migrationComplete_totalTransferredLabel),
            IRONWOOD,
            string(DesignR.string.migrationComplete_remainingDustLabel).takeIf { withLeftover },
            LEFT.takeIf { withLeftover },
            string(DesignR.string.migrationComplete_transfersLabel),
            "5 of 5 sent",
            string(DesignR.string.migrationComplete_durationLabel),
            "~24 hours",
        )

    private fun leftover() =
        listOf(
            string(DesignR.string.saplingLeftover_title),
            string(DesignR.string.saplingLeftover_subtitle),
            string(DesignR.string.migrationComplete_inIronwoodLabel),
            IRONWOOD,
            string(DesignR.string.saplingLeftover_lockedLabel),
            "0.005 ZEC",
            string(DesignR.string.saplingLeftover_pendingLabel),
            "0.001 ZEC",
            string(DesignR.string.saplingLeftover_leftLabel),
            LEFT,
        )

    private fun choices() =
        listOf(
            string(DesignR.string.migrationComplete_migrateAnyway),
            string(DesignR.string.migrationComplete_lockBalance),
        )

    private fun assertTexts(
        state: MigrationCompleteState,
        expected: () -> List<String>
    ) {
        show(state)
        assertEquals(expected(), texts())
    }

    private fun assertNoOrchard(texts: List<String>) {
        assertTrue(texts.isNotEmpty())
        texts.forEach { assertTrue(!it.contains("orchard", ignoreCase = true), it) }
    }

    private fun show(state: MigrationCompleteState) {
        composeTestRule.setContent {
            context = LocalContext.current
            ZcashTheme { MigrationCompleteView(state) }
        }
        composeTestRule.waitForIdle()
    }

    private fun texts(): List<String> =
        composeTestRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .map { it.text }
            }

    private fun string(
        id: Int,
        vararg args: Any
    ) = context.getString(id, *args)
}

private const val IRONWOOD = "12.458 ZEC"
private const val LEFT = "0.008 ZEC"
