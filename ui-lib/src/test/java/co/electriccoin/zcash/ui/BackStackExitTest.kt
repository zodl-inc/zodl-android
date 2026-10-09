package co.electriccoin.zcash.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [routesLeftBackStack] reports a watched route only once it is gone from the back stack, so a screen opened
 * forward from a watched form does not end the form's work, while any pop that removes the form does.
 */
class BackStackExitTest {
    private val watched = setOf(SWAP, PAY)

    @Test
    fun popOfAWatchedFormReportsIt() {
        assertEquals(
            setOf(SWAP),
            routesLeftBackStack(previous = listOf(HOME, SWAP), current = listOf(HOME), watched = watched)
        )
    }

    @Test
    fun forwardNavigationFromAWatchedFormReportsNothing() {
        assertEquals(
            emptySet(),
            routesLeftBackStack(previous = listOf(HOME, SWAP), current = listOf(HOME, SWAP, QUOTE), watched = watched)
        )
    }

    @Test
    fun popOfAScreenAboveAWatchedFormReportsNothing() {
        assertEquals(
            emptySet(),
            routesLeftBackStack(previous = listOf(HOME, PAY, QUOTE), current = listOf(HOME, PAY), watched = watched)
        )
    }

    @Test
    fun popBackToTheRootFromDeepInTheFlowReportsTheForm() {
        assertEquals(
            setOf(PAY),
            routesLeftBackStack(previous = listOf(HOME, PAY, QUOTE), current = listOf(HOME), watched = watched)
        )
    }

    @Test
    fun replacingAWatchedFormReportsIt() {
        assertEquals(
            setOf(SWAP),
            routesLeftBackStack(previous = listOf(HOME, SWAP), current = listOf(HOME, QUOTE), watched = watched)
        )
    }

    @Test
    fun unwatchedRoutesAreNeverReported() {
        assertEquals(
            emptySet(),
            routesLeftBackStack(previous = listOf(HOME, QUOTE), current = listOf(HOME), watched = watched)
        )
    }

    @Test
    fun theFirstBackStackReportsNothing() {
        assertEquals(
            emptySet(),
            routesLeftBackStack(previous = emptyList(), current = listOf(HOME, SWAP), watched = watched)
        )
    }

    private companion object {
        const val HOME = "home"
        const val SWAP = "swap"
        const val PAY = "pay"
        const val QUOTE = "quote"
    }
}
