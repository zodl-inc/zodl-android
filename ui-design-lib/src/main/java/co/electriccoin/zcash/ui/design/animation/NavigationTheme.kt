package co.electriccoin.zcash.ui.design.animation

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_AMOUNT
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_DARK_COLOR
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_DIM_PURE_BLACK_AMOUNT
import co.electriccoin.zcash.ui.design.animation.ScreenAnimation.NAV_EDGE_SHADOW_PURE_BLACK_COLOR
import co.electriccoin.zcash.ui.design.theme.LocalOledEnabled
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors

/**
 * The theme a navigation transition draws its dim and edge shadow for: black shades work on a light theme, but
 * barely show on a dark one, and not at all on the pure black one.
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
        NavigationTheme.LIGHT -> Color.Black
        NavigationTheme.DARK, NavigationTheme.PURE_BLACK -> NAV_DIM_DARK_COLOR
    }

/** Alpha of the dim over a fully covered screen. */
internal fun navigationDimMaxAmount(theme: NavigationTheme): Float =
    when (theme) {
        NavigationTheme.LIGHT, NavigationTheme.DARK -> NAV_DIM_AMOUNT
        NavigationTheme.PURE_BLACK -> NAV_DIM_PURE_BLACK_AMOUNT
    }

/** Colour the edge shadow of the sliding screen fades from. */
internal fun navigationEdgeShadowColor(theme: NavigationTheme): Color =
    when (theme) {
        NavigationTheme.LIGHT, NavigationTheme.DARK -> Color.Black
        NavigationTheme.PURE_BLACK -> NAV_EDGE_SHADOW_PURE_BLACK_COLOR
    }

/** Luminance of the theme's primary background below which the theme counts as dark. */
private const val DARK_THEME_LUMINANCE = 0.5f
