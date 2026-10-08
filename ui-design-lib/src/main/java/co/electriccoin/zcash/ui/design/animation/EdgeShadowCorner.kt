package co.electriccoin.zcash.ui.design.animation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The shadow around one leading corner of the sliding screen: a radial gradient centred on the corner arc's centre
 * that is transparent inside the arc, [color] on it and transparent again [shadowWidth] further out, drawn over the
 * quadrant left of (right of, in RTL) and above (below, for the bottom corner) that centre. Its falloff matches the
 * straight strip where the two meet, so the shadow runs on around the corner without a seam and also fills the gap
 * between the arc and the screen bounds.
 */
internal class EdgeShadowCorner(
    size: Size,
    radius: Float,
    shadowWidth: Float,
    isLtr: Boolean,
    isTop: Boolean,
    color: Color
) {
    val bounds =
        navigationEdgeCornerBounds(
            size = size,
            radius = radius,
            shadowWidth = shadowWidth,
            isLtr = isLtr,
            isTop = isTop
        )

    val brush: Brush =
        run {
            val arcRadius = navigationEdgeCornerArcRadius(size = size, radius = radius)
            val stop = navigationEdgeCornerStop(radius = arcRadius, shadowWidth = shadowWidth)
            Brush.radialGradient(
                stop to Color.Transparent,
                stop to color,
                1f to Color.Transparent,
                center = navigationEdgeCornerCenter(size = size, radius = radius, isLtr = isLtr, isTop = isTop),
                radius = arcRadius + shadowWidth
            )
        }

    /** Draws this corner's shadow at [alpha]. */
    fun DrawScope.draw(alpha: Float) {
        drawRect(brush = brush, topLeft = bounds.topLeft, size = bounds.size, alpha = alpha)
    }
}

/**
 * The corner radius as the clip outline actually draws it: [radius], capped at half the shorter side of [size] as a
 * rounded rectangle caps it.
 */
internal fun navigationEdgeCornerArcRadius(size: Size, radius: Float): Float = min(radius, size.minDimension / 2)

/**
 * Where along the corner gradient's radius the shadow starts: the corner arc, at [radius] out of [radius] plus
 * [shadowWidth]. Inside it the gradient is transparent, so the screen's own content is never darkened.
 */
internal fun navigationEdgeCornerStop(radius: Float, shadowWidth: Float): Float = radius / (radius + shadowWidth)

/**
 * Distance from the top and from the bottom of a screen of [height] at which the straight strip hands over to the
 * corner gradients: the corner [radius] snapped to a whole pixel, so the adjoining rectangles share a pixel boundary
 * and leave no anti-aliased seam, and at most half the height.
 */
internal fun navigationEdgeShadowInset(radius: Float, height: Float): Float =
    min(radius.roundToInt().toFloat(), floor(height / 2))

/** The straight part of the shadow: [shadowWidth] wide just outside the leading edge, between the corners. */
internal fun navigationEdgeStripBounds(size: Size, radius: Float, shadowWidth: Float, isLtr: Boolean): Rect {
    val inset = navigationEdgeShadowInset(radius = radius, height = size.height)
    return if (isLtr) {
        Rect(left = -shadowWidth, top = inset, right = 0f, bottom = size.height - inset)
    } else {
        Rect(left = size.width, top = inset, right = size.width + shadowWidth, bottom = size.height - inset)
    }
}

/** Centre of the leading top or bottom corner arc of a screen of [size] rounded to [radius]. */
internal fun navigationEdgeCornerCenter(size: Size, radius: Float, isLtr: Boolean, isTop: Boolean): Offset {
    val arcRadius = navigationEdgeCornerArcRadius(size = size, radius = radius)
    return Offset(
        x = if (isLtr) arcRadius else size.width - arcRadius,
        y = if (isTop) arcRadius else size.height - arcRadius
    )
}

/**
 * The quadrant the corner gradient is drawn over: from the arc centre out to [shadowWidth] beyond the leading edge
 * and beyond the top or bottom, ending where the straight strip begins.
 */
internal fun navigationEdgeCornerBounds(
    size: Size,
    radius: Float,
    shadowWidth: Float,
    isLtr: Boolean,
    isTop: Boolean
): Rect {
    val arcRadius = navigationEdgeCornerArcRadius(size = size, radius = radius)
    val inset = navigationEdgeShadowInset(radius = radius, height = size.height)
    val left = if (isLtr) -shadowWidth else size.width - arcRadius
    val right = if (isLtr) arcRadius else size.width + shadowWidth
    return if (isTop) {
        Rect(left = left, top = -shadowWidth, right = right, bottom = inset)
    } else {
        Rect(left = left, top = size.height - inset, right = right, bottom = size.height + shadowWidth)
    }
}
