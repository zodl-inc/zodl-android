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

    /**
     * Pop every screen above the first [route] found on the backstack, keeping [route] itself, then add [routes] to
     * backstack, so that a pop from the first of them lands on [route]. When [route] is not on the backstack, the
     * first of [routes] replaces the current screen instead, as [replace] does. Regular destinations only.
     */
    fun backToAndForward(route: KClass<*>, vararg routes: Any)

    fun custom(block: (NavBackStackEntry?) -> NavigationCommand?)

    /**
     * Pop all screens from backstack except for the root.
     */
    fun backToRoot()

    fun observePipeline(): Flow<BaseNavigationCommand>
}

@Suppress("TooManyFunctions")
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

    override fun backToAndForward(route: KClass<*>, vararg routes: Any) =
        navigateWithBackoff(NavigationCommand.BackToAndForward(route, routes.toList()))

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

    data class ReplaceFrom(
        val route: KClass<*>,
        val routes: List<Any>
    ) : NavigationCommand

    data object Back : NavigationCommand

    data class BackTo(
        val route: KClass<*>
    ) : NavigationCommand

    data class BackToAndForward(
        val route: KClass<*>,
        val routes: List<Any>
    ) : NavigationCommand

    data object BackToRoot : NavigationCommand
}
