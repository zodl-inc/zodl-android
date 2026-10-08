package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_DARK_COLOR

/**
 * Dims this screen while a navigation transition covers it, without changing the alpha of its content: a black
 * rect, or a gray one on a dark theme where black would barely show, drawn over the content fades
 * from 0 to [NAV_DIM_AMOUNT] on the old screen during a push, and from [NAV_DIM_AMOUNT] to 0 on the screen revealed
 * by a pop. The screen that slides on top stays undimmed.
 *
 * The amount is animated on [scope]'s own transition, so it follows the slide frame by frame, including a seeked
 * predictive back gesture.
 */
@Composable
fun Modifier.navigationDim(scope: AnimatedVisibilityScope): Modifier {
    val isPop = rememberSegmentIsPop(scope)
    val dimColor = navigationDimColor(currentNavigationTheme())
    val dim by scope.transition.animateFloat(
        transitionSpec = { ScreenAnimation.screenSpring() },
        label = "navigationDim"
    ) { state -> navigationDimAmount(state = state, isPop = isPop) }
    return drawWithContent {
        drawContent()
        if (dim > 0f) {
            drawRect(color = dimColor, alpha = dim)
        }
    }
}

/**
 * Dim of a screen in [state]. A push moves the covered screen to [EnterExitState.PostExit] and a pop brings the
 * covered screen in from [EnterExitState.PreEnter]; the screen on top gets no dim in either direction.
 */
internal fun navigationDimAmount(state: EnterExitState, isPop: Boolean): Float =
    when (state) {
        EnterExitState.PreEnter -> if (isPop) NAV_DIM_AMOUNT else 0f
        EnterExitState.Visible -> 0f
        EnterExitState.PostExit -> if (isPop) 0f else NAV_DIM_AMOUNT
    }
