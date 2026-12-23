package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.graphics.Color
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.component.SCRIM_DARK_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.component.SCRIM_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.component.SCRIM_PURE_BLACK_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.component.sheetScrimMaxAmount
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NavigationDimTest {
    @Test
    fun pushDimsTheOldScreenAsItLeaves() {
        assertEquals(0f, dimAmount(state = EnterExitState.Visible, isPop = false))
        assertEquals(NAV_DIM_AMOUNT, dimAmount(state = EnterExitState.PostExit, isPop = false))
    }

    @Test
    fun pushKeepsTheNewScreenUndimmed() {
        assertEquals(0f, dimAmount(state = EnterExitState.PreEnter, isPop = false))
        assertEquals(0f, dimAmount(state = EnterExitState.Visible, isPop = false))
    }

    @Test
    fun popUndimsTheRevealedScreen() {
        assertEquals(NAV_DIM_AMOUNT, dimAmount(state = EnterExitState.PreEnter, isPop = true))
        assertEquals(0f, dimAmount(state = EnterExitState.Visible, isPop = true))
    }

    @Test
    fun popKeepsTheLeavingScreenUndimmed() {
        assertEquals(0f, dimAmount(state = EnterExitState.Visible, isPop = true))
        assertEquals(0f, dimAmount(state = EnterExitState.PostExit, isPop = true))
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
    fun pureBlackThemeDimsWithStrongerBlack() {
        assertEquals(Color.Black, navigationDimColor(NavigationTheme.PURE_BLACK))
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
    fun pureBlackThemeShadowsStronger() {
        assertEquals(ScreenAnimation.NAV_EDGE_SHADOW_ALPHA, navigationEdgeShadowMaxAlpha(NavigationTheme.LIGHT))
        assertEquals(ScreenAnimation.NAV_EDGE_SHADOW_ALPHA, navigationEdgeShadowMaxAlpha(NavigationTheme.DARK))
        assertEquals(
            ScreenAnimation.NAV_EDGE_SHADOW_PURE_BLACK_ALPHA,
            navigationEdgeShadowMaxAlpha(NavigationTheme.PURE_BLACK)
        )
    }

    @Test
    fun pureBlackSheetDimIsDarkerThanNavigationDim() {
        assertEquals(SCRIM_DIM_AMOUNT, sheetScrimMaxAmount(NavigationTheme.LIGHT))
        assertEquals(SCRIM_DARK_DIM_AMOUNT, sheetScrimMaxAmount(NavigationTheme.DARK))
        assertEquals(SCRIM_PURE_BLACK_DIM_AMOUNT, sheetScrimMaxAmount(NavigationTheme.PURE_BLACK))
        assertTrue(sheetScrimMaxAmount(NavigationTheme.PURE_BLACK) > ScreenAnimation.NAV_DIM_PURE_BLACK_AMOUNT)
    }

    private fun dimAmount(state: EnterExitState, isPop: Boolean) =
        navigationDimAmount(state = state, isPop = isPop, maxAmount = NAV_DIM_AMOUNT)
}
