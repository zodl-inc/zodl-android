package co.electriccoin.zcash.ui.screen.torfailure

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TorFailureButtonOrderTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun turnOffIsBelowRetry() {
        composeTestRule.setContent { ZcashTheme { TorFailureView(TorFailureState.preview) } }
        composeTestRule.waitForIdle()

        assertTrue(bounds(R.string.torFailureSheet_turnOff).top >= bounds(R.string.torFailureSheet_retry).bottom)
    }

    private fun bounds(
        @StringRes text: Int
    ) = composeTestRule
        .onNodeWithText(ApplicationProvider.getApplicationContext<Context>().getString(text))
        .getUnclippedBoundsInRoot()
}
