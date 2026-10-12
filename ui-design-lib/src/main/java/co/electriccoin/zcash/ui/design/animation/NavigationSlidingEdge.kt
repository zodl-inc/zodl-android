package co.electriccoin.zcash.ui.design.animation

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_CORNER_FALLBACK_RADIUS
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_ALPHA
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_WIDTH

/**
 * Share of the slide distance, measured from the resting position, over which the edge shadow fades in or out and
 * the corners round in or out. Beyond it the shadow stays at [NAV_EDGE_SHADOW_ALPHA] and the corners at the full
 * radius.
 */
private const val SLIDE_EDGE_RAMP_TRAVEL = 0.25f

/**
 * Draws a soft shadow just outside the leading edge of this screen while it slides over the other one, and rounds
 * its corners to the display's corner radius: the new screen on push and the leaving screen on pop. The covered
 * screen gets neither, and a screen at rest is neither shadowed nor clipped.
 *
 * The shadow falls off with the distance from the rounded outline: a straight strip along the leading edge between
 * the corners, continued around both leading corners by radial gradients that start exactly on the corner arc, so
 * it wraps the corners and fills the gap between each arc and the screen bounds without darkening the content.
 *
 * The travel is animated on [scope]'s own transition with the slide's spec, so it tracks the slide offset frame by
 * frame, including a seeked predictive back gesture. It is read in the draw phase only. The gradients, the shadow
 * bounds and the clip path are cached across frames and rebuilt only when the corner radius changes.
 */
@Composable
fun Modifier.navigationSlidingEdge(scope: AnimatedVisibilityScope): Modifier {
    val isPop = rememberSegmentIsPop(scope)
    val view = LocalView.current
    val density = LocalDensity.current
    val displayCornerRadius = remember(view, density) { DisplayCornerRadius(view) }
    val shadowMaxAlpha = navigationEdgeShadowMaxAlpha(currentNavigationTheme())
    val travel by scope.transition.animateFloat(
        transitionSpec = { ScreenAnimation.screenSpring() },
        label = "navigationSlidingEdge"
    ) { state -> navigationSlidingEdgeTravel(state = state, isPop = isPop) }
    return drawWithCache {
        val fallbackRadius = NAV_CORNER_FALLBACK_RADIUS.toPx()
        val width = NAV_EDGE_SHADOW_WIDTH.toPx()
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val edge = if (isLtr) 0f else size.width
        val outer = if (isLtr) -width else size.width + width
        val stripBrush =
            Brush.horizontalGradient(
                colors = listOf(Color.Black, Color.Transparent),
                startX = edge,
                endX = outer
            )
        val outline = Path()
        var geometryRadius = -1f
        var strip = Rect.Zero
        var topCorner: EdgeShadowCorner? = null
        var bottomCorner: EdgeShadowCorner? = null

        fun edgeShadowCorner(radius: Float, isTop: Boolean) =
            EdgeShadowCorner(
                size = size,
                radius = radius,
                shadowWidth = width,
                isLtr = isLtr,
                isTop = isTop,
                color = Color.Black
            )

        onDrawWithContent {
            val currentTravel = travel
            val radius =
                if (currentTravel > 0f) {
                    navigationCornerRadius(
                        travel = currentTravel,
                        displayRadius = displayCornerRadius.resolve() ?: fallbackRadius
                    )
                } else {
                    0f
                }
            if (radius != geometryRadius) {
                strip = navigationEdgeStripBounds(size = size, radius = radius, shadowWidth = width, isLtr = isLtr)
                if (radius > 0f) {
                    outline.rewind()
                    outline.addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            cornerRadius = CornerRadius(radius)
                        )
                    )
                    topCorner = edgeShadowCorner(radius = radius, isTop = true)
                    bottomCorner = edgeShadowCorner(radius = radius, isTop = false)
                } else {
                    topCorner = null
                    bottomCorner = null
                }
                geometryRadius = radius
            }
            if (radius > 0f) {
                clipPath(outline) { this@onDrawWithContent.drawContent() }
            } else {
                drawContent()
            }
            val alpha = navigationEdgeShadowAlpha(travel = currentTravel, maxAlpha = shadowMaxAlpha)
            if (alpha > 0f) {
                drawRect(brush = stripBrush, topLeft = strip.topLeft, size = strip.size, alpha = alpha)
                topCorner?.run { draw(alpha) }
                bottomCorner?.run { draw(alpha) }
            }
        }
    }
}

/**
 * Looks up the display's physical corner radius in pixels on first use and keeps it. Until the root window insets
 * are available the lookup is retried on the next call instead of being cached.
 */
private class DisplayCornerRadius(
    private val view: View
) {
    private var resolved = false
    private var radiusPx: Float? = null

    /** The radius in pixels, or null when the platform does not report one; see [displayCornerRadiusPx]. */
    fun resolve(): Float? {
        if (!resolved) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                resolved = true
            } else {
                val insets = view.rootWindowInsets
                if (insets != null) {
                    radiusPx = insets.displayCornerRadiusPx()
                    resolved = true
                }
            }
        }
        return radiusPx
    }
}

/**
 * The display's physical corner radius in pixels, the largest of the four reported corners. Null when the platform
 * reports none or 0, as emulators do, and also when the window does not touch the display's corners, as in
 * split-screen or freeform mode, where the corners are not reported.
 */
@RequiresApi(Build.VERSION_CODES.S)
private fun WindowInsets.displayCornerRadiusPx(): Float? =
    listOf(
        RoundedCorner.POSITION_TOP_LEFT,
        RoundedCorner.POSITION_TOP_RIGHT,
        RoundedCorner.POSITION_BOTTOM_LEFT,
        RoundedCorner.POSITION_BOTTOM_RIGHT
    ).maxOf { position -> getRoundedCorner(position)?.radius ?: 0 }
        .takeIf { it > 0 }
        ?.toFloat()

/**
 * How far the screen in [state] sits from its resting position, as a share of the slide: 1 where the screen on top
 * starts a push ([EnterExitState.PreEnter]) or ends a pop ([EnterExitState.PostExit]), 0 at rest and 0 throughout
 * for the covered screen.
 */
internal fun navigationSlidingEdgeTravel(state: EnterExitState, isPop: Boolean): Float =
    when (state) {
        EnterExitState.PreEnter -> if (isPop) 0f else 1f
        EnterExitState.Visible -> 0f
        EnterExitState.PostExit -> if (isPop) 1f else 0f
    }

/** Shadow alpha at [travel]: 0 at rest, rising to [maxAlpha] over [SLIDE_EDGE_RAMP_TRAVEL]. */
internal fun navigationEdgeShadowAlpha(travel: Float, maxAlpha: Float = NAV_EDGE_SHADOW_ALPHA): Float =
    maxAlpha * slideEdgeRamp(travel)

/** Corner radius at [travel]: 0 at rest, so a resting screen is never clipped, rising to [displayRadius]. */
internal fun navigationCornerRadius(travel: Float, displayRadius: Float): Float = displayRadius * slideEdgeRamp(travel)

private fun slideEdgeRamp(travel: Float): Float = (travel / SLIDE_EDGE_RAMP_TRAVEL).coerceIn(0f, 1f)
