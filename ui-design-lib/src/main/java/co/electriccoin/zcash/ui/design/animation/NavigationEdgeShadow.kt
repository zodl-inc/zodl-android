package co.electriccoin.zcash.ui.design.animation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_ALPHA
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_WIDTH
import kotlin.math.min

/**
 * Share of the slide distance, measured from the resting position, over which the edge shadow fades in or out.
 * Beyond it the shadow stays at [NAV_EDGE_SHADOW_ALPHA].
 */
private const val EDGE_SHADOW_FADE_TRAVEL = 0.25f

/**
 * Draws a soft shadow just outside the leading edge of this screen while it slides over the other one: the new
 * screen on push and the leaving screen on pop. The covered screen gets no shadow, and a screen at rest has none.
 *
 * The shadow's travel is animated on [scope]'s own transition with the slide's spec, so it tracks the slide offset
 * frame by frame, including a seeked predictive back gesture.
 */
@Composable
fun Modifier.navigationEdgeShadow(scope: AnimatedVisibilityScope): Modifier {
    val direction = LocalNavigationDirection.current
    val travel by scope.transition.animateFloat(
        transitionSpec = { ScreenAnimation.screenSpring() },
        label = "navigationEdgeShadow"
    ) { state -> navigationEdgeShadowTravel(state = state, isPop = direction.isPop) }
    return drawWithContent {
        drawContent()
        val alpha = navigationEdgeShadowAlpha(travel)
        if (alpha > 0f) {
            val width = NAV_EDGE_SHADOW_WIDTH.toPx()
            val edge = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
            val outer = if (layoutDirection == LayoutDirection.Ltr) -width else size.width + width
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        colors = listOf(Color.Black.copy(alpha = alpha), Color.Transparent),
                        startX = edge,
                        endX = outer
                    ),
                topLeft = Offset(x = min(edge, outer), y = 0f),
                size = Size(width = width, height = size.height)
            )
        }
    }
}

/**
 * How far the screen in [state] sits from its resting position, as a share of the slide: 1 where the screen on top
 * starts a push ([EnterExitState.PreEnter]) or ends a pop ([EnterExitState.PostExit]), 0 at rest and 0 throughout
 * for the covered screen.
 */
internal fun navigationEdgeShadowTravel(state: EnterExitState, isPop: Boolean): Float =
    when (state) {
        EnterExitState.PreEnter -> if (isPop) 0f else 1f
        EnterExitState.Visible -> 0f
        EnterExitState.PostExit -> if (isPop) 1f else 0f
    }

/** Shadow alpha at [travel]: 0 at rest, rising to [NAV_EDGE_SHADOW_ALPHA] over [EDGE_SHADOW_FADE_TRAVEL]. */
internal fun navigationEdgeShadowAlpha(travel: Float): Float =
    NAV_EDGE_SHADOW_ALPHA * (travel / EDGE_SHADOW_FADE_TRAVEL).coerceIn(0f, 1f)
