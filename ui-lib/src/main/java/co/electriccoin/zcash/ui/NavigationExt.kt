package co.electriccoin.zcash.ui

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDeepLink
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import co.electriccoin.zcash.ui.design.animation.navigationDim
import co.electriccoin.zcash.ui.design.animation.navigationSlidingEdge
import kotlin.reflect.KType

inline fun <reified T : Any> NavGraphBuilder.dialogComposable(
    noinline content: @Composable (NavBackStackEntry) -> Unit
) {
    this.dialog<T>(
        typeMap = emptyMap(),
        deepLinks = emptyList(),
        dialogProperties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        content = content
    )
}

/**
 * Registers a full-screen destination like [composable], dims it while a navigation transition covers it, and
 * draws a soft shadow on its leading edge and rounds its corners while it slides over another screen.
 * Sheets and dialogs bring their own window scrim and keep using [dialogComposable].
 */
inline fun <reified T : Any> NavGraphBuilder.screenComposable(
    typeMap: Map<KType, @JvmSuppressWildcards NavType<*>> = emptyMap(),
    deepLinks: List<NavDeepLink> = emptyList(),
    noinline content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit
) {
    this.composable<T>(
        typeMap = typeMap,
        deepLinks = deepLinks
    ) { entry ->
        NavigationScreen(scope = this) { content(entry) }
    }
}

/** String-route variant of [screenComposable] for the destinations that are not typed yet. */
fun NavGraphBuilder.screenComposable(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit
) {
    this.composable(
        route = route,
        arguments = arguments
    ) { entry ->
        NavigationScreen(scope = this) { content(entry) }
    }
}

/**
 * Container of a screen destination that draws the navigation dim, edge shadow and rounded corners around the
 * screen's content.
 */
@PublishedApi
@Composable
internal fun NavigationScreen(
    scope: AnimatedContentScope,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier.navigationSlidingEdge(scope).navigationDim(scope),
        propagateMinConstraints = true
    ) {
        content()
    }
}

object NavigationTargets {
    const val EXPORT_PRIVATE_DATA = "export_private_data"
    const val NOT_ENOUGH_SPACE = "not_enough_space"
    const val QR_CODE = "qr_code"
    const val WHATS_NEW = "whats_new"
    const val CRASH_REPORTING_OPT_IN = "crash_reporting_opt_in"
}

object NavigationArgs {
    const val ADDRESS_TYPE = "addressType"
}
