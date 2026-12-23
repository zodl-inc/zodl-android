package co.electriccoin.zcash.ui.screen.migration.review

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupGate
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupState
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupView
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * Opt-in Robolectric renders of the Sapling move and still-confirming screens, synthetic data only. Skipped unless
 * [OUTPUT_DIR_VARIABLE] names an absolute directory that is not inside a git working tree. Each PNG is written only
 * after the assertions describing its state have passed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [RENDER_SDK], qualifiers = ENGLISH)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SaplingScreenshotEvidenceTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private lateinit var rootView: View

    private var outputDirectory: File? = null

    @Before
    fun requireOptIn() {
        val path = System.getenv(OUTPUT_DIR_VARIABLE)
        assumeTrue("$OUTPUT_DIR_VARIABLE is not set", !path.isNullOrBlank())
        val requested = File(requireNotNull(path))
        require(requested.isAbsolute) { "$OUTPUT_DIR_VARIABLE must be absolute" }
        val directory = requested.canonicalFile
        require(generateSequence(directory) { it.parentFile }.none { File(it, ".git").exists() }) {
            "$OUTPUT_DIR_VARIABLE must be outside any git working tree"
        }
        outputDirectory = directory
    }

    @Test
    fun readyWithRemainingEnglish() = ready("sapling-ready-remaining-en", REMAINING)

    @Test
    @Config(sdk = [RENDER_SDK], qualifiers = SPANISH)
    fun readyWithRemainingSpanish() = ready("sapling-ready-remaining-es", REMAINING)

    @Test
    fun readyWithoutRemainingEnglish() = ready("sapling-ready-no-remaining-en", null)

    @Test
    @Config(sdk = [RENDER_SDK], qualifiers = SPANISH)
    fun readyWithoutRemainingSpanish() = ready("sapling-ready-no-remaining-es", null)

    @Test
    fun tooManyNotesEnglish() = tooManyNotes("sapling-too-many-notes-en")

    @Test
    @Config(sdk = [RENDER_SDK], qualifiers = SPANISH)
    fun tooManyNotesSpanish() = tooManyNotes("sapling-too-many-notes-es")

    @Test
    fun setupWithPrivacyOptionDisabledEnglish() = setup("sapling-setup-privacy-disabled-en")

    @Test
    @Config(sdk = [RENDER_SDK], qualifiers = SPANISH)
    fun setupWithPrivacyOptionDisabledSpanish() = setup("sapling-setup-privacy-disabled-es")

    @Test
    fun stillConfirmingEnglish() = stillConfirming("migration-still-confirming-en")

    @Test
    @Config(sdk = [RENDER_SDK], qualifiers = SPANISH)
    fun stillConfirmingSpanish() = stillConfirming("migration-still-confirming-es")

    private fun stillConfirming(name: String) {
        show { MigrationReviewView(stillConfirmingReviewState(MigrationMode.IMMEDIATE) {}) }

        assertDisplayed(
            DesignR.string.migrationStillConfirming_title,
            DesignR.string.migrationStillConfirming_body,
        )
        composeTestRule
            .onNodeWithText(string(DesignR.string.migrationStillConfirming_goBack))
            .assertIsDisplayed()
            .assertIsEnabled()
        assertAbsent(
            string(DesignR.string.migrationReview_confirm),
            string(DesignR.string.migrationReview_signing),
            string(DesignR.string.migrationReview_feeLabel),
            AMOUNT,
            FEE,
        )
        // Only the header's back button and Go Back can be clicked.
        composeTestRule.onAllNodes(hasClickAction()).assertCountEquals(2)

        capture(name)
    }

    private fun ready(
        name: String,
        remaining: String?,
    ) {
        show { MigrationReviewView(reviewState(MigrationSaplingReviewState.Ready(remaining?.let { stringRes(it) }))) }

        assertDisplayed(
            DesignR.string.saplingReview_title,
            if (remaining == null) {
                DesignR.string.saplingReview_fullBalanceBody
            } else {
                DesignR.string.saplingReview_body
            },
            DesignR.string.saplingReview_amountLabel,
            DesignR.string.migrationReview_feeLabel,
            DesignR.string.saplingReview_onChainWarning,
        )
        composeTestRule.onNodeWithText(AMOUNT).assertIsDisplayed()
        composeTestRule.onNodeWithText(FEE).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(string(DesignR.string.migrationReview_confirm))
            .assertIsDisplayed()
            .assertIsEnabled()
        if (remaining == null) {
            assertAbsent(
                string(DesignR.string.saplingReview_remainingLabel),
                string(DesignR.string.saplingReview_remainingNote),
                REMAINING,
            )
        } else {
            assertDisplayed(
                DesignR.string.saplingReview_remainingLabel,
                DesignR.string.saplingReview_remainingNote,
            )
            composeTestRule.onNodeWithText(remaining).assertIsDisplayed()
        }

        capture(name)
    }

    private fun tooManyNotes(name: String) {
        show { MigrationReviewView(reviewState(MigrationSaplingReviewState.TooManyNotes(onGoBack = {}))) }

        assertDisplayed(
            DesignR.string.saplingReview_tooManyNotesTitle,
            DesignR.string.saplingReview_tooManyNotesBody,
            DesignR.string.saplingReview_goBack,
        )
        assertAbsent(
            string(DesignR.string.migrationReview_confirm),
            string(DesignR.string.migrationReview_signing),
            string(DesignR.string.migrationReview_feeLabel),
            string(DesignR.string.migrationSetup_automaticTitle),
            AMOUNT,
            FEE,
        )

        // The sheet lives in its own dialog window, which the activity's view tree does not draw.
        val dialog = assertIs<ComponentDialog>(ShadowDialog.getLatestDialog())
        assertTrue(dialog.isShowing, "The sheet of $name is not shown")
        val title = composeTestRule.onNodeWithText(string(DesignR.string.saplingReview_tooManyNotesTitle))
        val sheetView = requireNotNull(dialog.window).decorView
        assertSame(sheetView, assertIs<ViewRootForTest>(title.fetchSemanticsNode().root).view.rootView)

        capture(name, sheetView)
    }

    private fun setup(name: String) {
        show {
            MigrationSetupView(
                MigrationSetupState(
                    orchardBalance = stringRes(AMOUNT),
                    fiatBalance = null,
                    isKeystone = false,
                    mode = MigrationMode.IMMEDIATE,
                    onModeChange = {},
                    onFindOutMore = {},
                    onConfirm = {},
                    back = BackNavigation.BackHandler {},
                    gate =
                        MigrationSetupGate.ScheduledPaused(
                            stringRes(DesignR.string.migrationSetup_saplingAutomaticUnavailable)
                        ),
                    isSapling = true,
                )
            )
        }

        composeTestRule
            .onNodeWithText(string(DesignR.string.migrationSetup_saplingAutomaticUnavailable))
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule
            .onNodeWithText(string(DesignR.string.migrationSetup_immediateTitle))
            .assertIsDisplayed()
            .assertIsSelected()
        assertDisplayed(DesignR.string.general_next)

        capture(name)
    }

    private fun reviewState(sapling: MigrationSaplingReviewState) =
        MigrationReviewState(
            mode = MigrationMode.IMMEDIATE,
            totalAmount = stringRes(AMOUNT),
            estimatedDuration = stringRes(""),
            transfers = emptyList(),
            fee = stringRes(FEE),
            onConfirm = {},
            back = BackNavigation.BackHandler {},
            sapling = sapling,
        )

    private fun show(content: @Composable () -> Unit) {
        composeTestRule.setContent {
            context = LocalContext.current
            rootView = LocalView.current.rootView
            ZcashTheme { content() }
        }
        composeTestRule.waitForIdle()
    }

    private fun assertDisplayed(vararg ids: Int) =
        ids.forEach { composeTestRule.onNodeWithText(string(it)).assertIsDisplayed() }

    private fun assertAbsent(vararg texts: String) =
        texts.forEach { composeTestRule.onAllNodesWithText(it).assertCountEquals(0) }

    private fun capture(
        name: String,
        sheetView: View? = null,
    ) {
        val bitmap = render(sheetView)
        assertTrue(distinctColors(bitmap) > MINIMUM_COLORS, "Render of $name looks blank")
        if (sheetView != null) {
            assertFalse(bitmap.sameAs(render()), "The sheet is missing from the render of $name")
        }

        val directory = requireNotNull(outputDirectory)
        if (!directory.exists()) {
            Files.createDirectories(
                directory.toPath(),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
            )
        }
        val file = File(directory, "$name.png")
        require(!file.exists()) { "$file already exists; originals are never overwritten" }
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
    }

    /**
     * Draws the window's view tree, then the sheet's dialog window over it; `captureToImage` times out waiting for a
     * redraw under Robolectric. The window manager's dim behind a dialog is not a view, so it is not in the render.
     */
    private fun render(sheetView: View? = null): Bitmap =
        composeTestRule.runOnIdle {
            val bitmap = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            rootView.draw(canvas)
            sheetView?.let {
                val screen = IntArray(2).also(rootView::getLocationOnScreen)
                val sheet = IntArray(2).also(it::getLocationOnScreen)
                canvas.translate((sheet[0] - screen[0]).toFloat(), (sheet[1] - screen[1]).toFloat())
                it.draw(canvas)
            }
            bitmap
        }

    private fun distinctColors(bitmap: Bitmap): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.toHashSet().size
    }

    private fun string(id: Int) = context.getString(id)
}

// API 32: from API 33 the frosted header uses an AGSL shader that the software canvas render cannot compile.
private const val RENDER_SDK = 32
private const val OUTPUT_DIR_VARIABLE = "ZODL_SCREENSHOT_DIR"
private const val ENGLISH = "en-rUS-w411dp-h891dp-xhdpi"
private const val SPANISH = "es-rES-w411dp-h891dp-xhdpi"
private const val MINIMUM_COLORS = 16
private const val AMOUNT = "3.2145 ZEC"
private const val FEE = "0.00015 ZEC"
private const val REMAINING = "0.1 ZEC"
