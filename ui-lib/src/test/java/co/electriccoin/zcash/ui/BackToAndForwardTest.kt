package co.electriccoin.zcash.ui

import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [NavigationRouter.backToAndForward] keeps the route to go back to when it is on the back stack, and otherwise only
 * removes the current screen, so the added screens never stack on the screen that navigated.
 */
class BackToAndForwardTest {
    private val command = NavigationCommand.BackToAndForward(SwapArgs::class, listOf(PayArgs))

    @Test
    fun routeOnTheBackStackIsKept() {
        assertEquals(
            NavigationCommand.ReplaceFrom(SwapArgs::class, listOf(PayArgs), inclusive = false),
            command.toReplacement(isRouteOnBackStack = true)
        )
    }

    @Test
    fun routeMissingFromTheBackStackReplacesTheCurrentScreen() {
        assertEquals(NavigationCommand.Replace(listOf(PayArgs)), command.toReplacement(isRouteOnBackStack = false))
    }
}
