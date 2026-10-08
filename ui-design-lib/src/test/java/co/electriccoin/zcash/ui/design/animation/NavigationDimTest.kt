package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.graphics.Color
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_AMOUNT
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NavigationDimTest {
    @Test
    fun pushDimsTheOldScreenAsItLeaves() {
        assertEquals(0f, navigationDimAmount(state = EnterExitState.Visible, isPop = false))
        assertEquals(NAV_DIM_AMOUNT, navigationDimAmount(state = EnterExitState.PostExit, isPop = false))
    }

    @Test
    fun pushKeepsTheNewScreenUndimmed() {
        assertEquals(0f, navigationDimAmount(state = EnterExitState.PreEnter, isPop = false))
        assertEquals(0f, navigationDimAmount(state = EnterExitState.Visible, isPop = false))
    }

    @Test
    fun popUndimsTheRevealedScreen() {
        assertEquals(NAV_DIM_AMOUNT, navigationDimAmount(state = EnterExitState.PreEnter, isPop = true))
        assertEquals(0f, navigationDimAmount(state = EnterExitState.Visible, isPop = true))
    }

    @Test
    fun popKeepsTheLeavingScreenUndimmed() {
        assertEquals(0f, navigationDimAmount(state = EnterExitState.Visible, isPop = true))
        assertEquals(0f, navigationDimAmount(state = EnterExitState.PostExit, isPop = true))
    }

    @Test
    fun lightThemeDimsWithBlack() {
        assertEquals(Color.Black, navigationDimColor(NavigationTheme.LIGHT))
    }

    @Test
    fun darkThemeDimsWithGray() {
        assertEquals(ScreenAnimation.NAV_DIM_DARK_COLOR, navigationDimColor(NavigationTheme.DARK))
    }

    @Test
    fun pureBlackThemeDimsWithStrongerGray() {
        assertEquals(ScreenAnimation.NAV_DIM_DARK_COLOR, navigationDimColor(NavigationTheme.PURE_BLACK))
        assertTrue(navigationDimMaxAmount(NavigationTheme.PURE_BLACK) > navigationDimMaxAmount(NavigationTheme.DARK))
        assertEquals(
            ScreenAnimation.NAV_DIM_PURE_BLACK_AMOUNT,
            navigationDimAmount(
                state = EnterExitState.PostExit,
                isPop = false,
                maxAmount = ScreenAnimation.NAV_DIM_PURE_BLACK_AMOUNT
            )
        )
    }

    @Test
    fun edgeShadowIsGrayOnlyOnPureBlack() {
        assertEquals(Color.Black, navigationEdgeShadowColor(NavigationTheme.LIGHT))
        assertEquals(Color.Black, navigationEdgeShadowColor(NavigationTheme.DARK))
        assertEquals(
            ScreenAnimation.NAV_EDGE_SHADOW_PURE_BLACK_COLOR,
            navigationEdgeShadowColor(NavigationTheme.PURE_BLACK)
        )
    }
}
