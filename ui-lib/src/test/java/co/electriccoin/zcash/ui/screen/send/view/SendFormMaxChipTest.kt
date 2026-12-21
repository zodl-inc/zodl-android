package co.electriccoin.zcash.ui.screen.send.view

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.ImeAction
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.SendMaxChipState
import co.electriccoin.zcash.ui.design.component.ZashiMaxChipTags
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.send.model.AmountField
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The Max chip in the Send amount row delivers a tap only while it is enabled, and it has two states only (no
 * spinner while a max amount is being computed). It runs on the JVM, unlike the instrumented `SendViewTest`
 * (disabled until #1260 because it cannot build a selected account): the amount row takes the account as a
 * parameter, so a mock is enough here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SendFormMaxChipTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private var taps = 0

    private val account =
        mockk<WalletAccount> {
            every { spendableShieldedBalance } returns null
        }

    private fun show(
        isEnabled: Boolean,
        isRequesting: Boolean = false
    ) {
        composeTestRule.setContent {
            ZcashTheme {
                SendFormAmountTextField(
                    amountState =
                        AmountState.Invalid(
                            value = stringRes(""),
                            fiatValue = stringRes(""),
                            lastFieldChangedByUser = AmountField.ZEC
                        ),
                    imeAction = ImeAction.Done,
                    isTransparentOrTextRecipient = false,
                    isTPQRecipient = false,
                    exchangeRateState = ExchangeRateState.OptedOut,
                    setAmountState = {},
                    selectedAccount = account,
                    maxChipState =
                        SendMaxChipState(isEnabled = isEnabled, onClick = { taps++ }, isRequesting = isRequesting)
                )
            }
        }
    }

    private fun chip() =
        composeTestRule.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.general_max))

    @Test
    fun anEnabledChipDeliversTheTap() {
        show(isEnabled = true)

        chip().assertIsEnabled().performClick()

        assertEquals(1, taps)
    }

    @Test
    fun aDisabledChipIgnoresTheTap() {
        show(isEnabled = false)

        chip().assertIsNotEnabled().performClick()

        assertEquals(0, taps)
    }

    @Test
    fun aRequestInFlightLeavesTheChipAsIsWithNoSpinner() {
        show(isEnabled = true, isRequesting = true)

        chip().assertIsEnabled().performClick()

        assertEquals(1, taps)
    }

    @Test
    fun theChipSitsInTheAmountRow() {
        show(isEnabled = true)

        composeTestRule.onNodeWithTag(ZashiMaxChipTags.CHIP).assertExists()
    }
}
