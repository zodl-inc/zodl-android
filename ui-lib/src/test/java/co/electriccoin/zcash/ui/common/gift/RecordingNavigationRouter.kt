package co.electriccoin.zcash.ui.common.gift

import androidx.navigation.NavBackStackEntry
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.entryOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.reflect.KClass

/**
 * Records the forward, replace and back commands it is given, also those of custom commands, which run while
 * [routeOnTop] is the screen on top.
 */
internal class RecordingNavigationRouter : NavigationRouter {
    var backCount = 0
        private set
    var routeOnTop: KClass<*>? = null
    val routesLeft = MutableSharedFlow<Set<String>>(extraBufferCapacity = 1)
    val forwardedRoutes = mutableListOf<Any>()
    val replacedRoutes = mutableListOf<Any>()

    override fun forward(vararg routes: Any) {
        forwardedRoutes.addAll(routes)
    }

    override fun replace(vararg routes: Any) {
        replacedRoutes.addAll(routes)
    }

    override fun replaceAll(vararg routes: Any) = Unit

    override fun replaceFrom(route: KClass<*>, vararg routes: Any) = Unit

    override fun back() {
        backCount++
    }

    override fun backTo(route: KClass<*>) = Unit

    override fun backToAndForward(route: KClass<*>, vararg routes: Any) = Unit

    override fun custom(block: (NavBackStackEntry?) -> NavigationCommand?) {
        when (val command = block(routeOnTop?.let { entryOf(it) })) {
            NavigationCommand.Back -> back()
            is NavigationCommand.Replace -> replacedRoutes.addAll(command.routes)
            is NavigationCommand.Forward -> forwardedRoutes.addAll(command.routes)
            else -> Unit
        }
    }

    override fun backToRoot() = Unit

    override fun observePipeline(): Flow<BaseNavigationCommand> = emptyFlow()

    override fun onBackStackChanged(routes: List<String?>) = Unit

    override fun observeRoutesLeftBackStack(): Flow<Set<String>> = routesLeft
}
