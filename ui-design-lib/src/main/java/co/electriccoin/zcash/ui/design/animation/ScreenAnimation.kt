package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry

object ScreenAnimation {
    /**
     * Stiffness of the critically damped screen spring. It gives an angular frequency of 20 rad/s, so the remaining
     * travel falls under 1 % after about 0.33 s, close to the 0.35 s of an iOS navigation push.
     */
    private const val SPRING_STIFFNESS = Spring.StiffnessMediumLow

    /** Share of the screen width the covered screen moves while the other one slides over it, as on iOS. */
    private const val COVERED_SCREEN_TRAVEL = 0.3f

    /**
     * Alpha of the black overlay on the screen that a navigation transition covers: the old screen on push and the
     * revealed screen on pop. The same value applies in dark mode, where the overlay is [NAV_DIM_DARK_COLOR].
     */
    const val NAV_DIM_AMOUNT = 0.1f

    /**
     * Colour of that overlay on the dark theme: a mid gray that washes the covered screen out instead of darkening it.
     * The pure black theme keeps the black overlay.
     */
    val NAV_DIM_DARK_COLOR = Color.Gray

    /**
     * Alpha of the black overlay on the pure black theme, well above [NAV_DIM_AMOUNT] so the covered screen's content
     * visibly darkens against the black background.
     */
    const val NAV_DIM_PURE_BLACK_AMOUNT = 0.4f

    /** Width of the soft shadow drawn just outside the leading edge of the screen that slides over the other one. */
    val NAV_EDGE_SHADOW_WIDTH = 14.dp

    /** Alpha of that shadow's black at the screen edge; it fades to transparent across [NAV_EDGE_SHADOW_WIDTH]. */
    const val NAV_EDGE_SHADOW_ALPHA = 0.13f

    /**
     * Alpha of the edge shadow's black on the pure black theme, well above [NAV_EDGE_SHADOW_ALPHA] so the shadow
     * still reads over the darkened covered screen.
     */
    const val NAV_EDGE_SHADOW_PURE_BLACK_ALPHA = 0.4f

    /**
     * Corner radius of the sliding screen when the display does not report its own: below API 31, or 0 as on
     * emulators.
     */
    val NAV_CORNER_FALLBACK_RADIUS = 16.dp

    fun AnimatedContentTransitionScope<NavBackStackEntry>.enterTransition() =
        slideIntoContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.Start,
            initialOffset = { it },
            animationSpec = screenSpring(visibilityThreshold = IntOffset.VisibilityThreshold)
        )

    fun AnimatedContentTransitionScope<NavBackStackEntry>.exitTransition() =
        slideOutOfContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.Start,
            targetOffset = { it - (it * (1f - COVERED_SCREEN_TRAVEL)).toInt() },
            animationSpec = screenSpring(visibilityThreshold = IntOffset.VisibilityThreshold)
        )

    fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnterTransition() =
        slideIntoContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            initialOffset = { it - (it * (1f - COVERED_SCREEN_TRAVEL)).toInt() },
            animationSpec = screenSpring(visibilityThreshold = IntOffset.VisibilityThreshold)
        )

    fun AnimatedContentTransitionScope<NavBackStackEntry>.popExitTransition() =
        slideOutOfContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            targetOffset = { it },
            animationSpec = screenSpring(visibilityThreshold = IntOffset.VisibilityThreshold)
        )

    /**
     * The spec of every screen transition, shared by the slides, [navigationDim] and [navigationSlidingEdge]: an
     * iOS-like spring without bounce. Only [visibilityThreshold] differs per animated type.
     */
    internal fun <T> screenSpring(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = SPRING_STIFFNESS,
            visibilityThreshold = visibilityThreshold
        )
}
