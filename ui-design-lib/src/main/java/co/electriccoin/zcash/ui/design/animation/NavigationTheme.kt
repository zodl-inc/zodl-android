package co.electriccoin.zcash.ui.design.animation

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_DARK_COLOR
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_PURE_BLACK_AMOUNT
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_ALPHA
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_PURE_BLACK_ALPHA
import co.electriccoin.zcash.ui.design.theme.LocalOledEnabled
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors

/**
 * The theme a navigation transition draws its dim for: black on the light and pure black themes, a gray lift on the
 * dark one, where a light black dim barely shows.
 */
internal enum class NavigationTheme {
    LIGHT,
    DARK,
    PURE_BLACK
}

/** The [NavigationTheme] of the enclosing theme, told apart by the luminance of its primary background. */
@Composable
internal fun currentNavigationTheme(): NavigationTheme =
    when {
        ZashiColors.Surfaces.bgPrimary.luminance() >= DARK_THEME_LUMINANCE -> NavigationTheme.LIGHT
        LocalOledEnabled.current -> NavigationTheme.PURE_BLACK
        else -> NavigationTheme.DARK
    }

/** Colour of the dim over the covered screen. */
internal fun navigationDimColor(theme: NavigationTheme): Color =
    when (theme) {
        NavigationTheme.LIGHT, NavigationTheme.PURE_BLACK -> Color.Black
        NavigationTheme.DARK -> NAV_DIM_DARK_COLOR
    }

/** Alpha of the dim over a fully covered screen. */
internal fun navigationDimMaxAmount(theme: NavigationTheme): Float =
    when (theme) {
        NavigationTheme.LIGHT, NavigationTheme.DARK -> NAV_DIM_AMOUNT
        NavigationTheme.PURE_BLACK -> NAV_DIM_PURE_BLACK_AMOUNT
    }

/** Alpha of the edge shadow's black at the edge of a screen sliding fully over the other one. */
internal fun navigationEdgeShadowMaxAlpha(theme: NavigationTheme): Float =
    when (theme) {
        NavigationTheme.LIGHT, NavigationTheme.DARK -> NAV_EDGE_SHADOW_ALPHA
        NavigationTheme.PURE_BLACK -> NAV_EDGE_SHADOW_PURE_BLACK_ALPHA
    }

/** Luminance of the theme's primary background below which the theme counts as dark. */
private const val DARK_THEME_LUMINANCE = 0.5f
