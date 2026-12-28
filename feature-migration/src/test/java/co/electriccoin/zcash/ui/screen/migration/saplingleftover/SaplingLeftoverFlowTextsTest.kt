package co.electriccoin.zcash.ui.screen.migration.saplingleftover

import android.content.Context
import android.os.Looper
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import cash.z.ecc.android.sdk.model.SubmitRejection
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.MigrationSweepTransactionProposal
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveTransactionSubmitStateUseCase
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteState
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteView
import co.electriccoin.zcash.ui.screen.migration.customservertor.MigrationCustomServerTorArgs
import co.electriccoin.zcash.ui.screen.migration.customservertor.MigrationCustomServerTorVM
import co.electriccoin.zcash.ui.screen.migration.customservertor.MigrationCustomServerTorView
import co.electriccoin.zcash.ui.screen.migration.lockexplainer.MigrationLockExplainerState
import co.electriccoin.zcash.ui.screen.migration.lockexplainer.MigrationLockExplainerView
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyArgs
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyVM
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyView
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewState
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewView
import co.electriccoin.zcash.ui.screen.migration.review.MigrationSaplingReviewState
import co.electriccoin.zcash.ui.screen.migration.review.MigrationStillConfirmingState
import co.electriccoin.zcash.ui.screen.migration.review.saplingProposal
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressVM
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressView
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import co.electriccoin.zcash.ui.R as UiR
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * Renders, in English and Spanish, the screens reached from the Sapling leftover banner: the lock screen, its
 * explainer, the Tor and custom server sheets, every variant of the Sapling review, and each outcome on the transaction
 * progress screen. No text on them may name Orchard. The Tor sheets and the progress screen get their state from their
 * real view model; for the others the view or the state factory holds the texts. The banner's strings are only looked
 * up here, as it is rendered in HomeSaplingBannerFlickerRegressionTest.
 *
 * Not covered: the generic error dialogs, and the transaction detail opened after a successful transfer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SaplingLeftoverFlowTextsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    /** A screen and a string it has to show, which proves that it was rendered. */
    private class Case(
        val name: String,
        val landmark: Int,
        val content: @Composable () -> Unit,
    )

    @Test
    fun noEnglishScreenNamesOrchard() = assertNoScreenNamesOrchard(gotIt = "Got it")

    @Test
    @Config(qualifiers = "es")
    fun noSpanishScreenNamesOrchard() = assertNoScreenNamesOrchard(gotIt = "Entendido")

    private fun assertNoScreenNamesOrchard(gotIt: String) {
        val cases = lockScreen() + sheets() + reviews() + progress()
        val shown = mutableStateOf(cases.first())
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            context = LocalContext.current
            ZcashTheme { key(shown.value) { shown.value.content() } }
        }
        render()
        assertEquals(gotIt, context.getString(DesignR.string.migration_common_gotIt))

        cases.forEach { case ->
            shown.value = case
            render()
            val texts = texts()
            assertTrue(context.getString(case.landmark) in texts, "${case.name} is not shown: $texts")
            assertNoOrchard(case.name, texts)
        }
        assertNoOrchard("Home banner", bannerTexts())
    }

    /** Steps the clock by hand, as the progress animation never ends; the second pass draws what loaded meanwhile. */
    private fun render() =
        repeat(2) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.mainClock.advanceTimeBy(RENDER_MILLIS)
        }

    private fun lockScreen() =
        listOf(
            "offered" to MigrationCompleteState.previewSapling,
            "migrating" to MigrationCompleteState.previewSapling.copy(isMigrating = true),
            "locking" to MigrationCompleteState.previewSapling.copy(isLocking = true),
            "locked" to MigrationCompleteState.previewSaplingLocked,
        ).map { (name, state) ->
            Case("Lock screen, $name", DesignR.string.saplingLeftover_title) { MigrationCompleteView(state) }
        }

    private fun sheets(): List<Case> {
        val torChoice =
            mockk<IsMigrationTorEnabledStorageProvider>(relaxed = true) { coEvery { this@mockk.get(KEY) } returns true }
        val privacy =
            MigrationPrivacyVM(
                args = MigrationPrivacyArgs(MigrationMode.IMMEDIATE, KEY),
                navigationRouter = mockk(relaxed = true),
                isMigrationTorEnabledStorageProvider = torChoice,
                navigateToError = mockk(relaxed = true),
            )
        val customServer =
            MigrationCustomServerTorVM(
                args = MigrationCustomServerTorArgs(MigrationMode.IMMEDIATE, KEY),
                navigationRouter = mockk(relaxed = true),
                isMigrationTorEnabledStorageProvider = torChoice,
                navigateToError = mockk(relaxed = true),
            )
        return listOf(
            Case("Lock explainer", DesignR.string.migrationLockExplainer_title) {
                MigrationLockExplainerView(MigrationLockExplainerState(onGotIt = {}, back = BACK))
            },
            Case("Tor sheet", DesignR.string.migrationPrivacy_bodyImmediate) {
                val state by privacy.state.collectAsState()
                MigrationPrivacyView(state)
            },
            Case("Custom server sheet", DesignR.string.migrationCustomServerTor_bodyImmediate) {
                val state by customServer.state.collectAsState()
                MigrationCustomServerTorView(state)
            },
        )
    }

    private fun reviews(): List<Case> {
        val everythingMoves = review(MigrationSaplingReviewState.Ready(remaining = null))
        return listOf(
            Case("Review", DesignR.string.saplingReview_fullBalanceBody) { MigrationReviewView(everythingMoves) },
            Case("Review, confirming", DesignR.string.migrationReview_signing) {
                MigrationReviewView(everythingMoves.copy(isConfirming = true))
            },
            Case("Review with a remainder", DesignR.string.saplingReview_remainingNote) {
                MigrationReviewView(review(MigrationSaplingReviewState.Ready(remaining = stringRes("0.1 ZEC"))))
            },
            Case("Review, too many notes", DesignR.string.saplingReview_tooManyNotesTitle) {
                MigrationReviewView(review(MigrationSaplingReviewState.TooManyNotes(onGoBack = {})))
            },
            Case("Review, still confirming", DesignR.string.migrationStillConfirming_title) {
                MigrationReviewView(
                    review(sapling = null).copy(stillConfirming = MigrationStillConfirmingState(onGoBack = {}))
                )
            },
        )
    }

    private fun review(sapling: MigrationSaplingReviewState?) =
        MigrationReviewState(
            mode = MigrationMode.IMMEDIATE,
            totalAmount = stringRes("0.0049 ZEC"),
            estimatedDuration = stringRes(""),
            transfers = emptyList(),
            fee = stringRes("0.0001 ZEC"),
            onConfirm = {},
            back = BACK,
            sapling = sapling,
        )

    private fun progress(): List<Case> {
        val ids = listOf("id")
        val rejected = SubmitResult.Failure(ids, code = 1, description = null)
        return listOf(
            progress("sending", UiR.string.send_confirmation_sending_title, result = null),
            progress("sent", UiR.string.send_success, SubmitResult.Success(ids)),
            progress("pending", UiR.string.send_pendingInfo, SubmitResult.GrpcFailure(ids)),
            progress(
                "timed out",
                UiR.string.send_pendingTimeoutInfo,
                SubmitResult.GrpcFailure(ids, reason = SubmitResult.GrpcFailure.Reason.TIMEOUT)
            ),
            progress("failed", UiR.string.send_failureInfo, rejected),
            progress("too large", UiR.string.send_failureInfo, rejected.copy(rejection = SubmitRejection.TOO_LARGE)),
            progress(
                "partial",
                UiR.string.send_confirmation_multiple_trx_failure_text,
                SubmitResult.Partial(ids, statuses = ids)
            ),
        )
    }

    private fun progress(
        name: String,
        landmark: Int,
        result: SubmitResult?
    ): Case {
        val proposal = MigrationSweepTransactionProposal(amount = Zatoshi(990_000L), proposal = saplingProposal())
        val vm =
            TransactionProgressVM(
                observeTransactionProposal =
                    mockk<ObserveProposalUseCase> { every { this@mockk.invoke() } returns MutableStateFlow(proposal) },
                observeTransactionSubmitState =
                    mockk<ObserveTransactionSubmitStateUseCase> {
                        every { this@mockk.invoke() } returns
                            MutableStateFlow(result?.let { SubmitProposalState.Result(it) })
                    },
                getTransactionProposal = mockk(relaxed = true),
                viewTransactionsAfterSuccessfulProposal = mockk(relaxed = true),
                viewTransactionDetailAfterSuccessfulProposal = mockk(relaxed = true),
                sendEmail = mockk(relaxed = true),
                copyToClipboard = mockk(relaxed = true),
            )
        return Case("Progress, $name", landmark) {
            val state by vm.state.collectAsState()
            state?.let { TransactionProgressView(it) }
        }
    }

    private fun bannerTexts() =
        listOf(
            context.getString(DesignR.string.saplingLeftoverHome_title, "0.005 ZEC"),
            context.getString(DesignR.string.migrationHome_residueSubtitle),
            context.getString(DesignR.string.general_more),
        )

    private fun assertNoOrchard(
        screen: String,
        texts: List<String>
    ) = texts.forEach { assertTrue(!it.contains("orchard", ignoreCase = true), "$screen: $it") }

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
}

private val BACK = BackNavigation.BackHandler {}
private const val KEY = "account-key"
private const val RENDER_MILLIS = 2_000L
