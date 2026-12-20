package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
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
        assertEquals(0f, navigationEdgeShadowAlpha(travel = 0f, maxAlpha = NAV_EDGE_SHADOW_ALPHA))
        assertEquals(NAV_EDGE_SHADOW_ALPHA, navigationEdgeShadowAlpha(travel = 0.5f, maxAlpha = NAV_EDGE_SHADOW_ALPHA))
        assertEquals(NAV_EDGE_SHADOW_ALPHA, navigationEdgeShadowAlpha(travel = 1f, maxAlpha = NAV_EDGE_SHADOW_ALPHA))
    }

    @Test
    fun shadowFadesNearRest() {
        assertEquals(
            NAV_EDGE_SHADOW_ALPHA / 2,
            navigationEdgeShadowAlpha(travel = 0.125f, maxAlpha = NAV_EDGE_SHADOW_ALPHA),
            absoluteTolerance = 1e-6f
        )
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

    @Test
    fun cornerShadowStartsOnTheArc() {
        assertEquals(0.8f, navigationEdgeCornerStop(radius = 56f, shadowWidth = 14f), absoluteTolerance = 1e-6f)
        assertEquals(0f, navigationEdgeCornerStop(radius = 0f, shadowWidth = 14f))
    }

    @Test
    fun cornerShadowFalloffMatchesTheStripWhereTheyMeet() {
        val radius = 56f
        val shadowWidth = 14f
        val stop = navigationEdgeCornerStop(radius = radius, shadowWidth = shadowWidth)
        listOf(0f, -3.5f, -7f, -14f).forEach { x ->
            val distanceFraction = (radius - x) / (radius + shadowWidth)
            val cornerFade = (distanceFraction - stop) / (1f - stop)
            assertEquals(-x / shadowWidth, cornerFade, absoluteTolerance = 1e-5f)
        }
    }

    @Test
    fun stripSpansTheFullHeightWithSquareCorners() {
        assertEquals(
            Rect(left = -SHADOW_WIDTH, top = 0f, right = 0f, bottom = SCREEN.height),
            navigationEdgeStripBounds(size = SCREEN, radius = 0f, shadowWidth = SHADOW_WIDTH, isLtr = true)
        )
    }

    @Test
    fun stripStopsWhereTheCornersBeginOnTheLeadingSide() {
        assertEquals(
            Rect(left = -SHADOW_WIDTH, top = DISPLAY_RADIUS, right = 0f, bottom = SCREEN.height - DISPLAY_RADIUS),
            navigationEdgeStripBounds(size = SCREEN, radius = DISPLAY_RADIUS, shadowWidth = SHADOW_WIDTH, isLtr = true)
        )
        assertEquals(
            Rect(
                left = SCREEN.width,
                top = DISPLAY_RADIUS,
                right = SCREEN.width + SHADOW_WIDTH,
                bottom = SCREEN.height - DISPLAY_RADIUS
            ),
            navigationEdgeStripBounds(size = SCREEN, radius = DISPLAY_RADIUS, shadowWidth = SHADOW_WIDTH, isLtr = false)
        )
    }

    @Test
    fun shadowInsetSnapsToWholePixelsAndFitsTheHeight() {
        assertEquals(30f, navigationEdgeShadowInset(radius = 30.4f, height = 2000f))
        assertEquals(31f, navigationEdgeShadowInset(radius = 30.6f, height = 2000f))
        assertEquals(50f, navigationEdgeShadowInset(radius = 80f, height = 101f))
    }

    @Test
    fun cornerQuadrantsSitOnTheLeadingSideInLtr() {
        assertEquals(
            Rect(left = -SHADOW_WIDTH, top = -SHADOW_WIDTH, right = DISPLAY_RADIUS, bottom = DISPLAY_RADIUS),
            navigationEdgeCornerBounds(
                size = SCREEN,
                radius = DISPLAY_RADIUS,
                shadowWidth = SHADOW_WIDTH,
                isLtr = true,
                isTop = true
            )
        )
        assertEquals(
            Rect(
                left = -SHADOW_WIDTH,
                top = SCREEN.height - DISPLAY_RADIUS,
                right = DISPLAY_RADIUS,
                bottom = SCREEN.height + SHADOW_WIDTH
            ),
            navigationEdgeCornerBounds(
                size = SCREEN,
                radius = DISPLAY_RADIUS,
                shadowWidth = SHADOW_WIDTH,
                isLtr = true,
                isTop = false
            )
        )
        assertEquals(
            Offset(x = DISPLAY_RADIUS, y = DISPLAY_RADIUS),
            navigationEdgeCornerCenter(size = SCREEN, radius = DISPLAY_RADIUS, isLtr = true, isTop = true)
        )
        assertEquals(
            Offset(x = DISPLAY_RADIUS, y = SCREEN.height - DISPLAY_RADIUS),
            navigationEdgeCornerCenter(size = SCREEN, radius = DISPLAY_RADIUS, isLtr = true, isTop = false)
        )
    }

    @Test
    fun cornerQuadrantsSitOnTheLeadingSideInRtl() {
        assertEquals(
            Rect(
                left = SCREEN.width - DISPLAY_RADIUS,
                top = -SHADOW_WIDTH,
                right = SCREEN.width + SHADOW_WIDTH,
                bottom = DISPLAY_RADIUS
            ),
            navigationEdgeCornerBounds(
                size = SCREEN,
                radius = DISPLAY_RADIUS,
                shadowWidth = SHADOW_WIDTH,
                isLtr = false,
                isTop = true
            )
        )
        assertEquals(
            Rect(
                left = SCREEN.width - DISPLAY_RADIUS,
                top = SCREEN.height - DISPLAY_RADIUS,
                right = SCREEN.width + SHADOW_WIDTH,
                bottom = SCREEN.height + SHADOW_WIDTH
            ),
            navigationEdgeCornerBounds(
                size = SCREEN,
                radius = DISPLAY_RADIUS,
                shadowWidth = SHADOW_WIDTH,
                isLtr = false,
                isTop = false
            )
        )
        assertEquals(
            Offset(x = SCREEN.width - DISPLAY_RADIUS, y = DISPLAY_RADIUS),
            navigationEdgeCornerCenter(size = SCREEN, radius = DISPLAY_RADIUS, isLtr = false, isTop = true)
        )
    }

    @Test
    fun cornerArcIsCappedAtHalfTheShorterSide() {
        assertEquals(50f, navigationEdgeCornerArcRadius(size = Size(width = 100f, height = 400f), radius = 80f))
        assertEquals(DISPLAY_RADIUS, navigationEdgeCornerArcRadius(size = SCREEN, radius = DISPLAY_RADIUS))
    }
}

private const val DISPLAY_RADIUS = 120f
private const val SHADOW_WIDTH = 14f
private val SCREEN = Size(width = 1080f, height = 2400f)
