package co.electriccoin.zcash.ui.design.component

import kotlin.test.Test
import kotlin.test.assertEquals

class SeedTextFieldHandleTest {
    @Test
    fun nextOnTheLastFieldReleasesTheFocusForEveryLength() {
        listOf(12, 18, 24).forEach { wordCount ->
            val handle = SeedTextFieldHandle(state(wordCount), selectedIndex = wordCount - 2)

            handle.requestNextFocus()
            assertEquals(wordCount - 1, handle.selectedIndex)

            handle.requestNextFocus()
            assertEquals(-1, handle.selectedIndex)
        }
    }

    private fun state(wordCount: Int) =
        SeedTextFieldState(
            List(wordCount) {
                SeedWordTextFieldState(
                    innerState = SeedWordInnerTextFieldState(""),
                    onValueChange = {},
                    isError = false
                )
            }
        )
}
