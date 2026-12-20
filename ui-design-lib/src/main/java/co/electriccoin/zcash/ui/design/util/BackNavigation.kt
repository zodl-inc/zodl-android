package co.electriccoin.zcash.ui.design.util

import androidx.compose.runtime.Composable

/**
 * How a full screen handles system back. The toolbar back arrow always calls [onBack].
 */
sealed interface BackNavigation {
    val onBack: () -> Unit

    /**
     * No back handler is installed, so system back and the predictive back gesture are the NavHost's own pop,
     * which previews the previous screen while the gesture runs, and the ViewModel is not called. [onBack], which
     * only the toolbar back arrow calls, must therefore navigate like a plain pop of the back stack, and any work
     * that must also happen on the gesture belongs somewhere the pop reaches, such as an observer of the screen
     * leaving the back stack or the next entry into the flow.
     *
     * On a sheet, [onBack] runs after the sheet has slid out with the gesture, so it must dismiss the sheet:
     * turn the in-screen sheet state null or pop the sheet destination. A sheet back that may keep the sheet
     * open must be a [BackHandler].
     */
    data class PredictiveBack(
        override val onBack: () -> Unit
    ) : BackNavigation

    /**
     * A back handler is installed and calls [onBack], which may do nothing (back is blocked) or anything other
     * than a plain pop. System back then shows no predictive back preview.
     */
    data class BackHandler(
        override val onBack: () -> Unit
    ) : BackNavigation
}

/**
 * The back of a screen that blocks back while it is busy: [blockedWhile] gives a [BackNavigation.BackHandler]
 * that does nothing while blocked and a [BackNavigation.PredictiveBack] calling [onBack] otherwise. Both are built
 * once, so a ViewModel that keeps one instance hands its state the same back on every emission.
 */
class BlockableBackNavigation(
    onBack: () -> Unit
) {
    private val blocked: BackNavigation = BackNavigation.BackHandler {}

    private val predictive: BackNavigation = BackNavigation.PredictiveBack(onBack)

    fun blockedWhile(isBlocked: Boolean): BackNavigation = if (isBlocked) blocked else predictive
}

/**
 * Installs the system back handling described by [back] for a full screen. Call it once per screen with the
 * screen state's back; a null [back] installs nothing.
 */
@Composable
fun ScreenBack(back: BackNavigation?) {
    if (back is BackNavigation.BackHandler) {
        androidx.activity.compose.BackHandler { back.onBack() }
    }
}
