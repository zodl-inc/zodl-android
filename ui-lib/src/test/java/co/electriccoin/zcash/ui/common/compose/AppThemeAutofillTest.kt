package co.electriccoin.zcash.ui.common.compose

import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import co.electriccoin.zcash.ui.R
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import androidx.core.splashscreen.R as SplashScreenR

/**
 * The theme the app runs in after its splash screen leaves everything out of the autofill requests
 * Android makes on its own, also what is shown in a window of its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppThemeAutofillTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val views = mutableMapOf<String, View>()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun everyWindowOfTheAppIsLeftOutOfAutofill() {
        composeTestRule.runOnUiThread { composeTestRule.activity.setTheme(themeAfterSplashScreen()) }
        composeTestRule.setContent {
            CaptureView("screen")
            Dialog(onDismissRequest = {}) { CaptureView("dialog") }
            ModalBottomSheet(onDismissRequest = {}) { CaptureView("sheet") }
            Popup { CaptureView("popup") }
        }

        val important = composeTestRule.runOnIdle { views.mapValues { (_, view) -> view.isImportantForAutofill } }

        assertEquals(mapOf("screen" to false, "dialog" to false, "sheet" to false, "popup" to false), important)
    }

    @Composable
    private fun CaptureView(name: String) {
        val view = LocalView.current
        SideEffect { views[name] = view }
    }

    private fun themeAfterSplashScreen(): Int {
        val value = TypedValue()
        ContextThemeWrapper(composeTestRule.activity, R.style.Theme_App_Starting)
            .theme
            .resolveAttribute(SplashScreenR.attr.postSplashScreenTheme, value, true)
        return value.resourceId
    }
}
