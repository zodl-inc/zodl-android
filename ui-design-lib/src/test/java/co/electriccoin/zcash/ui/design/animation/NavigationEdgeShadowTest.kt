package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.EnterExitState
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_ALPHA
import org.junit.Test
import kotlin.test.assertEquals

class NavigationEdgeShadowTest {
    @Test
    fun pushShadowsTheNewScreenUntilItLands() {
        assertEquals(1f, navigationEdgeShadowTravel(state = EnterExitState.PreEnter, isPop = false))
        assertEquals(0f, navigationEdgeShadowTravel(state = EnterExitState.Visible, isPop = false))
    }

    @Test
    fun pushLeavesTheCoveredScreenWithoutShadow() {
        assertEquals(0f, navigationEdgeShadowTravel(state = EnterExitState.PostExit, isPop = false))
    }

    @Test
    fun popShadowsTheLeavingScreenAsItSlidesAway() {
        assertEquals(0f, navigationEdgeShadowTravel(state = EnterExitState.Visible, isPop = true))
        assertEquals(1f, navigationEdgeShadowTravel(state = EnterExitState.PostExit, isPop = true))
    }

    @Test
    fun popLeavesTheRevealedScreenWithoutShadow() {
        assertEquals(0f, navigationEdgeShadowTravel(state = EnterExitState.PreEnter, isPop = true))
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
}
