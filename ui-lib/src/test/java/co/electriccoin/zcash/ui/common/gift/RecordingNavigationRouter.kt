package co.electriccoin.zcash.ui.common.gift

import androidx.navigation.NavBackStackEntry
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.reflect.KClass

/**
 * Records the navigation commands it is given. Twin of feature-gift's
 * `co.electriccoin.zcash.ui.screen.redeemgift.RecordingNavigationRouter` test fixture, without its gift card route
 * checks.
 */
internal class RecordingNavigationRouter : NavigationRouter {
    var backCount = 0
        private set
    var backToRootCount = 0
        private set
    val forwardedRoutes = mutableListOf<Any>()
    val replacedRoutes = mutableListOf<Any>()

    /** Every [replaceFrom] call: the route popped back to, inclusive, and the routes added in its place. */
    val replacedFrom = mutableListOf<Pair<KClass<*>, List<Any>>>()

    override fun forward(vararg routes: Any) {
        forwardedRoutes.addAll(routes)
    }

    override fun replace(vararg routes: Any) {
        replacedRoutes.addAll(routes)
    }

    override fun replaceAll(vararg routes: Any) = Unit

    override fun replaceFrom(route: KClass<*>, vararg routes: Any) {
        replacedFrom += route to routes.toList()
    }

    override fun back() {
        backCount++
    }

    override fun backTo(route: KClass<*>) = Unit

    override fun custom(block: (NavBackStackEntry?) -> NavigationCommand?) = Unit

    override fun backToRoot() {
        backToRootCount++
    }

    override fun observePipeline(): Flow<BaseNavigationCommand> = emptyFlow()
}
