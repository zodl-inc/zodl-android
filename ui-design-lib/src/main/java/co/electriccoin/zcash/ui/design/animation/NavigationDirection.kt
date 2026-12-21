package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Direction of the NavHost transition in flight. The NavHost's transition lambdas record it, because only they see
 * whether the NavHost picked the push pair (`enterTransition`/`exitTransition`) or the pop pair
 * (`popEnterTransition`/`popExitTransition`, which predictive back uses as well). AnimatedContent evaluates those
 * lambdas once per new segment, before it composes the screens of that segment, so the screens read a direction
 * that already matches the segment they animate in.
 */
@Stable
class NavigationDirection {
    var isPop: Boolean by mutableStateOf(false)
}

/** The [NavigationDirection] of the enclosing NavHost; the default one reports push. */
@Suppress("CompositionLocalAllowlist")
val LocalNavigationDirection = staticCompositionLocalOf { NavigationDirection() }

/**
 * The [NavigationDirection] of the transition segment that [scope]'s screen last started to animate in, snapshotted
 * whenever the screen's own target state changes. The shared flag flips with every new segment, so reading it live
 * would retarget a screen that is still sliding when another navigation interrupts it. The screen's target state
 * changes only after the NavHost lambdas recorded the direction of the segment that changes it.
 */
@Composable
internal fun rememberSegmentIsPop(scope: AnimatedVisibilityScope): Boolean {
    val direction = LocalNavigationDirection.current
    return remember(scope.transition.targetState) { direction.isPop }
}
