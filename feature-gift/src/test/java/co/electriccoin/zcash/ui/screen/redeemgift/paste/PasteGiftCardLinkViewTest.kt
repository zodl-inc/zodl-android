package co.electriccoin.zcash.ui.screen.redeemgift.paste

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/**
 * A gift card link carries the card's spending secret, so the field it is pasted into is not offered
 * to password managers, whether the text in it is a valid link or not.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PasteGiftCardLinkViewTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private var state by mutableStateOf(PasteGiftCardLinkState.preview)

    @Test
    fun theLinkFieldIsLeftOutOfAutofillWhateverIsInIt() {
        composeTestRule.setContent { ZcashTheme { PasteGiftCardLinkView(state) } }
        composeTestRule.onNode(hasSetTextAction()).assert(isLeftOutOfAutofill)

        state = PasteGiftCardLinkState.previewPasted
        composeTestRule.onNode(hasSetTextAction()).assert(isLeftOutOfAutofill)

        state = PasteGiftCardLinkState.previewInvalid
        composeTestRule.onNode(hasSetTextAction()).assert(isLeftOutOfAutofill)
    }

    /** Compose sets no content type for this field's keyboard, so having one means it was marked. */
    private val isLeftOutOfAutofill =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentType) and
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDataType, ContentDataType.None)
}
