package co.electriccoin.zcash.ui.screen.transactionhistory

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip318Kind
import co.electriccoin.zcash.ui.common.mapper.ActivityMapper
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.usecase.ActivityData
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import kotlin.test.Test

/**
 * A failed move to PQ transparent shows the amount that arrived, and Hide Balances redacts it like every other row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActivityViewTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun aFailedTPQMoveShowsItsAmount() {
        show(balancesAvailable = true)

        node(AMOUNT).assertExists()
        node(hidden()).assertDoesNotExist()
    }

    @Test
    fun hideBalancesRedactsTheAmountOfAFailedTPQMove() {
        show(balancesAvailable = false)

        node(AMOUNT).assertDoesNotExist()
        node(hidden()).assertExists()
    }

    private fun show(balancesAvailable: Boolean) {
        val overview =
            mockk<TransactionOverview> {
                every { zip318Kind } returns Zip318Kind.NOT_CLASSIFIED
                every { tpqReceived } returns Zatoshi(452_280_000)
                every { minedHeight } returns null
            }
        val failed =
            SendTransaction.Failed(
                TransactionId.new(ByteArray(32) { 1 }),
                Zatoshi(100_000),
                null,
                0,
                null,
                emptyList(),
                overview,
                null
            )
        val state =
            ActivityMapper().createTransactionState(
                ActivityData.ByTransaction(failed, TransactionMetadata(false, false, null, null)),
                Instant.EPOCH,
                {},
                {},
                {}
            )
        composeTestRule.setContent { ZcashTheme(balancesAvailable = balancesAvailable) { Activity(state) } }
        composeTestRule.waitForIdle()
    }

    private fun node(text: String) = composeTestRule.onNode(hasText(text, substring = true))

    private fun hidden() = RuntimeEnvironment.getApplication().getString(R.string.general_hideBalancesMost)
}

private const val AMOUNT = "4.5228"
