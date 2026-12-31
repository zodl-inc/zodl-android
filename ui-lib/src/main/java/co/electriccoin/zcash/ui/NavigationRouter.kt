package co.electriccoin.zcash.ui

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.yield
import kotlin.coroutines.resume
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

@Suppress("TooManyFunctions")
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
     * first of [routes] replaces the current screen instead, as [replace] does.
     */
    fun backToAndForward(route: KClass<*>, vararg routes: Any)

    fun custom(block: (NavBackStackEntry?) -> NavigationCommand?)

    /**
     * Pop all screens from backstack except for the root.
     */
    fun backToRoot()

    fun observePipeline(): Flow<BaseNavigationCommand>

    /**
     * The navigation host reports the routes of its current back stack, bottom first, on every change.
     */
    fun onBackStackChanged(routes: List<String?>)

    /**
     * Emits the routes that were on the previously reported back stack and are gone from the new one, whichever pop
     * removed them: the predictive back gesture, system back, a back command or a replace.
     */
    fun observeRoutesLeftBackStack(): Flow<Set<String>>
}

@Suppress("TooManyFunctions")
class NavigationRouterImpl : NavigationRouter {
    private var job: Job? = null

    private var lastNavCommand: BaseNavigationCommand? = null

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private val channel = Channel<BaseNavigationCommand>()

    private var previousBackStack = emptyList<String?>()

    private val routesLeftBackStack = MutableSharedFlow<Set<String>>(extraBufferCapacity = 64)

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

    override fun onBackStackChanged(routes: List<String?>) {
        val left = routesLeftBackStack(previous = previousBackStack, current = routes)
        previousBackStack = routes
        if (left.isNotEmpty()) {
            routesLeftBackStack.tryEmit(left)
        }
    }

    override fun observeRoutesLeftBackStack(): Flow<Set<String>> = routesLeftBackStack.asSharedFlow()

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

/**
 * Runs [command] only while [route] is the screen on top, so a late result never pops another screen. Otherwise it
 * calls [onDropped], also while a dialog or sheet covers [route].
 */
fun NavigationRouter.ifOnTop(route: KClass<*>, command: NavigationCommand, onDropped: () -> Unit = {}) =
    ifOnTop(route, onDropped) { command }

/**
 * Like [ifOnTop] with a ready command, for a [command] that must prepare something first, such as storing what the
 * opened screen reads: it is built only when it also runs, so a dropped navigation leaves nothing behind.
 */
fun NavigationRouter.ifOnTop(route: KClass<*>, onDropped: () -> Unit = {}, command: () -> NavigationCommand) =
    custom { current ->
        if (current?.destination?.hasRoute(route) == true) {
            command()
        } else {
            onDropped()
            null
        }
    }

/**
 * Suspends until a screen or prompt leaves the back stack and [route] is the one on top after it. It never returns
 * once [route] itself has left.
 *
 * The yield lets the pipeline finish the command that answered; it would lose one sent while it is still busy.
 */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun NavigationRouter.awaitUncovered(route: KClass<*>) {
    observeRoutesLeftBackStack().mapLatest { isOnTop(route) }.first { it }
    yield()
}

private suspend fun NavigationRouter.isOnTop(route: KClass<*>): Boolean =
    suspendCancellableCoroutine { continuation ->
        custom { current ->
            continuation.resume(current?.destination?.hasRoute(route) == true)
            null
        }
    }

/**
 * The routes of [previous] that are no longer on [current]. A route still on the back stack, such as a form under a
 * screen opened forward from it, has not left.
 */
internal fun routesLeftBackStack(
    previous: List<String?>,
    current: List<String?>
): Set<String> = previous.filterNotNull().toSet() - current.filterNotNull().toSet()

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

    data class BackToAndForward(
        val route: KClass<*>,
        val routes: List<Any>
    ) : NavigationCommand

    data object BackToRoot : NavigationCommand
}
