package co.electriccoin.zcash.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [backToAndForwardPopUpTarget] keeps the route to go back to when it is on the back stack, and otherwise only
 * removes the current screen, so the added screens never stack on the screen that navigated.
 */
class BackToAndForwardPopUpTargetTest {
    @Test
    fun routeOnTheBackStackIsKept() {
        assertEquals(
            PopUpTarget(destinationId = POLLING, inclusive = false),
            backToAndForwardPopUpTarget(
                backStackDestinationIds = listOf(HOME, POLLING, DETAIL),
                routeDestinationId = POLLING
            )
        )
    }

    @Test
    fun routeMissingFromTheBackStackReplacesTheCurrentScreen() {
        assertEquals(
            PopUpTarget(destinationId = DETAIL, inclusive = true),
            backToAndForwardPopUpTarget(
                backStackDestinationIds = listOf(HOME, DETAIL),
                routeDestinationId = POLLING
            )
        )
    }

    @Test
    fun emptyBackStackPopsNothing() {
        assertNull(backToAndForwardPopUpTarget(backStackDestinationIds = emptyList(), routeDestinationId = POLLING))
    }

    private companion object {
        const val HOME = 1
        const val POLLING = 2
        const val DETAIL = 3
    }
}
