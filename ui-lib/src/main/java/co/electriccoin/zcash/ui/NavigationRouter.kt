package co.electriccoin.zcash.ui

import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

interface NavigationRouter {
    /**
     * Add [routes] to backstack.
     */
    fun forward(vararg routes: Any)

    /**
     * Replace current screen by the first route and add the rest of [routes] to backstack.
     */
    fun replace(vararg routes: Any)

    /**
     * Pop all screens except for the root and add [routes] to backstack.
     */
    fun replaceAll(vararg routes: Any)

    /**
     * Pop every screen back to and including the first [route] found on the backstack, then add [routes] to
     * backstack - the first of them takes the popped screen's place.
     */
    fun replaceFrom(route: KClass<*>, vararg routes: Any)

    /**
     * Pop last screen from backstack.
     */
    fun back()

    fun backTo(route: KClass<*>)

    fun custom(block: (NavBackStackEntry?) -> NavigationCommand?)

    /**
     * Pop all screens from backstack except for the root.
     */
    fun backToRoot()

    fun observePipeline(): Flow<BaseNavigationCommand>
}

class NavigationRouterImpl : NavigationRouter {
    private var job: Job? = null

    private var lastNavCommand: BaseNavigationCommand? = null

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private val channel = Channel<BaseNavigationCommand>()

    override fun forward(vararg routes: Any) = navigateWithBackoff(NavigationCommand.Forward(routes.toList()))

    override fun replace(vararg routes: Any) = navigateWithBackoff(NavigationCommand.Replace(routes.toList()))

    override fun replaceAll(vararg routes: Any) = navigateWithBackoff(NavigationCommand.ReplaceAll(routes.toList()))

    override fun replaceFrom(route: KClass<*>, vararg routes: Any) =
        navigateWithBackoff(NavigationCommand.ReplaceFrom(route, routes.toList()))

    override fun back() = navigateWithBackoff(NavigationCommand.Back)

    override fun backTo(route: KClass<*>) = navigateWithBackoff(NavigationCommand.BackTo(route))

    override fun custom(block: (NavBackStackEntry?) -> NavigationCommand?) =
        navigateWithBackoff(CustomNavigationCommand(block))

    override fun backToRoot() = navigateWithBackoff(NavigationCommand.BackToRoot)

    override fun observePipeline() = channel.receiveAsFlow()

    private fun navigateWithBackoff(command: BaseNavigationCommand) {
        if (job?.isActive == true && command == lastNavCommand) {
            return // skip if already running
        }
        lastNavCommand = command
        job =
            scope.launch {
                channel.trySend(command)
                delay(.5.seconds) // backoff
            }
    }
}

sealed interface BaseNavigationCommand

data class CustomNavigationCommand(
    val block: (current: NavBackStackEntry?) -> NavigationCommand?
) : BaseNavigationCommand

sealed interface NavigationCommand : BaseNavigationCommand {
    data class Forward(
        val routes: List<Any>
    ) : NavigationCommand

    data class Replace(
        val routes: List<Any>
    ) : NavigationCommand

    data class ReplaceAll(
        val routes: List<Any>
    ) : NavigationCommand

    /**
     * Pops every screen above the first [route] found on the backstack, and that screen too when [inclusive], then
     * adds [routes] to backstack. Not [inclusive], the routes open on top of [route], which is kept.
     */
    data class ReplaceFrom(
        val route: KClass<*>,
        val routes: List<Any>,
        val inclusive: Boolean = true
    ) : NavigationCommand

    data object Back : NavigationCommand

    /**
     * Pops back to the first [route] found on the backstack, keeping it, or removing it too when [inclusive].
     */
    data class BackTo(
        val route: KClass<*>,
        val inclusive: Boolean = false
    ) : NavigationCommand

    data object BackToRoot : NavigationCommand
}
