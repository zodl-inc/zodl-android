package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.EnterExitState
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_ALPHA
import org.junit.Test
import kotlin.test.assertEquals

class NavigationSlidingEdgeTest {
    @Test
    fun pushShadowsTheNewScreenUntilItLands() {
        assertEquals(1f, navigationSlidingEdgeTravel(state = EnterExitState.PreEnter, isPop = false))
        assertEquals(0f, navigationSlidingEdgeTravel(state = EnterExitState.Visible, isPop = false))
    }

    @Test
    fun pushLeavesTheCoveredScreenWithoutShadow() {
        assertEquals(0f, navigationSlidingEdgeTravel(state = EnterExitState.PostExit, isPop = false))
    }

    @Test
    fun popShadowsTheLeavingScreenAsItSlidesAway() {
        assertEquals(0f, navigationSlidingEdgeTravel(state = EnterExitState.Visible, isPop = true))
        assertEquals(1f, navigationSlidingEdgeTravel(state = EnterExitState.PostExit, isPop = true))
    }

    @Test
    fun popLeavesTheRevealedScreenWithoutShadow() {
        assertEquals(0f, navigationSlidingEdgeTravel(state = EnterExitState.PreEnter, isPop = true))
    }

    @Test
    fun shadowIsGoneAtRestAndFullAwayFromIt() {
        assertEquals(0f, navigationEdgeShadowAlpha(travel = 0f))
        assertEquals(NAV_EDGE_SHADOW_ALPHA, navigationEdgeShadowAlpha(travel = 0.5f))
        assertEquals(NAV_EDGE_SHADOW_ALPHA, navigationEdgeShadowAlpha(travel = 1f))
    }

    @Test
    fun shadowFadesNearRest() {
        assertEquals(NAV_EDGE_SHADOW_ALPHA / 2, navigationEdgeShadowAlpha(travel = 0.125f), absoluteTolerance = 1e-6f)
    }

    @Test
    fun cornersAreSquareAtRest() {
        assertEquals(0f, navigationCornerRadius(travel = 0f, displayRadius = DISPLAY_RADIUS))
    }

    @Test
    fun cornersAreFullyRoundFromTheEndOfTheRamp() {
        assertEquals(DISPLAY_RADIUS, navigationCornerRadius(travel = 0.25f, displayRadius = DISPLAY_RADIUS))
        assertEquals(DISPLAY_RADIUS, navigationCornerRadius(travel = 0.5f, displayRadius = DISPLAY_RADIUS))
        assertEquals(DISPLAY_RADIUS, navigationCornerRadius(travel = 1f, displayRadius = DISPLAY_RADIUS))
    }

    @Test
    fun cornersRoundGraduallyNearRest() {
        assertEquals(
            DISPLAY_RADIUS / 4,
            navigationCornerRadius(travel = 0.0625f, displayRadius = DISPLAY_RADIUS),
            absoluteTolerance = 1e-4f
        )
        assertEquals(
            DISPLAY_RADIUS / 2,
            navigationCornerRadius(travel = 0.125f, displayRadius = DISPLAY_RADIUS),
            absoluteTolerance = 1e-4f
        )
    }

    @Test
    fun coveredScreenKeepsSquareCorners() {
        val pushCovered = navigationSlidingEdgeTravel(state = EnterExitState.PostExit, isPop = false)
        val popRevealed = navigationSlidingEdgeTravel(state = EnterExitState.PreEnter, isPop = true)
        assertEquals(0f, navigationCornerRadius(travel = pushCovered, displayRadius = DISPLAY_RADIUS))
        assertEquals(0f, navigationCornerRadius(travel = popRevealed, displayRadius = DISPLAY_RADIUS))
    }

    private companion object {
        const val DISPLAY_RADIUS = 120f
    }
}
