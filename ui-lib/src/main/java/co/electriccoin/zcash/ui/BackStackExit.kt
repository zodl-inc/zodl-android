package co.electriccoin.zcash.ui

import android.annotation.SuppressLint
import androidx.navigation.NavController

/**
 * The routes of [watched] that were on the [previous] back stack and are no longer on the [current] one. A route
 * that is still on the back stack, such as a form under a screen opened forward from it, has not left.
 */
fun routesLeftBackStack(
    previous: List<String?>,
    current: List<String?>,
    watched: Set<String>
): Set<String> = watched.filterTo(mutableSetOf()) { it in previous && it !in current }

/**
 * Calls [onLeft] with the routes of [watched] that left the back stack, every time one does, whichever pop
 * removed it: system back, the predictive back gesture, a back command or a replace. It reads the controller's
 * back stack, which changes at the pop itself, so [onLeft] runs before the popped screen's exit transition ends.
 * It suspends until cancelled and calls [onLeft] on the collecting coroutine's thread.
 */
@SuppressLint("RestrictedApi")
suspend fun NavController.collectRoutesLeavingBackStack(
    watched: Set<String>,
    onLeft: (Set<String>) -> Unit
) {
    var previous = emptyList<String?>()
    currentBackStack.collect { entries ->
        val current = entries.map { it.destination.route }
        val left = routesLeftBackStack(previous = previous, current = current, watched = watched)
        previous = current
        if (left.isNotEmpty()) {
            onLeft(left)
        }
    }
}
