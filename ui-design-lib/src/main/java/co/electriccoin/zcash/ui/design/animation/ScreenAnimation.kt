package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.navigation.NavBackStackEntry

object ScreenAnimation {
    private const val DURATION = 400

    /**
     * Alpha of the black overlay on the screen that a navigation transition covers: the old screen on push and the
     * revealed screen on pop. The same value applies in dark mode.
     */
    const val NAV_DIM_AMOUNT = 0.2f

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

    /** The spec every screen transition animates with, shared by the slides and [navigationDim]. */
    internal fun <T> tween(): TweenSpec<T> = tween(durationMillis = DURATION)
}
