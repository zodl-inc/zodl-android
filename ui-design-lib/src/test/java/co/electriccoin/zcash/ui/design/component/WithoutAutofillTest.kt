package co.electriccoin.zcash.ui.design.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.NOT_APPLICABLE_CONTENT_TYPE
import co.electriccoin.zcash.ui.design.util.stringRes
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/**
 * The fields a recovery phrase and a viewing key are typed into are not offered to password
 * managers, although their password keyboard makes Compose mark them as passwords.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WithoutAutofillTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun everySeedWordFieldIsLeftOutOfAutofill() {
        val seed =
            SeedTextFieldState(
                values =
                    List(WORD_COUNT) {
                        SeedWordTextFieldState(
                            innerState = SeedWordInnerTextFieldState(value = ""),
                            isError = false,
                            onValueChange = {},
                        )
                    }
            )
        composeTestRule.setContent {
            ZcashTheme {
                ZashiSeedTextField(state = seed, wordModifier = { Modifier.testTag(WORD_TAG) })
            }
        }

        composeTestRule
            .onAllNodesWithTag(WORD_TAG)
            .assertCountEquals(WORD_COUNT)
            .assertAll(isLeftOutOfAutofill())
    }

    @Test
    fun theViewingKeyFieldIsLeftOutOfAutofill() {
        composeTestRule.setContent {
            ZcashTheme {
                ZodlViewingKeyTextField(state = TextFieldState(value = stringRes("uview1"), onValueChange = {}))
            }
        }

        composeTestRule.onNode(hasSetTextAction()).assert(isLeftOutOfAutofill())
    }

    private fun isLeftOutOfAutofill() =
        SemanticsMatcher.expectValue(SemanticsProperties.ContentType, NOT_APPLICABLE_CONTENT_TYPE) and
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDataType, ContentDataType.None)

    private companion object {
        const val WORD_COUNT = 12
        const val WORD_TAG = "seedWordField"
    }
}
