package co.electriccoin.zcash.ui.screen.torfailure

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferState
import co.electriccoin.zcash.ui.screen.slowtoroffer.SlowTorOfferView
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue

/** One sheet can replace the other under the user's finger, so turning Tor off is the lower button on both. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TorOffSheetsButtonOrderTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun turnOffIsBelowRetryOnTheTorFailureSheet() =
        assertTurnOffIsBelow(R.string.torFailureSheet_retry) { TorFailureView(TorFailureState.preview) }

    @Test
    fun turnOffIsBelowKeepOnTheSlowTorSheet() =
        assertTurnOffIsBelow(R.string.slowTorOfferSheet_keep) { SlowTorOfferView(SlowTorOfferState.preview) }

    private fun assertTurnOffIsBelow(
        @StringRes upper: Int,
        sheet: @Composable () -> Unit
    ) {
        composeTestRule.setContent { ZcashTheme { sheet() } }
        composeTestRule.waitForIdle()

        assertTrue(bounds(R.string.torFailureSheet_turnOff).top >= bounds(upper).bottom)
    }

    private fun bounds(
        @StringRes text: Int
    ) = composeTestRule
        .onNodeWithText(ApplicationProvider.getApplicationContext<Context>().getString(text))
        .getUnclippedBoundsInRoot()
}
