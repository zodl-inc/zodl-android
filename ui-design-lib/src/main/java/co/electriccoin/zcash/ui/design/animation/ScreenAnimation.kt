package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry

object ScreenAnimation {
    private const val DURATION = 400

    /**
     * Alpha of the black overlay on the screen that a navigation transition covers: the old screen on push and the
     * revealed screen on pop. The same value applies in dark mode.
     */
    const val NAV_DIM_AMOUNT = 0.2f

    /** Width of the soft shadow drawn just outside the leading edge of the screen that slides over the other one. */
    val NAV_EDGE_SHADOW_WIDTH = 14.dp

    /** Alpha of that shadow's black at the screen edge; it fades to transparent across [NAV_EDGE_SHADOW_WIDTH]. */
    const val NAV_EDGE_SHADOW_ALPHA = 0.13f

    fun AnimatedContentTransitionScope<NavBackStackEntry>.enterTransition() =
        slideIntoContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.Start,
            initialOffset = { it },
            animationSpec = tween()
        )

    fun AnimatedContentTransitionScope<NavBackStackEntry>.exitTransition() =
        slideOutOfContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.Start,
            targetOffset = { it - (it * .775f).toInt() },
            animationSpec = tween()
        )

    fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnterTransition() =
        slideIntoContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            initialOffset = { it - (it * .775f).toInt() },
            animationSpec = tween()
        )

    fun AnimatedContentTransitionScope<NavBackStackEntry>.popExitTransition() =
        slideOutOfContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            targetOffset = { it },
            animationSpec = tween()
        )

    /** The spec of every screen transition, shared by the slides, [navigationDim] and [navigationEdgeShadow]. */
    internal fun <T> tween(): TweenSpec<T> = tween(durationMillis = DURATION)
}
